package com.abrebostudio.consolegametranslator

import org.json.JSONArray
import org.json.JSONObject
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.font.GraphicAttribute
import java.awt.font.ImageGraphicAttribute
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.AttributedString
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.test.Test

/**
 * Ekran yazıları test tezgâhı (tool/screen_text_lab/README.tr.md): bir oyunun ekran görüntüleri "Ekran yazılarını
 * otomatik çevir" açıkken nasıl çevrilir? Her kare uygulamanın okuma hızında birkaç kez gerçek paylaşılan koddan
 * geçer (ScreenScan, OCR: Mac'te Apple Vision, Windows'ta emülatörün ML Kit'i, screenBlocks, ikonlar, screenCoverUnits, kaplama izleyicisi) ve son kaplamalar
 * TV'nin çizim kurallarıyla (ps5_stream_screen.dart `_buildLabelCover`) kareye çizilir.
 *
 * Yalnız elle çalışır: `tool/screen_text_lab/run.sh <klasör>` (sistem özelliği screenTextLab yoksa hiçbir şey yapmaz).
 */
class ScreenTextLab {
    @Test
    fun run() {
        val frames = System.getProperty("screenTextLab")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        // "mlkit:<kapı>": the emulator's or phone's ML Kit (run.ps1); else the Vision tool's path (run.sh).
        val ocrTool = requireNotNull(System.getProperty("screenTextLabOcr")) { "screenTextLabOcr yok" }
        val out = File(requireNotNull(System.getProperty("screenTextLabOut")) { "screenTextLabOut yok" }).apply { mkdirs() }
        val dictionaryFile = System.getProperty("screenTextLabDict")?.let(::File)
        val dictionary = dictionaryFile?.takeIf { it.isFile }?.readText()?.let(::JSONObject)
        // alanlar.json: the user's OCR areas ([left, top, width, height], area 1 first), "varsayilan" for every
        // frame or a frame's name for its own; the screen's area comes after them, as in the app.
        val areasFile = System.getProperty("screenTextLabAreas")?.let(::File)?.takeIf { it.isFile }?.readText()?.let(::JSONObject)
        // "oyunRenkleri": true = "Arka plan oyunun renginde olsun" is on for the areas after the first.
        val gameColours = areasFile?.optBoolean("oyunRenkleri") == true
        fun areasOf(name: String): List<FloatArray> {
            val list = areasFile?.optJSONArray(name) ?: areasFile?.optJSONArray("varsayilan") ?: return emptyList()
            return (0 until list.length()).map { i -> list.getJSONArray(i).let { a -> FloatArray(4) { a.getDouble(it).toFloat() } } }
        }
        val images = frames.listFiles { file -> file.extension.lowercase() == "png" }.orEmpty().sortedBy { it.name }
        require(images.isNotEmpty()) { "Kare yok: $frames" }
        val missing = sortedSetOf<String>()
        val summary = StringBuilder()
        // The frames are one after another, one read each (a map dragged behind its menu): what changes on the covers?
        if (System.getProperty("screenTextLabMoving") == "true") {
            val result = Lab(images.first(), ocrTool, dictionary, areasOf(images.first().nameWithoutExtension), images, gameColours).run()
            ImageIO.write(result.covered, "png", File(out, "hareket-kaplama.png"))
            File(out, "hareket-rapor.txt").writeText(result.report)
            return
        }
        for (image in images) {
            val result = Lab(image, ocrTool, dictionary, areasOf(image.nameWithoutExtension), gameColours = gameColours).run()
            missing += result.missing
            File(out, "${image.nameWithoutExtension}-kaplama.png").also { ImageIO.write(result.covered, "png", it) }
            File(out, "${image.nameWithoutExtension}-tani.png").also { ImageIO.write(result.debug, "png", it) }
            File(out, "${image.nameWithoutExtension}-rapor.txt").writeText(result.report)
            // Each button icon found, as the app sends it (its glyph, when known, in the name).
            result.icons.distinctBy { it.png }.forEachIndexed { i, icon ->
                val glyph = buttonGlyphOf(icon.png)?.let { "-$it" } ?: ""
                File(out, "${image.nameWithoutExtension}-ikon-${i + 1}$glyph.png").writeBytes(Base64.getDecoder().decode(icon.png))
            }
            summary.append("== ${image.name}: ${result.headline}\n")
            result.warnings.forEach { summary.append("   ! $it\n") }
        }
        if (missing.isNotEmpty()) {
            val skeleton = JSONObject()
            missing.forEach { skeleton.put(it, "") }
            File(out, "eksik-ceviriler.json").writeText(skeleton.toString(2))
            summary.append("\nSözlükte olmayan ${missing.size} metin: eksik-ceviriler.json (çevirip ${dictionaryFile?.name ?: "ceviri.tr.json"} dosyasına ekle)\n")
        }
        File(out, "ozet.txt").writeText(summary.toString())
        println(summary)
    }

    private class Result(
        val covered: BufferedImage,
        val debug: BufferedImage,
        val report: String,
        val headline: String,
        val warnings: List<String>,
        val missing: Set<String>,
        val icons: List<ButtonIcon> = emptyList(),
    )

