package com.abrebostudio.consolegametranslator

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Replays still game screens through the whole screen's area as the app reads them (SubtitleOcrController.readScreen:
 * ScreenScan → OCR → evaluateRead → deliverRead → covers) and counts what a player would see blink: covers that go
 * and come back, change text, colour or place while the screen does not change.
 *
 * Frames: CouchSubs' regression frames (github.com/yorulmazsinan/couchsubs, testdata/frames; used as test data
 * only, never committed here). OCR: Apple Vision as on iOS (tool/screen_replay/vision_ocr.swift), each look reads a
 * copy of the frame with video noise, so the reads vary as on a real stream. Translations: a game pack (GTA6_PACK)
 * where it has the line, else a stand-in engine that answers 300 ms after it is asked ("«English»").
 *
 * Runs only when COUCHSUBS_FRAMES and VISION_OCR are set (tool/screen_replay/run.sh does it); otherwise it passes.
 * The report goes to SCREEN_REPLAY_REPORT (default build/screen-replay.md).
 */
class ScreenReplayTest {
    private val framesDir = System.getenv("COUCHSUBS_FRAMES")?.let(::File)
    private val vision = System.getenv("VISION_OCR")?.let(::File)
    private val cacheDir = File(System.getenv("SCREEN_REPLAY_CACHE") ?: System.getProperty("java.io.tmpdir"), "screen-replay")
    private val only = System.getenv("SCREEN_REPLAY_FRAMES")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }

    @Test fun stillScreensKeepTheirCovers() {
        val dir = framesDir
        val ocr = vision
        if (dir == null || ocr == null || !File(dir, "frames.json").isFile || !ocr.canExecute()) {
            println("ScreenReplayTest skipped: set COUCHSUBS_FRAMES and VISION_OCR (tool/screen_replay/run.sh)")
            return
        }
        cacheDir.mkdirs()
        val pack = System.getenv("GTA6_PACK")?.let(::File)?.takeIf { it.isFile }?.let { file ->
            val text = if (file.name.endsWith(".gz")) java.util.zip.GZIPInputStream(file.inputStream()).bufferedReader().readText()
                else file.readText()
            GameTranslationMemory.parse("gta6", "en", "tr", text)
        }
        val catalog = (parseJsonObject(File(dir, "frames.json").readText())["frames"] as List<*>).map { it as Map<*, *> }
        // Frames in the folder but not in frames.json (Lies of P, #1774): by their file name.
        val listed = catalog.map { it["file"] as String }.toSet()
        val loose = dir.listFiles().orEmpty().map { it.name }.filter { it.endsWith(".jpg") && it !in listed }.sorted().map { file ->
            mapOf("id" to file.removeSuffix(".jpg"), "file" to file,
                "game" to if (file.startsWith("lop-")) "Lies of P" else "")
        }
        val frames = (catalog + loose).filter { frame ->
            val id = frame["id"] as String
            if (only != null) id in only else frame["screen"] != null || listOf("elden", "lop-", "gta6-menu", "gta6-n", "rdr2-", "acs-")
                .any { id.startsWith(it) }
        }.filter { File(dir, it["file"] as String).isFile }
        val results = frames.map { frame -> replay(dir, ocr, frame, if ((frame["game"] as? String) == "GTA 6") pack else null) }
        val report = buildString {
            appendLine("# Ekran alanı tekrar oynatma (sabit ekran, ${SECONDS} sn, her bakışta video gürültüsü)")
            appendLine()
            appendLine("OCR: Apple Vision (iOS'taki gibi). Çeviri: ${if (pack != null) "GTA 6 paketi + yer tutucu motor" else "yer tutucu motor («İngilizce»)"}.")
            appendLine("Sayımlar ısınmadan (${WARMUP_MILLIS / 1000} sn) sonra; sabit ekranda hepsi 0 olmalı.")
            appendLine()
            appendLine("| Kare | Kaplama | Kaybolan | Yeni çıkan | Metni değişen | Rengi değişen | Yeri değişen | OCR | Beklenen blok | Örtülmemesi gereken örtülen |")
            appendLine("|---|---|---|---|---|---|---|---|---|---|")
            for (r in results) appendLine("| ${r.id} | ${r.covers.size} | ${r.vanished} | ${r.appeared} | ${r.textChanges} | " +
                "${r.colourChanges} | ${r.moves} | ${r.reads} | ${r.expectedFound}/${r.expected} | ${r.keptCovered.joinToString().ifEmpty { "-" }} |")
            appendLine()
            for (r in results) {
                appendLine("## ${r.id} (${r.game})")
                if (r.missing.isNotEmpty()) appendLine("Çevrilmeyen beklenen bloklar: ${r.missing.joinToString(" · ")}")
                if (r.events.isNotEmpty()) appendLine("Olaylar: ${r.events.take(12).joinToString(" · ")}")
                for (c in r.covers) appendLine("- `${c.text.replace("\n", " ")}` @ ${String.format(java.util.Locale.ROOT, "%.3f,%.3f", c.box.left, c.box.top)}" +
                    (c.colours?.let { " renk ${"#%06x/#%06x".format(it.background and 0xffffff, it.text and 0xffffff)}" } ?: ""))
                appendLine()
            }
        }
        val out = File(System.getenv("SCREEN_REPLAY_REPORT") ?: "build/screen-replay.md")
        out.absoluteFile.parentFile.mkdirs()
        out.writeText(report)
        println(report)
        // A still screen: no cover blinks away and back, nor changes its text or colour.
        val blinking = results.filter { it.vanished > 0 || it.textChanges > 0 || it.colourChanges > 0 }
        if (System.getenv("SCREEN_REPLAY_STRICT") == "1")
            assertTrue(blinking.isEmpty(), "blinking on a still screen: ${blinking.joinToString { it.id }}")
    }

    private class Shown(val text: String, val box: CoverBox, val colours: TextColours?)

    private class Result(
        val id: String, val game: String, val covers: List<Shown>, val vanished: Int, val appeared: Int,
        val textChanges: Int, val colourChanges: Int, val moves: Int, val reads: Int,
        val expected: Int, val expectedFound: Int, val missing: List<String>, val keptCovered: List<String>, val events: List<String>,
    )

    private fun replay(dir: File, ocr: File, frame: Map<*, *>, pack: GameTranslationMemory?): Result {
        val id = frame["id"] as String
        val base = load(File(dir, frame["file"] as String))
        val variants = List(VARIANTS) { noisy(base, Random(it * 7919 + id.hashCode())) }
        val host = ReplayHost(pack)
        val scan = ScreenScan()
        var last: OcrText? = null
        var reads = 0
        var previous: Map<Int, Shown> = emptyMap()
        var vanished = 0; var appeared = 0; var textChanges = 0; var colourChanges = 0; var moves = 0
        val events = mutableListOf<String>()
        var now = 0L
        var look = 0
        while (now < SECONDS * 1000L) {
            host.now = now
            host.deliverPendingTranslations()
            val pixels = variants[look % VARIANTS]
            val screenLook = ScreenScan.look(luma640(pixels))
            val owned = if (host.screenMenuHolds(now)) null else ScreenScan.owned(host.regions.filterIndexed { area, _ -> area != SCREEN })
            val whole = floatArrayOf(0f, 0f, 1f, 1f)
            val planned = scan.plan(screenLook, owned, now)
            val plan = if (planned is ScreenScan.Plan.Reuse && last == null) ScreenScan.Plan.Read(whole, BooleanArray(ScreenScan.TILES) { true }) else planned
            when (plan) {
                is ScreenScan.Plan.NoText -> {
                    scan.cleared(); last = null
                    host.observeScreenMenu(SCREEN, emptyList(), 1, 1, whole, now)
                    host.updateCovers(SCREEN, emptyList(), null, emptyList(), null)
                }
                is ScreenScan.Plan.Reuse -> deliver(host, last!!, pixels.crop(plan.region), plan.region, now, reused = true)
                is ScreenScan.Plan.Read -> {
                    val crop = pixels.crop(plan.region)
                    val result = read(ocr, crop)
                    reads++
                    last = result
                    scan.ocrDone(screenLook, plan, now)
                    deliver(host, result, crop, plan.region, now, reused = false)
                }
            }
            val shown = host.shown()
            if (now >= WARMUP_MILLIS) {
                for ((key, before) in previous) {
                    val after = shown[key]
                    when {
                        after == null -> { vanished++; events += "${now}ms gitti `${before.text.take(30)}`" }
                        after.text != before.text -> { textChanges++; events += "${now}ms metin `${before.text.take(20)}`→`${after.text.take(20)}`" }
                        else -> {
                            if (after.colours != before.colours) { colourChanges++; events += "${now}ms renk `${after.text.take(20)}`" }
                            if (moved(before.box, after.box)) { moves++; events += "${now}ms yer `${after.text.take(20)}`" }
                        }
                    }
                }
                for (key in shown.keys - previous.keys) { appeared++; events += "${now}ms geldi `${shown.getValue(key).text.take(30)}`" }
            }
            previous = shown
            now += host.sampleIntervalMillis
            look++
        }
        val screen = frame["screen"] as? Map<*, *>
        val expected = (screen?.get("blocks") as? List<*>)?.map { it as String }.orEmpty()
        val keep = (screen?.get("keep") as? List<*>)?.map { it as String }.orEmpty()
        val texts = previous.values.map { it.text }
        fun covered(english: String) = texts.any { text -> host.sourceOf(text)?.let { same(it, english) } == true } ||
            uiCommandTurkish(english)?.let { turkish -> turkish in texts } == true
        val missing = expected.filterNot(::covered)
        return Result(id, frame["game"] as? String ?: "", previous.values.sortedWith(compareBy({ it.box.top }, { it.box.left })),
            vanished, appeared, textChanges, colourChanges, moves, reads, expected.size, expected.size - missing.size,
            missing, keep.filter(::covered), events)
    }

    private fun same(a: String, b: String) = canonicalTranslationKey(a) == canonicalTranslationKey(b) ||
        canonicalTranslationKey(b).contains(canonicalTranslationKey(a)) && canonicalTranslationKey(a).length >= canonicalTranslationKey(b).length * 2 / 3

    private fun moved(a: CoverBox, b: CoverBox) =
        kotlin.math.abs(a.left - b.left) > 0.004f || kotlin.math.abs(a.top - b.top) > 0.004f ||
            kotlin.math.abs(a.right - b.right) > 0.004f || kotlin.math.abs(a.bottom - b.bottom) > 0.004f

    private fun deliver(host: ReplayHost, result: OcrText, crop: ImagePixels, region: FloatArray, now: Long, reused: Boolean) {
        val evaluated = host.evaluateRead(result, crop, SCREEN, region, false, now, 0, false)
        host.deliverRead(SCREEN, evaluated, evaluated.selected, reused = reused)
    }

    // ---- Pixels -------------------------------------------------------------------------------------------------

    private class ImagePixels(override val width: Int, override val height: Int, val data: IntArray) : OcrPixels {
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int) = data[y * width + x]
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            for (row in 0 until height) System.arraycopy(data, (y + row) * this.width + x, pixels, offset + row * stride, width)
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int) = "icon:$left,$top"

        /** The part [region] (frame shares) as the app cuts it (cropShare). */
        fun crop(region: FloatArray): ImagePixels {
            if (region[0] <= 0f && region[1] <= 0f && region[2] >= 1f && region[3] >= 1f) return this
            val left = (region[0] * width).toInt().coerceIn(0, width - 1)
            val top = (region[1] * height).toInt().coerceIn(0, height - 1)
            val w = (region[2] * width).toInt().coerceIn(1, width - left)
            val h = (region[3] * height).toInt().coerceIn(1, height - top)
            val out = IntArray(w * h)
            for (row in 0 until h) System.arraycopy(data, (top + row) * width + left, out, row * w, w)
            return ImagePixels(w, h, out)
        }
    }

    /** The frame as the app reads it: 1280×720. */
    private fun load(file: File): ImagePixels {
        val source = ImageIO.read(file)
        val scaled = BufferedImage(FRAME_W, FRAME_H, BufferedImage.TYPE_INT_RGB)
        scaled.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(source, 0, 0, FRAME_W, FRAME_H, null)
            dispose()
        }
        val data = scaled.getRGB(0, 0, FRAME_W, FRAME_H, null, 0, FRAME_W)
        return ImagePixels(FRAME_W, FRAME_H, IntArray(data.size) { data[it] or (0xff shl 24) })
    }

    /** Video noise: every pixel a little brighter or darker, and the whole frame now and then a shade off. */
    private fun noisy(base: ImagePixels, random: Random): ImagePixels {
        val shade = random.nextInt(-2, 3)
        return ImagePixels(base.width, base.height, IntArray(base.data.size) { i ->
            val c = base.data[i]
            val shift = shade + random.nextInt(-NOISE, NOISE + 1)
            fun ch(v: Int) = (v + shift).coerceIn(0, 255)
            (0xff shl 24) or (ch((c shr 16) and 0xff) shl 16) or (ch((c shr 8) and 0xff) shl 8) or ch(c and 0xff)
        })
    }

    /** ScreenScan's look: nearest pixel at 640×360 (Bitmap.createScaledBitmap without filtering). */
    private fun luma640(pixels: ImagePixels): IntArray = IntArray(ScreenScan.WIDTH * ScreenScan.HEIGHT) { i ->
        val x = (i % ScreenScan.WIDTH) * pixels.width / ScreenScan.WIDTH
        val y = (i / ScreenScan.WIDTH) * pixels.height / ScreenScan.HEIGHT
        val p = pixels.data[y * pixels.width + x]
        (((p shr 16) and 0xff) * 299 + ((p shr 8) and 0xff) * 587 + (p and 0xff) * 114) / 1000
    }

    // ---- OCR ----------------------------------------------------------------------------------------------------

    /** Apple Vision's read of [crop], cached on disk by the crop's pixels. */
    private fun read(ocr: File, crop: ImagePixels): OcrText {
        val digest = MessageDigest.getInstance("SHA-1")
        val bytes = java.nio.ByteBuffer.allocate(crop.data.size * 4 + 8).putInt(crop.width).putInt(crop.height)
        crop.data.forEach { bytes.putInt(it) }
        val key = digest.digest(bytes.array()).joinToString("") { "%02x".format(it) }
        val png = File(cacheDir, "$key.png")
        val json = File(cacheDir, "$key.png.json")
        if (!json.isFile) {
            val image = BufferedImage(crop.width, crop.height, BufferedImage.TYPE_INT_RGB)
            image.setRGB(0, 0, crop.width, crop.height, crop.data, 0, crop.width)
            ImageIO.write(image, "png", png)
            val process = ProcessBuilder(ocr.absolutePath, png.absolutePath).redirectErrorStream(true).start()
            check(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0) { "Vision OCR failed: ${process.inputStream.bufferedReader().readText()}" }
            png.delete()
        }
        val root = parseJsonObject(json.readText())
        fun rect(value: Any?) = (value as List<*>).map { (it as Number).toInt() }.let { OcrRect(it[0], it[1], it[2], it[3]) }
        val lines = (root["lines"] as List<*>).map { it as Map<*, *> }.map { line ->
            val confidence = (line["confidence"] as Number).toFloat()
            val corners = (line["corners"] as List<*>).map { (it as List<*>).let { p -> OcrPoint((p[0] as Number).toInt(), (p[1] as Number).toInt()) } }
            val words = (line["words"] as List<*>).map { it as Map<*, *> }.map { OcrElement(it["text"] as String, rect(it["box"]), confidence) }
            OcrLine(line["text"] as String, rect(line["box"]), corners.toTypedArray(), words, confidence, ocrLineAngle(corners))
        }
        return groupVisionLines(lines)
    }

    // ---- The platform layer ---------------------------------------------------------------------------------------

    /** SubtitleOcrController's part as the shared decisions see it: a subtitle strip and the whole screen's area. */
    private class ReplayHost(private val pack: GameTranslationMemory?) : OcrHost {
        var now = 0L
        private val covers = HashMap<Int, Shown>()
        private val engine = HashMap<String, String>()
        private val asked = HashMap<String, Pair<Long, String>>()
        private val sources = HashMap<String, String>()

        fun shown(): Map<Int, Shown> = HashMap(covers)
        fun sourceOf(translation: String): String? = sources[translation]

        fun deliverPendingTranslations() {
            val due = asked.filterValues { now >= it.first }
            for ((key, value) in due) {
                engine[key] = "«${value.second}»"
                sources["«${value.second}»"] = value.second
                asked.remove(key)
            }
        }

        override var screenMenuBeside = false
        override var gtaPhoneBeside = false
        override val screenMenu = MenuState()
        override var screenMenuLogged = false
        override var screenWordBoxes: List<CoverBox> = emptyList()
        override val screenItemColours: MutableMap<Int, TextColours> = HashMap()
        override val screenColourHold = ScreenColourHold()
        override val coverColorVersions: MutableMap<Int, Int> = HashMap()
        private val trackers = HashMap<Int, SubtitleCoverTracker>()
        override fun removeCoverTracker(index: Int) = trackers.remove(index)
        override var sampleIntervalMillis = ScreenText.SETTINGS.sampleIntervalMillis
        override fun applyScreenMenuSettings(regionIndex: Int, active: Boolean) {
            sampleIntervalMillis = (if (active) ScreenText.MENU_SETTINGS else ScreenText.SETTINGS).sampleIntervalMillis
        }
        override val sceneWordMemories: MutableMap<Int, SceneWordMemory> = HashMap()
        override val sceneMotion: MutableMap<Int, SceneMotionTracker> = HashMap()
        override val subtitleBand = SubtitleBand()
        override val hudSettle: MutableMap<Int, HudSettleTracker> = HashMap()
        override val hudPanelLogged: MutableMap<Int, MutableSet<String>> = HashMap()
        override val lastPackReads: MutableMap<Int, PackRead> = HashMap()
        override var screenTextOptions = ScreenTextOptions()
        override val areaColours: MutableMap<Int, SteadyCoverColours> = HashMap()
        override var screenUnitColours: List<Pair<CoverBox, TextColours>> = emptyList()
        override val screenMenuHoldsAt: (Long) -> Boolean = { screenMenuHolds(it) }
        override val hasGameCheck: () -> Boolean = { pack != null }
        override fun matchingGameMemory(): GameTranslationMemory? = pack
        override val regionStates = mutableListOf<RegionState>()
        override val regions = listOf(floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f), floatArrayOf(0f, 0f, 1f, 1f))
        override val regionSettings = listOf(OcrRegionSettings(), ScreenText.SETTINGS)
        override var translationEngine = "opus"
        override val sourceLanguageCode = "en"
        override val translationModelReady = true
        override val translationCache: MutableMap<String, String> = HashMap()
        override val latestMarianKeyByRegion: MutableMap<Int, String> = HashMap()
        override val cloudRetry = CloudTranslationRetryPolicy { now }
        override fun liveTranslationSupported() = true
        override fun cloudCachedTranslation(key: String): String? = null
        override fun dropPendingCloudRequest(index: Int) {}
        override fun existingPartialHold(index: Int): PartialReadHold? = null
        override fun existingCoverTracker(index: Int) = trackers[index]
        override fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String) {}
        override fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) {}
        override fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) {}
        override fun translate(index: Int, state: RegionState, key: String, sourceText: String) {}
        override fun ensureTranslationModel() {}
        override val screenIndex = SCREEN
        override val phoneIndex = -1
        override val targetLanguageCode = "tr"
        override val phone = GtaPhoneReads(HashMap(), HashSet())
        override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
        override val speakerColours = SpeakerColours()
        override val iconReads = IconReads(HashMap())
        override val ocrLog = object : OcrLog {
            override val enabled = false
            override fun info(message: String) {}
        }
        override fun hudCoverArea(index: Int) = index == SCREEN
        override fun targetIsTurkish() = true
        override fun isCloudEngine() = false
        override fun coverTracker(index: Int) = trackers.getOrPut(index) { SubtitleCoverTracker() }
        override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? {
            engine[key]?.let { return it }
            if (request && key !in asked) asked[key] = (now + ENGINE_MILLIS) to text
            return null
        }
        override fun screenMenuHolds(now: Long) = screenTextOptions.menu && screenMenu.active(now)
        override fun elapsedRealtime() = now
        override fun showsPackLine(index: Int) = false
        override fun coverColoursOutdated(index: Int) = false
        override fun coverEnabled(index: Int) = true
        override fun partialHold(index: Int) = PartialReadHold()
        override fun sendEvent(event: Map<String, Any?>) {
            if (event["type"] != "subtitleCovers" || event["regionIndex"] != ScreenText.AREA) return
            covers.clear()
            for (item in event["items"] as List<*>) {
                item as Map<*, *>
                val left = (item["left"] as Double).toFloat()
                val top = (item["top"] as Double).toFloat()
                val box = CoverBox(left, top, left + (item["width"] as Double).toFloat(), top + (item["height"] as Double).toFloat())
                val colours = (item["background"] as? Int)?.let { TextColours(it, item["textColor"] as Int) }
                covers[item["id"] as Int] = Shown(item["text"] as String, box, colours)
            }
        }
    }

    private companion object {
        const val SCREEN = 1
        const val FRAME_W = 1280
        const val FRAME_H = 720
        const val SECONDS = 20
        const val WARMUP_MILLIS = 4_000L
        const val VARIANTS = 6
        const val NOISE = 3
        const val ENGINE_MILLIS = 300L
    }
}
