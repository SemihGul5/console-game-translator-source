package com.abrebostudio.consolegametranslator

import org.json.JSONObject
import java.io.File
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL

// Android's side of the cloud clients and the translation cache journal (3e-4): the HTTP sending and file I/O
// stay here unchanged; requests, answers, errors and the journal's logic are in the shared module
// (DeepLClient, GeminiClient, DeepLTranslationCache). The factories keep the old constructors' signatures.

internal fun DeepLClient(
    apiKey: String,
    openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) = DeepLClient(apiKey, HttpDeepLTransport(openConnection))

internal fun GeminiClient(
    apiKey: String,
    openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) = GeminiClient(apiKey, HttpGeminiTransport(openConnection))

internal fun DeepLTranslationCache(
    file: File,
    maxEntries: Int = 50_000,
    maxBytes: Long = 32L * 1024 * 1024,
    clock: () -> Long = System::currentTimeMillis,
    maxAgeMs: Long = 90L * 24 * 60 * 60 * 1000,
) = DeepLTranslationCache(FileTranslationJournal(file), maxEntries, maxBytes, clock, maxAgeMs)

/** The row as org.json builds it (cache merges size rows with it). */
internal fun DeepLTranslationCache.Entry.json() = JSONObject().put("v", 1).put("source", source).put("target", target)
    .put("key", key).put("translation", translated).put("at", at)

/** DeepLClient's request, as it was sent before the move. */
internal class HttpDeepLTransport(private val openConnection: (URL) -> HttpURLConnection) : DeepLTransport {
    override fun request(url: String, apiKey: String, body: String?): String {
        val connection = openConnection(URL(url))
        try {
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = DeepLClient.CONNECT_TIMEOUT_MS
            connection.readTimeout = DeepLClient.READ_TIMEOUT_MS
            connection.setRequestProperty("Authorization", "DeepL-Auth-Key $apiKey")
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.doOutput = true
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw DeepLClient.errorForStatus(status)
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (error: DeepLException) {
            throw error
        } catch (_: Exception) {
            // Never expose response bodies, keys, request URLs or upstream exceptions.
            throw DeepLClient.networkError()
        } finally {
            connection.disconnect()
        }
    }
}

/** GeminiClient's request, as it was sent before the move. */
internal class HttpGeminiTransport(private val openConnection: (URL) -> HttpURLConnection) : GeminiTransport {
    override fun request(url: String, apiKey: String, body: String): String {
        var connection: HttpURLConnection? = null
        try {
            connection = openConnection(URL(url))
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = GeminiClient.CONNECT_TIMEOUT_MS
            connection.readTimeout = GeminiClient.READ_TIMEOUT_MS
            connection.setRequestProperty("x-goog-api-key", apiKey)
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            connection.doOutput = true
            val bytes = body.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            if (status !in 200..299) {
                // Parse only retry metadata. Never forward upstream messages (which can contain secrets).
                val error = runCatching { connection.errorStream?.bufferedReader()?.use { readAtMost(it, GeminiClient.MAX_ERROR_CHARS) } }.getOrNull()
                throw GeminiClient.errorForStatus(status, error, connection.getHeaderField("Retry-After"))
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val result = readAtMost(reader, GeminiClient.MAX_RESPONSE_CHARS + 1)
                if (result.length > GeminiClient.MAX_RESPONSE_CHARS) throw GeminiClient.responseError()
                result
            }
        } catch (error: GeminiException) { throw error }
        catch (_: Exception) { throw GeminiClient.networkError() }
        finally { connection?.disconnect() }
    }

    private fun readAtMost(reader: Reader, limit: Int): String {
        val result = StringBuilder()
        val buffer = CharArray(4096)
        while (result.length < limit) {
            val count = reader.read(buffer, 0, minOf(buffer.size, limit - result.length))
            if (count < 0) break
            result.append(buffer, 0, count)
        }
        return result.toString()
    }
}

/** DeepLTranslationCache's file operations, as they were before the move. */
internal class FileTranslationJournal(private val file: File) : TranslationJournalFiles {
    private val backup get() = File(file.parentFile, "${file.name}.bak")
    private val temporary get() = File(file.parentFile, "${file.name}.tmp")

    override fun restoreBackupIfMissing() {
        val backup = backup
        if (!file.exists() && backup.exists()) backup.renameTo(file)
    }

    override fun exists() = file.exists()
    override fun length() = file.length()
    override fun forEachLine(read: (String) -> Unit) = file.useLines(Charsets.UTF_8) { lines -> lines.forEach(read) }
    override fun makeDirectories() { file.parentFile?.mkdirs() }
    override fun append(text: String) = file.appendText(text, Charsets.UTF_8)

    override fun writeTemporary(rows: List<String>) =
        temporary.bufferedWriter(Charsets.UTF_8).use { writer -> rows.forEach { writer.write(it) } }

    override fun commitTemporary() {
        val temporary = temporary
        val backup = backup
        if (backup.exists() && !backup.delete()) throw java.io.IOException("Cache backup could not be removed")
        if (file.exists() && !file.renameTo(backup)) throw java.io.IOException("Cache could not be staged")
        if (!temporary.renameTo(file)) {
            backup.renameTo(file)
            throw java.io.IOException("Cache could not be replaced")
        }
        backup.delete()
    }
}