    /** One frame through the screen's area, [LOOKS] times at the area's read rate (a still screen). */
    private class Lab(val file: File, val ocrTool: String, val dictionary: JSONObject?, val areas: List<FloatArray>,
        val moving: List<File> = emptyList(), val gameColours: Boolean = false) {
        /** "GTA 6 telefonunu çevir" (-DscreenTextLabPhone=true): the phone's own area after the user's areas. */
        val phoneOn = System.getProperty("screenTextLabPhone") == "true"
        val phoneAt = if (phoneOn) areas.size else -1
        /** The screen's area comes last. */
        val screen = areas.size + if (phoneOn) 1 else 0
        /** Each user area's last read and its OCR lines (frame boxes). */
        val areaReads = HashMap<Int, EvaluatedRead>()
        val areaLines = HashMap<Int, List<Pair<String, CoverBox>>>()
        var frame: BufferedImage = ImageIO.read(file).let(::argb)
        val host = Host().apply {
            // "Oyundaki renkleri koru" on: speaker names and coloured words keep the game's colours.
            speakerColours.setSpeakerColorOptions(true, null)
        }
        val pack get() = GAME_PACK
        /** "ustunde": false in alanlar.json = the user's subtitles stand at their fixed place, not over the English. */
        val overEnglish = System.getProperty("screenTextLabAreas")?.let(::File)?.takeIf { it.isFile }
            ?.let { JSONObject(it.readText()).optBoolean("ustunde", true) } ?: true
        val report = StringBuilder()
        val ocrCache = HashMap<List<Int>, OcrText>()

        val scan = ScreenScan()

        fun run(): Result {
            var luma = smallLuma(frame)
            var before = emptyMap<Any?, Map<*, *>>()
            var lastOcr: OcrText? = null
            var lastRegion = WHOLE
            var lastEvaluated: EvaluatedRead? = null
            report.append("Kare: ${file.name} (${frame.width}x${frame.height})\n")
            areas.forEachIndexed { i, area -> report.append("OCR ${i + 1}: ${area.joinToString(",") { "%.3f".format(it) }}\n") }
            repeat(if (moving.isEmpty()) LOOKS else moving.size) { look ->
                if (look > 0 && moving.isNotEmpty()) {
                    logMoved(look, before).let { before = it }
                    frame = ImageIO.read(moving[look]).let(::argb)
                    luma = smallLuma(frame)
                    ocrCache.clear()
                }
                // The user's areas read first, each its own part of the frame (a HUD area every look: 10/s in the app).
                areas.forEachIndexed { index, area ->
                    val read = ocr(area, ocrPadsBelow(index, screen, phoneAt, area))
                    val evaluated = host.evaluateRead(read, Pixels(crop(area)), index, area, debugOnly = false,
                        ocrStartedAt = host.now, preprocessingMode = 0, dialogueFilter = false)
                    host.deliverRead(index, evaluated, evaluated.selected)
                    areaReads[index] = evaluated
                    areaLines[index] = linesInFrame(read, area)
                }
                if (phoneOn) readPhone()
                val menu = host.screenMenuHolds(host.now)
                val plan = scan.plan(ScreenScan.look(luma), if (menu) null else ScreenScan.owned(areas), host.now)
                val (region, result) = when (plan) {
                    is ScreenScan.Plan.NoText -> {
                        report.append("Bakış ${look + 1}: ScreenScan yazı görmedi (OCR yok)\n")
                        scan.cleared()
                        host.observeScreenMenu(screen, emptyList(), 1, 1, WHOLE, host.now)
                        host.updateCovers(screen, emptyList(), null, emptyList(), null)
                        host.now += READ_MILLIS
                        return@repeat
                    }
                    is ScreenScan.Plan.Reuse -> plan.region to requireNotNull(lastOcr)
                    is ScreenScan.Plan.Read -> plan.region to ocr(plan.region).also { scan.ocrDone(ScreenScan.look(luma), plan, host.now) }
                }
                lastOcr = result
                lastRegion = region
                val pixels = Pixels(crop(region))
                val evaluated = host.evaluateRead(result, pixels, screen, region, debugOnly = false, ocrStartedAt = host.now,
                    preprocessingMode = 0, dialogueFilter = false)
                host.deliverRead(screen, evaluated, evaluated.selected)
                lastEvaluated = evaluated
                report.append("Bakış ${look + 1} (t=${host.now} ms): plan=${plan.javaClass.simpleName} " +
                    "bölge=${region.joinToString(",") { "%.2f".format(it) }} menü=$menu satır=${result.textBlocks.sumOf { it.lines.size }} " +
                    "kaplama birimi=${evaluated.coverUnits?.size ?: 0} ikon=${evaluated.icons.size} " +
                    "menü-zemini=${scan.menuBackdrop} (sakin %${(ScreenScan.look(luma).calmShare * 100).roundToInt()}, öbek ${ScreenScan.look(luma).textGroups})\n")
                host.now += if (host.screenMenuHolds(host.now)) READ_MILLIS / 2 else READ_MILLIS
            }
            val covers = host.lastCovers.values.flatten()
            report.append("\n--- OCR satırları (${if (ocrTool.startsWith(MLKIT)) "ML Kit" else "Vision"}, son okuma) ---\n")
            areaLines.toSortedMap().forEach { (index, lines) ->
                report.append("  OCR ${index + 1}:\n")
                lines.forEach { (text, box) -> report.append("    [${fmt(box)}] $text\n") }
            }
            if (areas.isNotEmpty()) report.append("  Ekran yazıları alanı:\n")
            // The screen's lines inside a user's area are that area's (the app leaves them to it).
            val screenLines = lastOcr?.let { linesInFrame(it, lastRegion) }.orEmpty()
                .filter { (_, box) -> !insideUserArea(box, areas) }
            screenLines.forEach { (text, box) -> report.append("  [${fmt(box)}] $text\n") }
            val ocrLines = areaLines.values.flatten() + screenLines
            // Every area's cover units, for what was covered.
            val units = areaReads.values.flatMap { it.coverUnits.orEmpty() } + lastEvaluated?.coverUnits.orEmpty()
            val icons = areaReads.values.flatMap { it.icons } + lastEvaluated?.icons.orEmpty()
            report.append("\n--- Uygulamanın kararları (OCR günlüğü) ---\n")
            host.ocrLog.lines.distinct().forEach { report.append("  $it\n") }
            report.append("\n--- Son kaplamalar (TV'ye gidenler) ---\n")
            val drawn = covers.map { drawnCover(it) }
            drawn.forEach { report.append("  ${it.describe()}\n") }
            val warnings = warnings(drawn, ocrLines, units)
            report.append("\n--- Uyarılar ---\n")
            if (warnings.isEmpty()) report.append("  (yok)\n")
            warnings.forEach { report.append("  ! $it\n") }
            if (host.missing.isNotEmpty()) {
                report.append("\n--- Sözlükte olmayan metinler (sahte çeviri [TR] … ile çizildi) ---\n")
                host.missing.forEach { report.append("  $it\n") }
            }
            val headline = "${ocrLines.size} OCR satırı, ${covers.size} kaplama, ${icons.size} ikon, " +
                "menü=${host.screenMenuHolds(host.now)}"
            return Result(paint(drawn), debug(ocrLines, units, icons, lastRegion, drawn), report.toString(), headline, warnings, host.missing,
                icons)
        }

        /** The covers a read added, dropped or changed (text, colours, place), for [moving] frames. */
        fun logMoved(look: Int, before: Map<Any?, Map<*, *>>): Map<Any?, Map<*, *>> {
            val now = host.lastCovers.values.flatten().associateBy { it["id"] }
            fun name(item: Map<*, *>) = "«${(item["text"] as String).trim()}»"
            for ((id, item) in now) {
                val old = before[id]
                if (old == null) { report.append("  DEGISTI $look YENI ${name(item)}\n"); continue }
                if (old["text"] != item["text"]) report.append("  DEGISTI $look METIN ${name(old)} → ${name(item)}\n")
                if (old["background"] != item["background"] || old["textColor"] != item["textColor"]) report.append("  DEGISTI $look RENK ${name(item)} " +
                    "${hex(old["background"] as? Int ?: 0)}/${hex(old["textColor"] as? Int ?: 0)} → ${hex(item["background"] as? Int ?: 0)}/${hex(item["textColor"] as? Int ?: 0)}\n")
                if (listOf("left", "top", "width").any { kotlin.math.abs(old[it] as Double - item[it] as Double) > 0.003 }) report.append("  DEGISTI $look YER ${name(item)} " +
                    "${listOf("left", "top", "width").joinToString(" ") { "%.3f→%.3f".format(old[it] as Double, item[it] as Double) }}\n")
            }
            before.filterKeys { it !in now }.values.forEach { report.append("  DEGISTI $look GITTI ${name(it)}\n") }
            return now
        }

        /** The GTA 6 phone's area, cut around the phone as SubtitleOcrController.readPhone does. */
        fun readPhone() {
            val capture = GtaPhone.CAPTURE
            val seen = host.phone.seenScreen(host.now)
            val found = if (seen != null) null else {
                val small = BufferedImage(PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT, BufferedImage.TYPE_INT_ARGB)
                small.createGraphics().run { drawImage(crop(capture), 0, 0, PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT, null); dispose() }
                val luma = small.getRGB(0, 0, PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT, null, 0, PHONE_LOOK_WIDTH).map { pixel ->
                    (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000 }
                GtaPhone.locate(luma.toIntArray(), PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT, capture)
            }
            val region = phoneCutRegion(seen, found, capture)
            val evaluated = host.evaluateRead(ocr(region), Pixels(crop(region)), phoneAt, region, debugOnly = false,
                ocrStartedAt = host.now, preprocessingMode = 0, dialogueFilter = false)
            host.deliverRead(phoneAt, evaluated, evaluated.selected)
            areaReads[phoneAt] = evaluated
        }

        /**
         * The recognizer over [region] of the frame (cached: the frame does not change). [padBelow]: rows added below it, as
         * the app reads a user's area down to the frame's bottom edge (ocrPadsBelow).
         */
        fun ocr(region: FloatArray, padBelow: Boolean = false): OcrText {
            val rect = pixelRect(region)
            return ocrCache.getOrPut(rect + (if (padBelow) 1 else 0)) {
                if (ocrTool.startsWith(MLKIT)) return@getOrPut mlKitRead(crop(region), padBelow, ocrTool.removePrefix(MLKIT).toInt())
                val process = ProcessBuilder(listOf(ocrTool, file.path) + rect.map(Int::toString) +
                    (if (padBelow) listOf("en-US", "--alta-bosluk") else emptyList()))
                    .redirectErrorStream(false).start()
                val json = process.inputStream.bufferedReader().readText()
                check(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0) {
                    "vision_ocr hata verdi: ${process.errorStream.bufferedReader().readText()}"
                }
                val lines = JSONObject(json).getJSONArray("lines")
                groupVisionLines((0 until lines.length()).map { i ->
                    val line = lines.getJSONObject(i)
                    val confidence = line.getDouble("confidence").toFloat()
                    val corners = line.getJSONArray("corners").let { c -> (0 until c.length()).map { j ->
                        c.getJSONArray(j).let { p -> OcrPoint(p.getInt(0), p.getInt(1)) } } }
                    val elements = line.getJSONArray("elements").let { e -> (0 until e.length()).map { j ->
                        e.getJSONObject(j).let { w -> OcrElement(w.getString("text"), rect(w.getJSONArray("box")), confidence) } } }
                    visionLine(line.getString("text"), rect(line.getJSONArray("box")), corners, elements, confidence)
                })
            }
        }

        /** ML Kit's own blocks, as the Android app takes them (MlKitOcrText.kt), from tool/screen_text_lab/mlkit_okuyucu. */
        fun mlKitRead(part: BufferedImage, padBelow: Boolean, port: Int): OcrText {
            val image = if (!padBelow) part else BufferedImage(part.width, part.height + ocrBottomPadding(part.height), BufferedImage.TYPE_INT_ARGB)
                .also { padded ->
                    val g = padded.createGraphics()
                    g.color = Color(ocrPaddingColor(Pixels(part)), true)
                    g.fillRect(0, 0, padded.width, padded.height)
                    g.drawImage(part, 0, 0, null)
                    g.dispose()
                }
            // The emulator needs seconds per read: the same pixels' answer is kept beside the frames.
            val kept = File(file.absoluteFile.parentFile.parentFile, "mlkit-okumalari/${pixelKey(image)}.json")
            val answer = if (kept.isFile) JSONObject(kept.readText()) else {
                val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
                Socket("127.0.0.1", port).use { socket ->
                    socket.soTimeout = 120_000
                    DataOutputStream(socket.getOutputStream()).run { writeInt(png.size); write(png); flush() }
                    DataInputStream(socket.getInputStream()).run { ByteArray(readInt()).also(::readFully) }
                }.toString(Charsets.UTF_8).let(::JSONObject).also { read ->
                    check(!read.has("error")) { "ML Kit okuyamadı: ${read.getString("error")}" }
                    kept.parentFile.mkdirs()
                    kept.writeText(read.toString())
                }
            }
            fun JSONObject.box() = optJSONArray("box")?.let(::rect)
            return OcrText(answer.getString("text"), answer.getJSONArray("blocks").objects().map { block ->
                OcrTextBlock(block.getString("text"), block.box(), block.getJSONArray("lines").objects().map { line ->
                    OcrLine(line.getString("text"), line.box(),
                        line.getJSONArray("corners").let { c -> Array(c.length()) { c.getJSONArray(it).let { p -> OcrPoint(p.getInt(0), p.getInt(1)) } } },
                        line.getJSONArray("elements").objects().map { OcrElement(it.getString("text"), it.box(), it.getDouble("confidence").toFloat()) },
                        line.getDouble("confidence").toFloat(), line.getDouble("angle").toFloat())
                })
            })
        }

        private fun pixelKey(image: BufferedImage): String {
            val rgb = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
            val bytes = ByteBuffer.allocate(8 + rgb.size * 4).putInt(image.width).putInt(image.height)
            bytes.asIntBuffer().put(rgb)
            return MessageDigest.getInstance("SHA-1").digest(bytes.array()).joinToString("") { "%02x".format(it) }
        }

        private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

        fun pixelRect(region: FloatArray): List<Int> {
            val left = (region[0] * frame.width).toInt().coerceIn(0, frame.width - 1)
            val top = (region[1] * frame.height).toInt().coerceIn(0, frame.height - 1)
            val width = (region[2] * frame.width).toInt().coerceIn(1, frame.width - left)
            val height = (region[3] * frame.height).toInt().coerceIn(1, frame.height - top)
            return listOf(left, top, width, height)
        }

        fun crop(region: FloatArray): BufferedImage {
            val (left, top, width, height) = pixelRect(region)
            return argb(frame.getSubimage(left, top, width, height))
        }

        fun linesInFrame(result: OcrText, region: FloatArray): List<Pair<String, CoverBox>> {
            val (_, _, width, height) = pixelRect(region)
            return result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                line.boundingBox?.let { line.text to frameBox(it, width, height, region) }
            }
        }

        // ---- Drawing, as the phone and TV draw a "fit" cover (_buildLabelCover) ----

        inner class Drawn(val item: Map<*, *>) {
            val text = item["text"] as String
            val box = CoverBox((item["left"] as Double).toFloat(), (item["top"] as Double).toFloat(),
                ((item["left"] as Double) + (item["width"] as Double)).toFloat(), ((item["top"] as Double) + (item["height"] as Double)).toFloat())
            val lineHeight = (item["lineHeight"] as Double).toFloat()
            /** "GTA 6 telefonunu çevir": receivers draw the phone's bubbles in the app's own style (gtaPhoneStyles, lib/services). */
            val bubble = item["area"] in BUBBLES
            val background = (item["background"] as? Int) ?: BUBBLES[item["area"]] ?: DEFAULT_BACKGROUND
            val textColor = (item["textColor"] as? Int) ?: if (bubble) BUBBLE_TEXT else DEFAULT_TEXT
            val gameColours = item["background"] != null
            /** Speaker names and coloured words: (start, end, RGB), as receivers paint them. */
            @Suppress("UNCHECKED_CAST")
            val spans = (item["speakerColors"] as? List<Map<String, Int>>).orEmpty()
                .map { Triple(it.getValue("start"), it.getValue("end"), it.getValue("color")) }
            @Suppress("UNCHECKED_CAST")
            val icons = (item["icons"] as? List<String>).orEmpty()
            val multiLine = box.height >= lineHeight * 1.6f
            /** A subtitle keeps its size: its box grows and wraps (SubtitleCoverLayout.maxWidth); only labels shrink. */
            val fit = item["fit"] == true
            val px = pixels(box)
            var fontSize = 0f
            var shrunk = 1f
            var rect = px
            var wrapped: List<String> = emptyList()

            init { layout() }

            private fun layout() {
                val g = frame.createGraphics()
                if (multiLine) {
                    val lineHeightPx = px.height * lineHeight / box.height
                    fontSize = max(6f, min(MAX_FONT, lineHeightPx * 0.95f))
                    rect = Rect(px.left - 2, px.top - 2, px.right + 2, px.bottom + 2)
                    // GameSubtitleText shrinks until the wrapped text fits the block.
                    val start = fontSize
                    while (true) {
                        wrapped = wrap(g, text, fontSize, rect.width - 4f)
                        if (wrapped.size * fontSize * LINE_SPACING <= rect.height || fontSize <= 6f) break
                        fontSize *= 0.95f
                    }
                    shrunk = fontSize / start
                } else if (!fit) {
                    fontSize = max(6f, min(MAX_FONT, px.height * 0.95f))
                    wrapped = wrap(g, text, fontSize, min(frame.width * 0.92f, max(px.width * 1.6f, frame.width * 0.5f)))
                    val w = max(px.width + 4f, wrapped.maxOf { measure(g, it, fontSize) } + 8)
                    val h = max(px.height + 4f, wrapped.size * fontSize * LINE_SPACING + 4)
                    val cx = (px.left + px.right) / 2f
                    val cy = (px.top + px.bottom) / 2f
                    val top = min(cy - h / 2, frame.height - h)
                    rect = Rect((cx - w / 2).roundToInt(), top.roundToInt(), (cx + w / 2).roundToInt(), (top + h).roundToInt())
                } else {
                    fontSize = max(6f, min(MAX_FONT, px.height * 0.95f))
                    val start = fontSize
                    val allowed = px.width * 1.05f
                    val width = measure(g, text, fontSize)
                    if (width > allowed && width > 0) fontSize = max(fontSize * 0.5f, fontSize * allowed / width)
                    shrunk = fontSize / start
                    val textWidth = measure(g, text, fontSize) + 4
                    val w = max(px.width + 2f, textWidth)
                    val h = max(px.height + 2f, fontSize * 1.1f + 2)
                    val cx = (px.left + px.right) / 2f
                    val cy = (px.top + px.bottom) / 2f
                    rect = Rect((cx - w / 2).roundToInt(), (cy - h / 2).roundToInt(), (cx + w / 2).roundToInt(), (cy + h / 2).roundToInt())
                    wrapped = listOf(text)
                }
                g.dispose()
            }

            /** Text still wider than its box after the half-size limit: it spills over what is beside it. */
            val overflow get() = fit && !multiLine && rect.width > px.width * 1.15f + 6

            fun describe() = "#${item["id"]} [${fmt(box)}] font=${fontSize.roundToInt()}px" +
                (if (shrunk < 0.99f) " küçültme=%${(shrunk * 100).roundToInt()}" else "") +
                (if (multiLine) " çok-satır" else "") + (if (gameColours) " oyun-renkleri bg=${hex(background)} yazı=${hex(textColor)}" else if (bubble) " balon-stili bg=${hex(background)}" else " varsayılan-arka-plan") +
                (if (icons.isNotEmpty()) " ikon=${icons.size}" else "") + " «${text.replace(ICON_PLACEHOLDER, '◆')}»" +
                spans.joinToString("") { (start, end, color) -> " renkli=«${text.substring(start, end)}»${hex(color)}" }
        }

        fun drawnCover(item: Map<*, *>) = Drawn(item)

        fun paint(drawn: List<Drawn>): BufferedImage {
            val image = argb(frame)
            val g = image.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            for (cover in drawn) {
                g.color = Color(cover.background or OPAQUE, true)
                g.fillRoundRect(cover.rect.left, cover.rect.top, cover.rect.width, cover.rect.height, 6, 6)
                g.color = Color(cover.textColor or OPAQUE, true)
                g.font = font(cover.fontSize)
                val metrics = g.fontMetrics
                val lineStep = cover.fontSize * LINE_SPACING
                val blockHeight = cover.wrapped.size * lineStep
                var y = cover.rect.top + (cover.rect.height - blockHeight) / 2f + metrics.ascent.toFloat() * 0.92f
                val icons = cover.icons.mapNotNull { png -> runCatching { ImageIO.read(Base64.getDecoder().decode(png).inputStream()) }.getOrNull() }
                var iconIndex = 0
                var cursor = 0
                for (line in cover.wrapped) {
                    val width = measure(g, line, cover.fontSize)
                    if (RIGHT_TO_LEFT) {
                        // Where the line starts in the text, for the coloured spans.
                        val start = cover.text.indexOf(line, cursor).takeIf { it >= 0 } ?: cursor
                        cursor = start + line.length
                        val styled = AttributedString(line)
                        styled.addAttribute(TextAttribute.FONT, g.font)
                        styled.addAttribute(TextAttribute.RUN_DIRECTION, TextAttribute.RUN_DIRECTION_RTL)
                        styled.addAttribute(TextAttribute.FOREGROUND, Color(cover.textColor or OPAQUE, true))
                        for ((from, to, color) in cover.spans) if (from >= start && to <= start + line.length && from < to)
                            styled.addAttribute(TextAttribute.FOREGROUND, Color(color or OPAQUE, true), from - start, to - start)
                        line.forEachIndexed { at, char ->
                            if (char != ICON_PLACEHOLDER) return@forEachIndexed
                            val icon = icons.getOrNull(iconIndex++) ?: return@forEachIndexed
                            val height = cover.fontSize.roundToInt().coerceAtLeast(1)
                            val scaled = BufferedImage((cover.fontSize * icon.width / icon.height).roundToInt().coerceAtLeast(1), height, BufferedImage.TYPE_INT_ARGB)
                            scaled.createGraphics().run { drawImage(icon, 0, 0, scaled.width, scaled.height, null); dispose() }
                            styled.addAttribute(TextAttribute.CHAR_REPLACEMENT, ImageGraphicAttribute(scaled,
                                GraphicAttribute.ROMAN_BASELINE, 0f, height * 0.8f), at, at + 1)
                        }
                        val layout = TextLayout(styled.iterator, g.fontRenderContext)
                        layout.draw(g, if (cover.multiLine) cover.rect.right - 3f - layout.advance else cover.rect.left + (cover.rect.width - layout.advance) / 2f, y)
                        y += lineStep
                        continue
                    }
                    var x = if (cover.multiLine) cover.rect.left + 3f else cover.rect.left + (cover.rect.width - width) / 2f
                    // Where the line starts in the text, for the coloured spans.
                    var at = cover.text.indexOf(line, cursor).takeIf { it >= 0 } ?: cursor
                    cursor = at + line.length
                    // Icons are drawn where the translation holds ICON_PLACEHOLDER.
                    for ((i, piece) in line.split(ICON_PLACEHOLDER).withIndex()) {
                        if (i > 0) {
                            at++
                            val icon = icons.getOrNull(iconIndex++)
                            val size = cover.fontSize
                            if (icon != null) g.drawImage(icon, x.roundToInt(), (y - metrics.ascent * 0.85f).roundToInt(),
                                (size * icon.width / icon.height).roundToInt(), size.roundToInt(), null)
                            x += if (icon != null) size * icon.width / icon.height else size
                        }
                        // The piece cut where a coloured span starts or ends.
                        val cuts = (listOf(0, piece.length) + cover.spans.flatMap { (start, end, _) -> listOf(start - at, end - at) })
                            .filter { it in 0..piece.length }.distinct().sorted()
                        for ((from, to) in cuts.zipWithNext()) {
                            val color = cover.spans.firstOrNull { (start, end, _) -> at + from >= start && at + from < end }?.third
                            g.color = Color((color ?: cover.textColor) or OPAQUE, true)
                            val part = piece.substring(from, to)
                            g.drawString(part, x, y)
                            x += g.fontMetrics.stringWidth(part)
                        }
                        at += piece.length
                    }
                    y += lineStep
                }
            }
            g.dispose()
            return image
        }

        /** OCR lines (green: covered, red: left in English), the ScreenScan crop (yellow), icons (cyan), covers (outline). */
        fun debug(lines: List<Pair<String, CoverBox>>, units: List<CoverUnit>, icons: List<ButtonIcon>, region: FloatArray,
            drawn: List<Drawn>): BufferedImage {
            val image = argb(frame)
            val g = image.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.color = Color(0, 0, 0, 110)
            g.fillRect(0, 0, image.width, image.height)
            g.stroke = BasicStroke(3f)
            g.color = Color(255, 220, 0)
            pixels(CoverBox(region[0], region[1], region[0] + region[2], region[1] + region[3])).let { g.drawRect(it.left, it.top, it.width, it.height) }
            // The user's areas, numbered as in the app.
            g.color = Color(255, 80, 255)
            g.font = Font("SansSerif", Font.BOLD, 22)
            areas.forEachIndexed { i, area ->
                pixels(CoverBox(area[0], area[1], area[0] + area[2], area[1] + area[3])).let {
                    g.drawRect(it.left, it.top, it.width, it.height)
                    g.drawString("OCR ${i + 1}", it.left + 4, it.top + 22)
                }
            }
            g.font = Font("SansSerif", Font.BOLD, 15)
            for ((text, box) in lines) {
                val covered = units.any { overlapShare(box, it.box) > 0.5f }
                val r = pixels(box)
                g.stroke = BasicStroke(2f)
                g.color = if (covered) Color(40, 230, 90) else Color(255, 60, 60)
                g.drawRect(r.left, r.top, r.width, r.height)
                g.drawString(text.take(60), r.left.toFloat(), max(14, r.top - 3).toFloat())
            }
            g.stroke = BasicStroke(3f)
            g.color = Color(0, 220, 255)
            icons.forEach { icon -> pixels(icon.box).let { g.drawRect(it.left - 2, it.top - 2, it.width + 4, it.height + 4) } }
            g.stroke = BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(6f, 4f), 0f)
            g.color = Color(255, 255, 255, 200)
            drawn.forEach { g.drawRect(it.rect.left, it.rect.top, it.rect.width, it.rect.height) }
            g.font = Font("SansSerif", Font.BOLD, 18)
            g.color = Color.WHITE
            g.drawString("yeşil: çevrildi   kırmızı: İngilizce kaldı   sarı: ekran yazısı bölgesi   pembe: OCR alanı   camgöbeği: ikon   kesikli: kaplama", 12, image.height - 14)
            g.dispose()
            return image
        }

