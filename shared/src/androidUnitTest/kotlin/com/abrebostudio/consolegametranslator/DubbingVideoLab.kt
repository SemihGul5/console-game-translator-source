package com.abrebostudio.consolegametranslator

import org.json.JSONArray
import org.json.JSONObject
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * Dublaj video tezgâhı: bir oynanış videosunun kareleri (adı milisaniye olan jpg'ler) sırayla uygulamanın gerçek
 * paylaşılan kodundan geçer: altyazı alanı (OCR 1) → ML Kit → çeviri eşleşmesi → DubbingDirector → DubbingPace.
 * Çalma sırası VoicePackPlayer.kt'nin kurallarıyla benzetilir; ses çıkmaz.
 *
 * Yalnız elle çalışır: DUBBING_VIDEO_LAB ortam değişkeni iş listesini gösterir (yoksa hiçbir şey yapmaz).
 */
class DubbingVideoLab {
    @Test
    fun run() {
        val jobs = System.getenv("DUBBING_VIDEO_LAB")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val list = JSONArray(jobs.readText())
        val pool = Executors.newFixedThreadPool(4)
        try {
            (0 until list.length()).map { i -> pool.submit(Callable { Lab(list.getJSONObject(i)).run() }) }
                .forEach { println(it.get()) }
        } finally {
            pool.shutdown()
        }
    }

    private class Clip(val clip: VoiceClip, val shownAt: Long, val sourceChars: Int)

    private class Lab(val job: JSONObject) {
        val lang: String = job.getString("lang")
        val frames = File(job.getString("frames"))
        val port = job.getInt("port")
        /** "region": oyunun kendi altyazı alanı (game_ocr_areas.dart); yoksa varsayılan. */
        val region = job.optJSONArray("region")?.let { a -> FloatArray(4) { a.getDouble(it).toFloat() } } ?: REGION
        val pack = File(job.getString("voice")).let { VoicePack.parse(File(it, "index.json").readText(), File(it, "packId.txt").readText().trim()) }
        val memory = File(job.getString("translation")).reader(Charsets.UTF_8).buffered()
            .use { GameTranslationMemory.parse(job.getString("game"), "en", lang, packJsonReader(it)) }
        val host = Host()
        val director = DubbingDirector { host.now }.apply { setMode(DubbingMode.SUBTITLE_AND_DUB); setPack(pack) }
        val pace = DubbingPace { host.now }
        val events = JSONArray()
        val played = JSONArray()
        val dropped = JSONArray()
        val reads = JSONArray()
        val pending = ArrayDeque<Clip>()
        var rate = 1.0
        /** Length left (ms at 1.0) of the recording that plays, as of [since]; null: silent. */
        var left: Double? = null
        var since = 0L

        fun run(): String {
            val files = frames.listFiles { f -> f.extension == "jpg" }.orEmpty().sortedBy { it.name }
            val gate = OcrChangeGate<OcrText>(idleReadMillis = 0L)
            var ocrCount = 0
            for (file in files) {
                val at = file.nameWithoutExtension.toLong()
                advance(at)
                host.now = at
                val crop = crop(ImageIO.read(file))
                val argb = crop.getRGB(0, 0, crop.width, crop.height, null, 0, crop.width)
                val signature = ocrFrameSignature(crop.width, crop.height, argb)
                val cached = gate.reuse(signature, at)
                val result = cached ?: read(crop, file).also { ocrCount++; gate.remember(signature, at, it, it.text.isBlank()) }
                val evaluated = host.evaluateRead(result, Pixels(crop), 0, null, debugOnly = false, ocrStartedAt = at,
                    preprocessingMode = 0, dialogueFilter = false)
                val match = evaluated.selected.memoryMatch
                if (cached == null && result.text.isNotBlank()) reads.put(JSONObject().put("t", at).put("raw", result.text)
                    .put("text", evaluated.selected.text).put("id", match?.entryId ?: JSONObject.NULL).put("type", match?.matchType ?: JSONObject.NULL))
                host.deliverRead(0, evaluated, evaluated.selected, reused = cached != null)
            }
            advance(host.now + 30_000)
            val out = JSONObject().put("job", job).put("frames", files.size).put("ocr", ocrCount)
                .put("events", events).put("played", played).put("dropped", dropped).put("reads", reads)
            File(job.getString("out")).writeText(out.toString(1))
            return "${job.getString("game")}.$lang kare=${files.size} ocr=$ocrCount altyazi=${events.length()} calinan=${played.length()} atilan=${dropped.length()}"
        }

        // ---- RemotePlayController.dub + VoicePackPlayer (phone) ----

        fun event(event: Map<String, Any?>) {
            when (event["type"]) {
                "subtitleCleared" -> { pace.cleared(); director.cleared(event["regionIndex"] as? Int) }
                "subtitleText" -> {
                    val decision = director.decide(event, 0, dubbingArea = director.speaksLanguage(lang))
                    val m = event["translationMemory"] as? Map<*, *>
                    events.put(JSONObject().put("t", host.now).put("text", event["text"]).put("source", m?.get("source")).put("id", m?.get("id"))
                        .put("matchType", m?.get("matchType")).put("speaker", m?.get("speaker")).put("segment", "${m?.get("segmentIndex")}/${m?.get("segmentCount")}")
                        .put("voiced", decision.voiced).put("whole", decision.wholeLine).put("clips", JSONArray(decision.clips.map { it.key })))
                    if (decision.clips.isEmpty()) return
                    val parts = (m?.get("segmentCount") as? Number)?.toInt() ?: 1
                    val chars = (m?.get("source") as? String)?.trim()?.length ?: 0
                    pace.shown(if (parts <= 1 || m?.get("segmentFrom") is Number) chars else 0)
                    pending.addAll(decision.clips.map { Clip(it, host.now, if (it.isPart) 0 else chars) })
                    while (pending.size > DubbingPace.BACKLOG) drop("queue full", pending.removeFirst())
                    catchUp()
                    drain()
                }
            }
        }

        fun catchUp() {
            val rest = left ?: return
            if (pending.isEmpty()) return
            val remaining = rest - (host.now - since) * rate
            val faster = pace.catchUpRate(remaining, rate)
            if (faster > rate) { left = remaining; since = host.now; rate = faster }
        }

        fun drain() {
            while (left == null) {
                val item = pending.removeFirstOrNull() ?: return
                if (pace.stale(item.shownAt)) { drop("too late", item); continue }
                val length = item.clip.partSeconds * 1000
                rate = pace.startRate(length, item.sourceChars, item.shownAt)
                left = length
                since = host.now
                played.put(JSONObject().put("t", host.now).put("late", host.now - item.shownAt).put("key", item.clip.key).put("speaker", item.clip.speaker)
                    .put("from", item.clip.from).put("to", item.clip.to).put("seconds", item.clip.seconds).put("rate", rate)
                    .put("cut", if (item.clip.isPart) cut(item.clip) else JSONObject.NULL))
                if (pending.isNotEmpty()) catchUp()
            }
        }

        /** Recordings that end before [until] make room for the next ones at their own time. */
        fun advance(until: Long) {
            while (true) {
                val rest = left ?: return
                val end = since + (rest / rate).toLong()
                if (end > until) return
                host.now = maxOf(host.now, end)
                left = null
                drain()
            }
        }

        /** Oynatıcının kaydı kestiği yer (sn), gerçek ses dosyasında (yalnız ffmpeg varsa). */
        fun cut(clip: VoiceClip): JSONArray? = runCatching {
            val file = File(job.getString("voice"), "ses/${clip.key}.ogg")
            val raw = ProcessBuilder("ffmpeg", "-v", "error", "-i", file.path, "-ac", "1", "-ar", "24000", "-f", "f32le", "-")
                .start().inputStream.use { it.readBytes() }
            val floats = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val samples = FloatArray(floats.remaining()).also(floats::get)
            val (from, to) = VoiceCut.windows(VoiceCut.levels(samples, 24_000), clip.from, clip.to, clip.cuts)
            JSONArray(listOf(from / 100.0, to / 100.0))
        }.getOrNull()

        fun drop(reason: String, item: Clip) {
            dropped.put(JSONObject().put("t", host.now).put("reason", reason).put("key", item.clip.key).put("speaker", item.clip.speaker))
        }

        // ---- OCR ----

        fun crop(frame: BufferedImage): BufferedImage {
            val left = (region[0] * frame.width).toInt()
            val top = (region[1] * frame.height).toInt()
            val width = (region[2] * frame.width).toInt().coerceAtMost(frame.width - left)
            val height = (region[3] * frame.height).toInt().coerceAtMost(frame.height - top)
            return BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).also { copy ->
                copy.createGraphics().apply { drawImage(frame.getSubimage(left, top, width, height), 0, 0, null); dispose() }
            }
        }

        val socket by lazy { Socket("127.0.0.1", port).apply { soTimeout = 120_000 } }

        /** ML Kit's own blocks, as the Android app takes them (tool/screen_text_lab/mlkit_okuyucu). */
        fun read(image: BufferedImage, frame: File): OcrText {
            // Bir karenin okuması saklanır: kural değişince aynı okumalarla yeniden denenir.
            val saved = File(frame.parentFile, "okuma/${frame.nameWithoutExtension}.json")
            val answer = if (saved.isFile) JSONObject(saved.readText()) else {
                val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
                DataOutputStream(socket.getOutputStream()).run { writeInt(png.size); write(png); flush() }
                val text = DataInputStream(socket.getInputStream()).run { ByteArray(readInt()).also(::readFully) }.toString(Charsets.UTF_8)
                JSONObject(text).also { if (!it.has("error")) { saved.parentFile.mkdirs(); saved.writeText(text) } }
            }
            check(!answer.has("error")) { "ML Kit okuyamadı: ${answer.getString("error")}" }
            fun box(o: JSONObject) = o.optJSONArray("box")?.let { OcrRect(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3)) }
            fun all(a: JSONArray) = (0 until a.length()).map(a::getJSONObject)
            return OcrText(answer.getString("text"), all(answer.getJSONArray("blocks")).map { block ->
                OcrTextBlock(block.getString("text"), box(block), all(block.getJSONArray("lines")).map { line ->
                    OcrLine(line.getString("text"), box(line),
                        line.getJSONArray("corners").let { c -> Array(c.length()) { i -> c.getJSONArray(i).let { p -> OcrPoint(p.getInt(0), p.getInt(1)) } } },
                        all(line.getJSONArray("elements")).map { OcrElement(it.getString("text"), box(it), it.getDouble("confidence").toFloat()) },
                        line.getDouble("confidence").toFloat(), line.getDouble("angle").toFloat())
                })
            })
        }

        inner class Host : OcrHost {
            var now = 0L
            val trackers = HashMap<Int, SubtitleCoverTracker>()
            val holds = HashMap<Int, PartialReadHold>()
            override val screenMenuBeside = false
            override val gtaPhoneBeside = false
            override val screenMenu = MenuState()
            override var screenMenuLogged = false
            override var screenWordBoxes: List<CoverBox> = emptyList()
            override val screenItemColours: MutableMap<Int, TextColours> = HashMap()
            override val screenColourHold = ScreenColourHold()
            override val coverColorVersions: MutableMap<Int, Int> = HashMap()
            override fun removeCoverTracker(index: Int) = trackers.remove(index)
            override fun applyScreenMenuSettings(regionIndex: Int, active: Boolean) {}
            override val sceneWordMemories: MutableMap<Int, SceneWordMemory> = HashMap()
            override val sceneMotion: MutableMap<Int, SceneMotionTracker> = HashMap()
            override val subtitleBand = SubtitleBand()
            override val hudSettle: MutableMap<Int, HudSettleTracker> = HashMap()
            override val hudPanelLogged: MutableMap<Int, MutableSet<String>> = HashMap()
            override val lastPackReads: MutableMap<Int, PackRead> = HashMap()
            override val screenTextOptions = ScreenTextOptions()
            override val areaColours: MutableMap<Int, SteadyCoverColours> = HashMap()
            override var screenUnitColours: List<Pair<CoverBox, TextColours>> = emptyList()
            override val screenMenuHoldsAt: (Long) -> Boolean = { false }
            override val hasGameCheck: () -> Boolean = { true }
            override fun matchingGameMemory(): GameTranslationMemory? = memory
            override val regionStates = mutableListOf<RegionState>()
            override val regions = listOf(region)
            override val regionSettings = listOf(OcrRegionSettings())
            override val sampleIntervalMillis = 100L
            override val translationEngine = "opus"
            override val sourceLanguageCode = "en"
            override val translationModelReady = false
            override val translationCache: MutableMap<String, String> = HashMap()
            override val latestMarianKeyByRegion: MutableMap<Int, String> = HashMap()
            override val cloudRetry = CloudTranslationRetryPolicy { now }
            override fun liveTranslationSupported() = false
            override fun cloudCachedTranslation(key: String): String? = null
            override fun dropPendingCloudRequest(index: Int) {}
            override fun existingPartialHold(index: Int): PartialReadHold? = holds[index]
            override fun existingCoverTracker(index: Int) = trackers[index]
            override fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String) {}
            override fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) {}
            override fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) {}
            override fun translate(index: Int, state: RegionState, key: String, sourceText: String) {}
            override fun ensureTranslationModel() {}
            override val screenIndex = -1
            override val phoneIndex = -1
            override val targetLanguageCode = lang
            override val phone = GtaPhoneReads(HashMap(), HashSet())
            override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
            override val speakerColours = SpeakerColours()
            override val iconReads = IconReads(HashMap())
            override val ocrLog = object : OcrLog {
                override val enabled = false
                override fun info(message: String) {}
                override fun debug(message: String) {}
            }
            override fun hudCoverArea(index: Int) = false
            override fun targetIsTurkish() = targetLanguageCode.startsWith("tr")
            override fun isCloudEngine() = false
            override fun coverTracker(index: Int) = trackers.getOrPut(index) { SubtitleCoverTracker() }
            override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? = null
            override fun screenMenuHolds(now: Long) = false
            override fun elapsedRealtime() = now
            override fun showsPackLine(index: Int) = regionStates.getOrNull(index)?.memoryMatchedKey != null
            override fun coverColoursOutdated(index: Int) = false
            override fun coverEnabled(index: Int) = false
            override fun partialHold(index: Int) = holds.getOrPut(index) { PartialReadHold() }
            override fun sendEvent(event: Map<String, Any?>) = this@Lab.event(event)
        }
    }

    private class Pixels(val image: BufferedImage) : OcrPixels {
        override val width = image.width
        override val height = image.height
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int) = image.getRGB(x, y)
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            image.getRGB(x, y, width, height, pixels, offset, stride)
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int) = ""
    }

    private companion object {
        /** OCR 1, the subtitles (defaultOcrRegion in subtitle_settings.dart). */
        val REGION = floatArrayOf(0.21f, 0.76f, 0.58f, 0.24f)
    }
}
