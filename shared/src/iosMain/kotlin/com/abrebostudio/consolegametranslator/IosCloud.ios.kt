package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSLock
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.NSError
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.NSObject
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.posix.memcpy

/**
 * iOS's side of the shared cloud clients (3e-4): the HTTP sending, as Android's HttpURLConnection code sends it
 * (CloudTransports.kt in the app): same headers, no redirects (a 3xx answer is an error status), no caches, the
 * same connect/read limits, the same body limits and error mapping. Synchronous: call it off the main thread.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal object IosHttp {
    class Response(val status: Int, private val data: NSData?, val retryAfter: String?) {
        /** The body as UTF-8 text (malformed bytes become U+FFFD, as Java's reader makes them), at most [limit] chars. */
        fun text(limit: Int = Int.MAX_VALUE): String {
            val bytes = data?.let { data ->
                ByteArray(data.length.toInt()).also { out ->
                    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
                }
            } ?: ByteArray(0)
            val text = bytes.decodeToString()
            return if (text.length > limit) text.substring(0, limit) else text
        }
    }

    /** Refuses every redirect: the task ends with the 3xx answer itself (HttpURLConnection.instanceFollowRedirects = false). */
    private class NoRedirects : NSObject(), NSURLSessionTaskDelegateProtocol {
        override fun URLSession(session: NSURLSession, task: NSURLSessionTask,
            willPerformHTTPRedirection: NSHTTPURLResponse, newRequest: NSURLRequest,
            completionHandler: (NSURLRequest?) -> Unit) = completionHandler(null)
    }

    private val lock = NSLock()
    private val sessions = HashMap<Int, NSURLSession>()

    /** One session per total time limit (URLSession sets the whole request's limit per session). */
    private fun session(totalMs: Int): NSURLSession {
        lock.lock()
        try {
            return sessions.getOrPut(totalMs) {
                val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration
                configuration.requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
                configuration.URLCache = null
                configuration.timeoutIntervalForResource = totalMs / 1000.0
                NSURLSession.sessionWithConfiguration(configuration, NoRedirects(), null)
            }
        } finally {
            lock.unlock()
        }
    }

    /**
     * [connectMs] + [readMs]: URLSession has no separate connect timeout. The request may stay idle for [readMs]
     * (the read timeout) and takes at most both together.
     */
    fun send(url: String, method: String, headers: Map<String, String>, body: String?, connectMs: Int, readMs: Int): Response {
        val address = NSURL.URLWithString(url) ?: throw IllegalArgumentException("Bad URL")
        val request = NSMutableURLRequest(uRL = address)
        request.setHTTPMethod(method)
        request.setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
        request.setTimeoutInterval(readMs / 1000.0)
        headers.forEach { (name, value) -> request.setValue(value, forHTTPHeaderField = name) }
        if (body != null) {
            val bytes = body.encodeToByteArray()
            request.setHTTPBody(bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.convert()) })
        }
        val done = dispatch_semaphore_create(0)
        var data: NSData? = null
        var response: NSURLResponse? = null
        var failure: NSError? = null
        val task = session(connectMs + readMs).dataTaskWithRequest(request) { answer, head, error ->
            data = answer
            response = head
            failure = error
            dispatch_semaphore_signal(done)
        }
        task.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        // The detail stays inside: the transports turn every failure into the clients' own network error.
        failure?.let { throw IllegalStateException("Network failure: ${it.domain} ${it.code} ${it.localizedDescription}") }
        val http = response as? NSHTTPURLResponse ?: throw IllegalStateException("No HTTP response")
        return Response(http.statusCode.toInt(), data, http.valueForHTTPHeaderField("Retry-After"))
    }
}

/** DeepLClient's sending on iOS (Android: HttpDeepLTransport). */
class IosDeepLTransport : DeepLTransport {
    override fun request(url: String, apiKey: String, body: String?): String = try {
        val headers = linkedMapOf("Authorization" to "DeepL-Auth-Key $apiKey", "Accept" to "application/json")
        if (body != null) headers["Content-Type"] = "application/json; charset=utf-8"
        val response = IosHttp.send(url, if (body == null) "GET" else "POST", headers, body,
            DeepLClient.CONNECT_TIMEOUT_MS, DeepLClient.READ_TIMEOUT_MS)
        if (response.status !in 200..299) throw DeepLClient.errorForStatus(response.status)
        response.text()
    } catch (error: DeepLException) {
        throw error
    } catch (_: Exception) {
        // Never expose response bodies, keys, request URLs or upstream exceptions.
        throw DeepLClient.networkError()
    }
}

/** GeminiClient's sending on iOS (Android: HttpGeminiTransport). */
class IosGeminiTransport : GeminiTransport {
    override fun request(url: String, apiKey: String, body: String): String = try {
        val headers = linkedMapOf("x-goog-api-key" to apiKey, "Content-Type" to "application/json; charset=utf-8",
            "Accept" to "application/json")
        val response = IosHttp.send(url, "POST", headers, body, GeminiClient.CONNECT_TIMEOUT_MS, GeminiClient.READ_TIMEOUT_MS)
        if (response.status !in 200..299) {
            // Parse only retry metadata. Never forward upstream messages (which can contain secrets).
            throw GeminiClient.errorForStatus(response.status, response.text(GeminiClient.MAX_ERROR_CHARS), response.retryAfter)
        }
        val result = response.text(GeminiClient.MAX_RESPONSE_CHARS + 1)
        if (result.length > GeminiClient.MAX_RESPONSE_CHARS) throw GeminiClient.responseError()
        result
    } catch (error: GeminiException) { throw error }
    catch (_: Exception) { throw GeminiClient.networkError() }
}