        fun warnings(drawn: List<Drawn>, lines: List<Pair<String, CoverBox>>, units: List<CoverUnit>): List<String> {
            val out = mutableListOf<String>()
            // Numbers stay as they are; only lines with words count.
            val worded = lines.filter { (text, _) -> text.count(Char::isLetter) >= 2 }
            val left = worded.filter { (_, box) -> units.none { overlapShare(box, it.box) > 0.5f } }
            if (left.isNotEmpty()) out += "${left.size}/${worded.size} yazılı OCR satırı İngilizce kaldı: " +
                left.take(12).joinToString(" | ") { it.first } + if (left.size > 12) " …" else ""
            // A button glyph OCR read as a letter or a sign ("•: Map", "(A) :OK", "® Back") is translated with it.
            for (cover in drawn) {
                val source = units.firstOrNull { overlapShare(it.box, cover.box) > 0.5f }?.text ?: continue
                if (ICON_AS_TEXT.containsMatchIn(source)) out += "İkon yazı sanıldı: «$source» → «${cover.text}»"
            }
            drawn.filter { it.overflow }.forEach { out += "Kaplama İngilizceden çok taşıyor (yanındakini örtebilir): «${it.text}» (kutu ${it.px.width}px, çizilen ${it.rect.width}px)" }
            drawn.filter { it.shrunk < 0.7f }.forEach { out += "Çeviri sığmadı, yazı %${(it.shrunk * 100).roundToInt()} boyuta küçüldü: «${it.text}»" }
            drawn.filter { it.fontSize < 14f }.forEach { out += "Yazı çok küçük (${it.fontSize.roundToInt()}px @1080p): «${it.text}»" }
            for (i in drawn.indices) for (j in i + 1 until drawn.size) {
                if (overlapPx(drawn[i].rect, drawn[j].rect) > 0.15f) out += "Kaplamalar üst üste: «${drawn[i].text}» / «${drawn[j].text}»"
            }
            drawn.filter { !it.gameColours && !it.bubble }.takeIf { it.isNotEmpty() }?.let { plain ->
                out += "${plain.size} kaplama oyunun rengini ölçemedi, varsayılan siyah zemin: " + plain.take(6).joinToString(" | ") { it.text }
            }
            return out
        }

