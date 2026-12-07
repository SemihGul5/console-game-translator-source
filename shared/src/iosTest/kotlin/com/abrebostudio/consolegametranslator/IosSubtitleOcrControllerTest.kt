package com.abrebostudio.consolegametranslator

import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.posix.usleep
import kotlin.concurrent.AtomicInt
import kotlin.test.*

/** The iOS controller end to end with a fake platform: reads → shared decisions → events (IosSubtitleOcrController). */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class IosSubtitleOcrControllerTest {
    private class FakeCrop(override val pixels: BgraOcrPixels) : IosOcrCropHandle {
        override val copyMs = 1
        override val cropMs = 0
    }

    /** Crops have Android's sizes (iosOcrCrop on 1280×720) and dark gray pixels; [read] says what Vision sees. */
    private class FakePlatform(line: String) : IosOcrPlatform {
        private val events = mutableListOf<Map<String, Any?>>()
        private val crops = mutableListOf<List<Float>>()
        private val images = mutableListOf<Pair<Int, Int>>()
        val translations = AtomicInt(0)
        private val lock = AtomicInt(0)
        var corrections: String? = null
        @kotlin.concurrent.Volatile var read: (BgraOcrPixels) -> Pair<String, Float>? = { line to 0.95f }

        private fun <T> locked(work: () -> T): T {
            while (!lock.compareAndSet(0, 1)) usleep(100u)
            try { return work() } finally { lock.value = 0 }
        }

        override fun crop(left: Float, top: Float, width: Float, height: Float, captureScale: Float): IosOcrCropHandle {
            locked { crops.add(listOf(left, top, width, height)) }
            val plan = iosOcrCrop(1280, 720, left, top, width, height, captureScale)
            return FakeCrop(BgraOcrPixels(plan.width, plan.height, IntArray(plan.width * plan.height) { GRAY }))
        }

        override fun image(pixels: BgraOcrPixels): IosOcrCropHandle {
            locked { images.add(pixels.width to pixels.height) }
            return FakeCrop(pixels)
        }

        override fun recognize(crop: IosOcrCropHandle, sourceLanguage: String): OcrText {
            val (line, confidence) = read(crop.pixels) ?: return OcrText("", emptyList())
            val right = minOf(crop.pixels.width - 10, 20 + line.length * 9)
            val box = OcrRect(20, 18, right, 42)
            val corners = listOf(OcrPoint(20, 18), OcrPoint(right, 18), OcrPoint(right, 42), OcrPoint(20, 42))
            val words = line.split(' ').map { OcrElement(it, box, confidence) }
            return visionOcrText(listOf(visionOcrLine(line, box, corners, words, confidence)))
        }

        override fun ocrCorrections() = corrections
        val downloaded = mutableSetOf<String>()
        val cacheDirectory = NSTemporaryDirectory() + "ios-cloud-test-${systemNanoTime()}"
        override fun isTranslationModelDownloaded(language: String) = language in downloaded
        var appleLanguages = emptySet<String>()
        var appleInstalled = true
        override fun appleTranslationLanguages() = appleLanguages
        override fun ensureAppleTranslation(source: String, target: String, done: (Boolean) -> Unit) = done(appleInstalled)
        override fun appleTranslate(source: String, target: String, text: String, done: (String?) -> Unit) = done("APPLE: $text")
        override fun cloudCacheDirectory() = cacheDirectory
        fun statuses(): List<String> = locked {
            events.filter { it["type"] == "subtitleOcrStatus" }.mapNotNull { it["status"] as? String }
        }
        fun subtitleEngines(): List<String> = locked {
            events.filter { it["type"] == "subtitleText" }.mapNotNull { it["translationEngine"] as? String }
        }
        override fun translationLanguages() = setOf("en", "tr")
        override fun ensureTranslationModel(source: String, target: String, done: (Boolean) -> Unit) = done(true)
        override fun translate(source: String, target: String, text: String, done: (String?) -> Unit) {
            translations.incrementAndGet()
            done("TR: $text")
        }
        override fun hasAccess() = true
        override fun emit(event: Map<String, Any?>) = locked { events.add(event); Unit }
        private val logs = mutableListOf<String>()
        override fun log(message: String) = locked { logs.add(message); Unit }
        fun logLines(): List<String> = locked { logs.toList() }

        fun subtitleTexts(): List<String> = locked {
            events.filter { it["type"] == "subtitleText" }.mapNotNull { it["text"] as? String }
        }
        fun cropAreas(): List<List<Float>> = locked { crops.toList() }
        fun imageSizes(): List<Pair<Int, Int>> = locked { images.toList() }
        fun eventsText(): String = locked { events.toString() }
    }

    private val area = mapOf("left" to 0.21, "top" to 0.78, "width" to 0.58, "height" to 0.22)
    private val settings = mapOf<Any?, Any?>(
        "ocrRegions" to listOf(area),
        "ocrRegionSettings" to emptyList<Any>(), "sampleRateHz" to 10.0, "ocrCaptureScale" to 1.0,
        "sourceLanguageCode" to "en", "targetLanguageCode" to "tr",
    )

    private fun waitFor(timeoutMillis: Long = 5_000, done: () -> Boolean): Boolean {
        val deadline = systemNanoTime() / 1_000_000 + timeoutMillis
        while (systemNanoTime() / 1_000_000 < deadline) {
            if (done()) return true
            usleep(20_000u)
        }
        return done()
    }

    private fun withController(platform: FakePlatform, deepL: DeepLTransport = NoCloud, gemini: GeminiTransport = NoCloud,
        diagnostics: Boolean = false, work: (IosSubtitleOcrController) -> Unit) {
        val controller = IosSubtitleOcrController(platform, diagnostics, deepL, gemini)
        try { work(controller) } finally {
            controller.close()
            NSFileManager.defaultManager.removeItemAtPath(platform.cacheDirectory, null)
        }
    }

    private object NoCloud : DeepLTransport, GeminiTransport {
        override fun request(url: String, apiKey: String, body: String?): String = error("No network in this test")
        override fun request(url: String, apiKey: String, body: String): String = error("No network in this test")
    }

    /** Answers like the service, counting requests per API key. */
    private class FakeCloud(val answer: (apiKey: String) -> String) : DeepLTransport, GeminiTransport {
        private val calls = AtomicInt(0)
        val requests get() = calls.value
        val keys = kotlin.concurrent.AtomicReference<List<String>>(emptyList())
        private fun record(apiKey: String): String {
            calls.incrementAndGet()
            while (true) { val now = keys.value; if (keys.compareAndSet(now, now + apiKey)) break }
            return answer(apiKey)
        }
        override fun request(url: String, apiKey: String, body: String?): String = record(apiKey)
        override fun request(url: String, apiKey: String, body: String): String = record(apiKey)
    }

    private fun deepLAnswer(text: String) = "{\"translations\":[{\"text\":${androidJsonText(text)}}]}"
    private fun geminiAnswer(text: String) = "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":" +
        "[{\"text\":${androidJsonText(androidJsonText(mapOf("translation" to text)))}}]}}]}"

    @Test fun deepLTranslatesALineAndItsJournalAnswersTheNextSession() {
        val line = "Where are you going tonight?"
        val platform = FakePlatform(line)
        val deepL = FakeCloud { deepLAnswer("Bu gece nereye gidiyorsun?") }
        val cloudSettings = settings + mapOf("deepLApiKey" to "private-deepl-key")
        val controller = IosSubtitleOcrController(platform, diagnostics = false, deepL, NoCloud)
        try {
            controller.configure(cloudSettings, "deepl", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "Bu gece nereye gidiyorsun?" in platform.subtitleTexts() }, platform.eventsText())
            assertEquals(listOf("private-deepl-key"), deepL.keys.value.distinct())
        } finally {
            controller.close()
        }
        val journal = NSString.stringWithContentsOfFile(
            "${platform.cacheDirectory}/deepl_translations_v1.jsonl", NSUTF8StringEncoding, null).orEmpty()
        assertTrue(journal.contains("Bu gece nereye gidiyorsun?"), journal)
        assertFalse(journal.contains("private-deepl-key"))
        // A new session: the same line comes from the journal, without a request.
        val again = FakePlatform(line)
        val offline = FakeCloud { error("Must not call DeepL") }
        val reopened = IosSubtitleOcrController(object : IosOcrPlatform by again {
            override fun cloudCacheDirectory() = platform.cacheDirectory
        }, diagnostics = false, offline, NoCloud)
        try {
            reopened.configure(cloudSettings, "deepl", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "Bu gece nereye gidiyorsun?" in again.subtitleTexts() }, again.eventsText())
            assertEquals(0, offline.requests)
        } finally {
            reopened.close()
            NSFileManager.defaultManager.removeItemAtPath(platform.cacheDirectory, null)
        }
    }

    @Test fun aRateLimitedGeminiKeyHandsOverToTheNext() {
        val platform = FakePlatform("Where are you going tonight?")
        val gemini = FakeCloud { key -> if (key == "key-a") throw GeminiClient.errorForStatus(429) else geminiAnswer("Bu gece nereye?") }
        withController(platform, gemini = gemini) { controller ->
            controller.configure(settings + mapOf("geminiApiKeys" to listOf("key-a", "key-b")), "gemini",
                isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "Bu gece nereye?" in platform.subtitleTexts() }, platform.eventsText())
            assertEquals(listOf("key-a", "key-b"), gemini.keys.value.distinct())
            var status: Map<String, Any?>? = null
            controller.geminiRuntimeStatus { status = it }
            assertTrue(waitFor { status != null })
            assertEquals(2, status!!["keyCount"])
        }
    }

    @Test fun whileEveryGeminiKeyWaitsAnInstalledMlKitModelTranslates() {
        val platform = FakePlatform("Where are you going tonight?")
        platform.downloaded.add("tr")
        val gemini = FakeCloud { throw GeminiClient.errorForStatus(429) }
        withController(platform, gemini = gemini) { controller ->
            controller.configure(settings + mapOf("geminiApiKeys" to listOf("key-a")), "gemini",
                isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "TR: Where are you going tonight?" in platform.subtitleTexts() }, platform.eventsText())
            assertTrue("mlkit" in platform.subtitleEngines())
            assertTrue(waitFor { "Gemini bekliyor. Model B ile yerel çeviri kullanılıyor." in platform.statuses() },
                platform.statuses().toString())
            assertEquals(1, gemini.requests) // The cooldown sends no further request.
        }
    }

    @Test fun withoutACloudKeyNothingIsSent() {
        // As on Android: no live translation without a key (starting translation asks for one: prepareTranslationModels).
        val platform = FakePlatform("Where are you going tonight?")
        val deepL = FakeCloud { error("Must not call DeepL") }
        withController(platform, deepL = deepL) { controller ->
            controller.configure(settings, "deepl", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { platform.cropAreas().size >= 5 })
            usleep(300_000u)
            assertEquals(0, deepL.requests)
            assertTrue(platform.subtitleTexts().isEmpty())
        }
    }

    @Test fun aReadDialogueLineIsTranslatedWithMlKitAndSent() {
        val platform = FakePlatform("Where are you going tonight?")
        withController(platform) { controller ->
            controller.configure(settings, "mlkit", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "TR: Where are you going tonight?" in platform.subtitleTexts() }, platform.eventsText())
        }
    }

    @Test fun aPackLineNeedsNoTranslationEngine() {
        val platform = FakePlatform("Where is the money?")
        withController(platform) { controller ->
            controller.setGameTranslationMemory(GameTranslationMemory.parse("test-game", "en", "tr",
                testPack("Where is the money?" to "Para nerede?")))
            controller.configure(settings, "mlkit", isEnabled = true, hasSelectedGame = true)
            assertTrue(waitFor { "Para nerede?" in platform.subtitleTexts() }, platform.eventsText())
            assertEquals(0, platform.translations.value)
        }
    }

    @Test fun nothingIsReadWhileOff() {
        val platform = FakePlatform("Where are you going tonight?")
        withController(platform) { controller ->
            controller.configure(settings, "mlkit", isEnabled = false, hasSelectedGame = false)
            usleep(500_000u)
            assertTrue(platform.subtitleTexts().isEmpty())
            assertTrue(platform.cropAreas().isEmpty())
        }
    }

    @Test fun appleTranslationTranslatesWithInstalledPacks() {
        val platform = FakePlatform("Where are you going tonight?")
        platform.appleLanguages = setOf("en", "tr")
        withController(platform) { controller ->
            controller.configure(settings, "apple", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "APPLE: Where are you going tonight?" in platform.subtitleTexts() }, platform.eventsText())
            assertEquals(setOf("apple"), platform.subtitleEngines().toSet())
            assertEquals(0, platform.translations.value) // ML Kit is not used.
        }
    }

    @Test fun appleTranslationWithoutPacksAsksForThemInSettings() {
        val platform = FakePlatform("Where are you going tonight?")
        platform.appleLanguages = setOf("en", "tr")
        platform.appleInstalled = false
        withController(platform) { controller ->
            controller.configure(settings, "apple", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "Apple Çeviri dil paketleri yüklü değil. Ayarlardan indir." in platform.statuses() },
                platform.statuses().toString())
            usleep(300_000u)
            assertTrue(platform.subtitleTexts().isEmpty())
        }
    }

    @Test fun withoutAppleTranslationTheEngineIsMlKit() {
        // Below iOS 26 Apple Çeviri offers no languages: a saved "apple" translates with ML Kit.
        val platform = FakePlatform("Where are you going tonight?")
        withController(platform) { controller ->
            controller.configure(settings, "apple", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "TR: Where are you going tonight?" in platform.subtitleTexts() }, platform.eventsText())
        }
    }

    @Test fun theAreaTestReadsRawContrastAndThresholdAsOnAndroid() {
        val platform = FakePlatform("Where are you going tonight?")
        withController(platform) { controller ->
            controller.configure(settings, "mlkit", isEnabled = false, hasSelectedGame = false)
            var answer: Pair<String, Map<String, Any?>?>? = null
            controller.captureOnce(0) { text, timings -> answer = text to timings }
            assertTrue(waitFor { answer != null })
            val (text, timings) = answer!!
            val rows = text.split('\n')
            assertEquals(3, rows.size, text)
            assertTrue(rows[0].startsWith("Ham (") && rows[0].endsWith("): Where are you going tonight?"), rows[0])
            assertTrue(rows[1].startsWith("Kontrast ("), rows[1])
            assertTrue(rows[2].startsWith("Adaptif ("), rows[2])
            val variants = timings!!["variants"] as Map<*, *>
            assertEquals(listOf("ham", "kontrast", "adaptif"), variants.keys.toList())
            assertEquals("grayscale_contrast", (variants["kontrast"] as Map<*, *>)["preprocessingModeName"])
            assertEquals(743, timings["cropWidth"])
        }
    }

    @Test fun aReattachedListenerGetsTheShownSubtitleAgain() {
        val platform = FakePlatform("Where are you going tonight?")
        withController(platform) { controller ->
            controller.configure(settings, "mlkit", isEnabled = true, hasSelectedGame = false)
            val line = "TR: Where are you going tonight?"
            assertTrue(waitFor { line in platform.subtitleTexts() }, platform.eventsText())
            usleep(300_000u)
            val before = platform.subtitleTexts().count { it == line }
            controller.resendCurrentCachedSubtitles()
            assertTrue(waitFor { platform.subtitleTexts().count { it == line } > before })
        }
    }

    @Test fun aHungVisionReadRestartsItsTurn() {
        val platform = FakePlatform("Where are you going tonight?")
        val reads = AtomicInt(0)
        platform.read = { _ ->
            if (reads.incrementAndGet() == 1) usleep(12_000_000u) // The first read hangs past the watchdog's 8 s.
            "Where are you going tonight?" to 0.95f
        }
        withController(platform, diagnostics = true) { controller ->
            controller.configure(settings, "mlkit", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor(11_000) { "TR: Where are you going tonight?" in platform.subtitleTexts() }, platform.eventsText())
            assertTrue(platform.logLines().any { it.startsWith("OCR_STUCK turn=ocr1") }, platform.logLines().toString())
        }
    }

    @Test fun eachAreaLogsItsPipelineSpeed() {
        val platform = FakePlatform("Where are you going tonight?")
        withController(platform, diagnostics = true) { controller ->
            controller.configure(settings, "mlkit", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { platform.logLines().any { it.startsWith("PIPELINE_PERF area=1 ") } }, platform.logLines().toString())
            assertTrue(platform.logLines().first { it.startsWith("PIPELINE_PERF") }.contains(" thermal="))
        }
    }

    @Test fun theGtaPhoneAndTheWholeScreenAreReadAfterTheUsersAreas() {
        val phone = GtaPhone.CAPTURE.toList()
        val screen = ScreenText.REGION.toList()
        val platform = FakePlatform("Where are you going tonight?")
        withController(platform) { controller ->
            controller.configure(settings + mapOf("gtaPhone" to true, "screenText" to true), "mlkit",
                isEnabled = true, hasSelectedGame = true, gameId = "gta6-en-tr")
            assertTrue(waitFor { platform.cropAreas().let { phone in it && screen in it } }, "${platform.cropAreas()}")
            // No phone in the pixels: the right-hand part of the phone's area is read (a part of the crop).
            val capture = iosOcrCrop(1280, 720, phone[0], phone[1], phone[2], phone[3], 1f)
            assertTrue(waitFor { platform.imageSizes().any { (w, h) -> w < capture.width && h <= capture.height } },
                "${platform.imageSizes()}")
        }
        // Another game: no phone; the setting off: no screen.
        val other = FakePlatform("Where are you going tonight?")
        withController(other) { controller ->
            controller.configure(settings + mapOf("gtaPhone" to true, "screenText" to false), "mlkit",
                isEnabled = true, hasSelectedGame = true, gameId = "rdr2")
            assertTrue(waitFor { other.cropAreas().size >= 3 })
            usleep(600_000u)
            assertEquals(setOf(listOf(0.21f, 0.78f, 0.58f, 0.22f)), other.cropAreas().toSet())
        }
    }

    @Test fun anAreasEnhancementModeIsWhatVisionReads() {
        // Mode 1 (grayscale contrast) turns the dark gray crop black; only that is read.
        val platform = FakePlatform("Where are you going tonight?")
        platform.read = { pixels -> if (pixels.getPixel(0, 0) == BLACK) "Where are you going tonight?" to 0.95f else null }
        withController(platform) { controller ->
            controller.configure(settings + mapOf("ocrPreprocessingModes" to listOf(1)), "mlkit",
                isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "TR: Where are you going tonight?" in platform.subtitleTexts() }, platform.eventsText())
        }
    }

    @Test fun aDoubtfulReadIsRecoveredWithAnotherEnhancementMode() {
        val platform = FakePlatform("")
        platform.read = { pixels ->
            if (pixels.getPixel(0, 0) == BLACK) "Where are you going tonight?" to 0.95f
            else "Wnere are yov goinq tonight?" to 0.5f
        }
        withController(platform) { controller ->
            controller.configure(settings, "mlkit", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "TR: Where are you going tonight?" in platform.subtitleTexts() }, platform.eventsText())
        }
    }

    @Test fun theBundledCorrectionTableRepairsAMiss() {
        val platform = FakePlatform("You need to getout of here now.")
        platform.corrections = readTestResource("ocr/ocr_corrections.v1.json")
        withController(platform) { controller ->
            controller.configure(settings, "mlkit", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "TR: You need to get out of here now." in platform.subtitleTexts() }, platform.eventsText())
        }
        // Without the table the read stays as Vision gave it (a word the line rules do not repair).
        val bare = FakePlatform("You need to getout of here now.")
        withController(bare) { controller ->
            controller.configure(settings, "mlkit", isEnabled = true, hasSelectedGame = false)
            assertTrue(waitFor { "TR: You need to getout of here now." in bare.subtitleTexts() }, bare.eventsText())
        }
    }

    @Test fun theSpeakerColourSettingReachesTheSharedCode() {
        val platform = FakePlatform("Where are you going tonight?")
        withController(platform) { controller ->
            controller.configure(settings + mapOf("speakerColors" to true, "speakerFixedColor" to 0xFF33CC99L), "mlkit",
                isEnabled = false, hasSelectedGame = false)
            assertTrue(waitFor { controller.speakerColours.speakerColorsEnabled })
            controller.configure(settings + mapOf("speakerColors" to false, "speakerFixedColor" to 0L), "mlkit",
                isEnabled = false, hasSelectedGame = false)
            assertTrue(waitFor { !controller.speakerColours.speakerColorsEnabled })
        }
    }

    private companion object {
        const val GRAY = 0xFF202020.toInt()
        const val BLACK = 0xFF000000.toInt()
    }
}