/**
 * DeepLTranslationCache's journal file on iOS (Android: FileTranslationJournal): the same `.bak`/`.tmp` siblings
 * and steps, with NSFileManager. Lines split as Java's BufferedReader splits them (\n, \r\n or \r).
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosTranslationJournal(private val path: String) : TranslationJournalFiles {
    private val files get() = NSFileManager.defaultManager
    private val backup = "$path.bak"
    private val temporary = "$path.tmp"

    override fun restoreBackupIfMissing() {
        if (!exists() && files.fileExistsAtPath(backup)) files.moveItemAtPath(backup, toPath = path, error = null)
    }

    override fun exists() = files.fileExistsAtPath(path)

    override fun length(): Long =
        (files.attributesOfItemAtPath(path, null)?.get(NSFileSize) as? Number)?.toLong() ?: 0L

    override fun forEachLine(read: (String) -> Unit) {
        val data = NSData.create(contentsOfFile = path) ?: throw IllegalStateException("Journal unreadable")
        val bytes = ByteArray(data.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        val text = bytes.decodeToString()
        val lines = text.lineSequence().toList()
        (if (text.isEmpty() || text.endsWith('\n') || text.endsWith('\r')) lines.dropLast(1) else lines).forEach(read)
    }

    override fun makeDirectories() {
        files.createDirectoryAtPath(path.substringBeforeLast('/'), withIntermediateDirectories = true, attributes = null, error = null)
    }

    /** Appends (creating the file), as Java's `File.appendText` does. */
    override fun append(text: String) {
        val bytes = text.encodeToByteArray()
        val file = fopen(path, "ab") ?: throw IllegalStateException("Journal not writable")
        try {
            val written = if (bytes.isEmpty()) 0uL else bytes.usePinned { fwrite(it.addressOf(0), 1u, bytes.size.convert(), file) }
            if (written != bytes.size.toULong()) throw IllegalStateException("Journal not written")
        } finally {
            if (fclose(file) != 0) throw IllegalStateException("Journal not closed")
        }
    }

    override fun writeTemporary(rows: List<String>) {
        if (!files.createFileAtPath(temporary, contents = dataOf(rows.joinToString("")), attributes = null))
            throw IllegalStateException("Cache could not be written")
    }

    override fun commitTemporary() {
        if (files.fileExistsAtPath(backup) && !files.removeItemAtPath(backup, null)) throw IllegalStateException("Cache backup could not be removed")
        if (exists() && !files.moveItemAtPath(path, toPath = backup, error = null)) throw IllegalStateException("Cache could not be staged")
        if (!files.moveItemAtPath(temporary, toPath = path, error = null)) {
            files.moveItemAtPath(backup, toPath = path, error = null)
            throw IllegalStateException("Cache could not be replaced")
        }
        files.removeItemAtPath(backup, null)
    }

    private fun dataOf(text: String): NSData {
        val bytes = text.encodeToByteArray()
        return if (bytes.isEmpty()) NSData() else bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.convert()) }
    }
}

/** A DeepL/Gemini channel method's answer for Swift: [value], or [code] and [message] (a FlutterError). */
class IosCloudAnswer(val value: Any?, val code: String?, val message: String?)

/**
 * The DeepL/Gemini channel methods' work for Swift (RemotePlayController.kt withDeepLResult/withGeminiResult and
 * the methods using them): a client error keeps its code and message, anything else is the general failure. Kotlin
 * exceptions never reach Swift. Blocking (network): call off the main thread. Keys are stored by Swift (Keychain).
 */
object IosCloudCalls {
    private fun deepL(work: () -> Any?): IosCloudAnswer = try {
        IosCloudAnswer(work(), null, null)
    } catch (error: DeepLException) {
        IosCloudAnswer(null, error.code, error.message)
    } catch (_: Exception) {
        IosCloudAnswer(null, "DEEPL_FAILED", "DeepL işlemi tamamlanamadı. Tekrar dene.")
    }

    private fun gemini(work: () -> Any?): IosCloudAnswer = try {
        IosCloudAnswer(work(), null, null)
    } catch (error: GeminiException) {
        IosCloudAnswer(null, error.code, error.message)
    } catch (_: Exception) {
        IosCloudAnswer(null, "GEMINI_FAILED", "Gemini işlemi tamamlanamadı. Tekrar dene.")
    }

    private fun deepLClient(key: String) = DeepLClient(key, IosDeepLTransport())

    /** `saveDeepLApiKey`: the checked key to store. */
    fun saveDeepLKey(value: String) = deepL {
        val key = DeepLClient.validateKey(value)
        deepLClient(key).checkConnection()
        key
    }
    fun testDeepL(key: String) = deepL { deepLClient(key).checkConnection(); true }
    fun deepLUsage(key: String) = deepL { deepLClient(key).usage() }
    fun deepLLanguages(key: String) = deepL {
        val client = deepLClient(key)
        mapOf("source" to client.languages(true), "target" to client.languages(false))
    }
    /** `prepareTranslationModels` with DeepL: only the stored key's form (no request). */
    fun checkDeepLKey(key: String) = deepL { DeepLClient.validateKey(key); true }

    /** `saveGeminiApiKey`: duplicates and a full list fail before the test request; the new list to store. */
    fun addGeminiKey(saved: List<String>, value: String) = gemini {
        val key = GeminiClient.validateKey(value)
        val keys = GeminiKeyList.adding(saved, key)
        GeminiClient(key, IosGeminiTransport()).checkConnection()
        keys
    }
    fun testGemini(key: String) = gemini { GeminiClient(key, IosGeminiTransport()).checkConnection(); true }
    /** `prepareTranslationModels` with Gemini: validated locally; starting translation spends no request. */
    fun checkGeminiKey(key: String) = gemini { GeminiClient.validateKey(key); true }
}