        fun pixels(box: CoverBox) = Rect((box.left * frame.width).roundToInt(), (box.top * frame.height).roundToInt(),
            (box.right * frame.width).roundToInt(), (box.bottom * frame.height).roundToInt())

        // ---- The host: the screen's area alone (index 0), no game pack, Turkish target, a dictionary as the engine ----

        inner class Host : OcrHost {
            var now = 10_000L
            val missing = sortedSetOf<String>()
            /** The last covers sent, per wire area (receivers keep one list per area). */
            val lastCovers = HashMap<Any?, List<Map<*, *>>>()
            override var screenMenuBeside = false
            override var gtaPhoneBeside = false
            override val screenMenu = MenuState()
            override var screenMenuLogged = false
            override var screenWordBoxes: List<CoverBox> = emptyList()
            override val screenItemColours: MutableMap<Int, TextColours> = HashMap()
            override val screenColourHold = ScreenColourHold()
            override val coverColorVersions: MutableMap<Int, Int> = HashMap()
            val trackers = HashMap<Int, SubtitleCoverTracker>()
            override fun removeCoverTracker(index: Int) = trackers.remove(index)
            override fun applyScreenMenuSettings(regionIndex: Int, active: Boolean) {
                ocrLog.info("MENU ${if (active) "açıldı (okuma 3/sn)" else "kapandı"}")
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
            override val regions = areas + (if (phoneOn) listOf(GtaPhone.CAPTURE) else emptyList()) + listOf(ScreenText.REGION)
            override val regionSettings = areas.map { OcrRegionSettings(gameColours = gameColours) } +
                (if (phoneOn) listOf(GtaPhone.SETTINGS) else emptyList()) + listOf(ScreenText.SETTINGS)
            override val sampleIntervalMillis = READ_MILLIS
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
            /** A user area's line (OCR 1): translated from the dictionary at once, as the engine would a moment later. */
            override fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) {
                val translated = dictionaryTranslation(sourceText) ?: "[TR] ${sourceText.trim()}".also { missing += sourceText.trim() }
                translationCache[key] = translated
                state.visibleSince = now
                emitSubtitleText(index, sourceText, translated, "live_translation", "opus")
            }
            override fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) {}
            override fun translate(index: Int, state: RegionState, key: String, sourceText: String) {}
            override fun ensureTranslationModel() {}
            override val screenIndex = screen
            override val phoneIndex = phoneAt
            override val targetLanguageCode = TARGET
            override val phone = GtaPhoneReads(HashMap(), HashSet())
            override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
            override val speakerColours = SpeakerColours()
            override val iconReads = IconReads(HashMap())
            override val ocrLog = LabLog()
            override fun hudCoverArea(index: Int) = index == screenIndex || (index >= 0 && index == phoneIndex) ||
                regions.getOrNull(index)?.let { !isSubtitleShapedRegion(it) } == true
            override fun targetIsTurkish() = TARGET == "tr"
            override fun isCloudEngine() = false
            override fun coverTracker(index: Int) = trackers.getOrPut(index) { SubtitleCoverTracker() }
            val labels = HashMap<String, String>()

            /** The live engine: a request is answered before the next read, from the dictionary (else "[TR] English"). */
            override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? {
                labels[key]?.let { return it }
                // Not in the dictionary: "[TR] English", so it is drawn in the user's areas too (a translation that only
                // repeats the English is dropped there).
                if (request) labels[key] = dictionaryTranslation(text) ?: "[TR] ${text.trim()}".also { missing += text.trim() }
                return null
            }

            fun dictionaryTranslation(text: String): String? {
                val d = dictionary ?: return null
                val trimmed = text.trim()
                return d.optString(trimmed).takeIf { it.isNotEmpty() }
                    ?: d.keys().asSequence().firstOrNull { canonicalTranslationKey(it) == canonicalTranslationKey(trimmed) }
                        ?.let { d.getString(it).takeIf(String::isNotEmpty) }
            }

            override val screenMenuBackdrop get() = scan.menuBackdrop
            override val screenMapPanel get() = scan.mapPanel
            override fun screenMenuHolds(now: Long) = screenTextOptions.menu && screenMenu.active(now)
            override fun elapsedRealtime() = now
            override fun showsPackLine(index: Int) = pack != null && regionStates.getOrNull(index)?.memoryMatchedKey != null
            override fun coverColoursOutdated(index: Int) = false
            override fun coverEnabled(index: Int) = overEnglish || index >= areas.size
            override fun partialHold(index: Int) = PartialReadHold()
            override fun sendEvent(event: Map<String, Any?>) {
                if (event["type"] == "subtitleText") ocrLog.info("ALTYAZI alan=${event["regionIndex"]} «${event["text"]}» renk=${event["speakerColors"]}")
                if (event["type"] == "subtitleCovers") lastCovers[event["regionIndex"]] = (event["items"] as List<*>).filterIsInstance<Map<*, *>>()
            }
        }
    }

    private class LabLog : OcrLog {
        val lines = mutableListOf<String>()
        override val enabled = true
        override fun info(message: String) { lines.add(message) }
        override fun debug(message: String) { lines.add(message) }
    }

    private class Pixels(val image: BufferedImage) : OcrPixels {
        override val width = image.width
        override val height = image.height
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int) = image.getRGB(x, y)
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            image.getRGB(x, y, width, height, pixels, offset, stride)
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int): String {
            val bytes = ByteArrayOutputStream()
            ImageIO.write(image.getSubimage(left, top, width, height), "png", bytes)
            return Base64.getEncoder().encodeToString(bytes.toByteArray())
        }
        override fun pngBase64Of(argb: IntArray, width: Int, height: Int): String {
            val part = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, width, height, argb, 0, width) }
            val bytes = ByteArrayOutputStream()
            ImageIO.write(part, "png", bytes)
            return Base64.getEncoder().encodeToString(bytes.toByteArray())
        }
    }

    data class Rect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    private companion object {
        const val PHONE_LOOK_WIDTH = 168
        const val PHONE_LOOK_HEIGHT = 90
        const val MLKIT = "mlkit:"
        /** Reads of one still frame: enough for two-frame label requests, the HUD settle and the menu watch. */
        const val LOOKS = 8
        /** The screen's area reads at 1.5 a second (ScreenText.SETTINGS); a menu twice as fast. */
        const val READ_MILLIS = 667L
        val WHOLE = floatArrayOf(0f, 0f, 1f, 1f)
        /** The subtitle font (22 dp) on a 1080p TV of 540 dp: a label is never drawn larger. */
        const val MAX_FONT = 44f
        const val LINE_SPACING = 1.15f
        const val OPAQUE = 0xFF000000.toInt()
        /** The first area's default look (subtitle_settings.dart): black, white text. */
        val BUBBLES = mapOf<Any?, Int>(GtaPhone.AREA_INCOMING to 0xFFF6EFE8.toInt(), GtaPhone.AREA_OUTGOING to 0xFFD3DCF4.toInt())
        const val BUBBLE_TEXT = 0xFF2A2A2A.toInt()
        const val DEFAULT_BACKGROUND = 0xFF000000.toInt()
        const val DEFAULT_TEXT = 0xFFFFFFFF.toInt()
        /** A button glyph read as text at a label's start or end: "•: Map", "(A) :OK", "® Back", "Ⓐ", "X :Remove". */
        val ICON_AS_TEXT = Regex("""(^|\s)([•●○◯®©™ⓐ-ⓩⒶ-Ⓩ□△✕]|\([A-Z0-9]\)|[A-Z0-9]{1,2}\s*:)(\s|:|$)""")

        fun argb(source: BufferedImage): BufferedImage {
            val copy = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB)
            copy.createGraphics().apply { drawImage(source, 0, 0, null); dispose() }
            return copy
        }

        /** ScreenScan's look: 640×360, nearest pixel (Bitmap.createScaledBitmap(…, false)). */
        fun smallLuma(image: BufferedImage) = IntArray(ScreenScan.WIDTH * ScreenScan.HEIGHT) { i ->
            val x = (i % ScreenScan.WIDTH) * image.width / ScreenScan.WIDTH
            val y = (i / ScreenScan.WIDTH) * image.height / ScreenScan.HEIGHT
            val pixel = image.getRGB(x, y)
            (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
        }

        fun rect(box: JSONArray) = OcrRect(box.getInt(0), box.getInt(1), box.getInt(2), box.getInt(3))

        fun font(size: Float): Font = Font("SansSerif", Font.PLAIN, 1).deriveFont(size)

        fun measure(g: Graphics2D, text: String, size: Float): Float {
            val metrics = g.getFontMetrics(font(size))
            return text.split(ICON_PLACEHOLDER).sumOf { metrics.stringWidth(it) }.toFloat() +
                (text.count { it == ICON_PLACEHOLDER } * size)
        }

        fun wrap(g: Graphics2D, text: String, size: Float, width: Float): List<String> {
            val lines = mutableListOf<String>()
            var line = ""
            for (word in text.split(' ').filter { it.isNotEmpty() }) {
                val next = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && measure(g, next, size) > width) { lines += line; line = word } else line = next
            }
            if (line.isNotEmpty()) lines += line
            return lines
        }

        fun overlapShare(a: CoverBox, b: CoverBox): Float {
            val w = min(a.right, b.right) - max(a.left, b.left)
            val h = min(a.bottom, b.bottom) - max(a.top, b.top)
            if (w <= 0f || h <= 0f) return 0f
            val area = (a.right - a.left) * (a.bottom - a.top)
            return if (area <= 0f) 0f else w * h / area
        }

        fun overlapPx(a: Rect, b: Rect): Float {
            val w = min(a.right, b.right) - max(a.left, b.left)
            val h = min(a.bottom, b.bottom) - max(a.top, b.top)
            if (w <= 0 || h <= 0) return 0f
            return w.toFloat() * h / min(a.width * a.height, b.width * b.height).coerceAtLeast(1)
        }

        fun fmt(box: CoverBox) = "%.3f,%.3f→%.3f,%.3f".format(box.left, box.top, box.right, box.bottom)
        fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)
    }
}

/** The language translated into (-Dil); Arabic and the like are laid out from right to left, as GameSubtitleText does. */
private val TARGET = System.getProperty("screenTextLabTarget")?.takeIf { it.isNotBlank() } ?: "tr"
private val RIGHT_TO_LEFT = TARGET in setOf("ar", "fa", "he", "ur")

/** The chosen game's pack (-Paket, or paket.json in the frames' folder), read once for all frames; .json or .json.gz. */
private val GAME_PACK: GameTranslationMemory? by lazy {
    val file = System.getProperty("screenTextLabPack")?.takeIf { it.isNotBlank() }?.let(::File)?.also { require(it.isFile) { "Paket yok: $it" } }
        ?: System.getProperty("screenTextLabDict")?.let { File(File(it).parentFile, "paket.json") }?.takeIf { it.isFile }
        ?: return@lazy null
    val input = file.inputStream().buffered().let { if (file.extension == "gz") java.util.zip.GZIPInputStream(it) else it }
    input.reader(Charsets.UTF_8).buffered().use { GameTranslationMemory.parse("paket", "en", TARGET, packJsonReader(it)) }
}
