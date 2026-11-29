package com.abrebostudio.consolegametranslator

import android.content.Context
import android.os.Build
import android.util.Base64
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Updates the Android TV app from the phone ("TV uygulamasını güncelle"): the
 * TV has developer options and network (USB) debugging on, the phone connects
 * to its ADB port, downloads the website's TV APK (signed with the same Play
 * key as the installed app), checks its SHA-256, pushes it and installs it
 * over the old one (`pm install -r`, settings and pairing are kept), then
 * opens the app again.
 *
 * Runs on its own thread; Dart polls [status].
 */
internal class TvAppInstaller(private val context: Context) {
    /** One downloadable build: [abi] is "universal" or an Android ABI. */
    data class Apk(val abi: String, val url: String, val sha256: String, val bytes: Long)

    private val executor = Executors.newSingleThreadExecutor()
    private val cancelled = AtomicBoolean(false)
    @Volatile private var client: AdbClient? = null
    @Volatile private var state: Map<String, Any?> = mapOf("step" to "idle", "running" to false)

    fun status(): Map<String, Any?> = state

    /** False when an update is already running. */
    @Synchronized
    fun start(host: String, port: Int, apks: List<Apk>): Boolean {
        if (state["running"] == true) return false
        cancelled.set(false)
        update("connecting")
        executor.execute { run(host.trim(), port, apks) }
        return true
    }

    fun cancel() {
        cancelled.set(true)
        client?.close()
    }

    private fun run(host: String, port: Int, apks: List<Apk>) {
        try {
            val key = AdbKey.loadOrCreate(context.filesDir) { Base64.encodeToString(it, Base64.NO_WRAP) }
            val adb = AdbClient.connect(host, port, key, keyName()) { update("approval") }
            client = adb
            adb.use {
                checkCancelled()
                val apk = chooseApk(apks, adb.shell("getprop ro.product.cpu.abilist").trim())
                    ?: throw InstallFailure("abi_unsupported", adb.shell("getprop ro.product.cpu.abi").trim())
                val file = download(apk)
                checkCancelled()
                update("uploading", 0.0)
                adb.push(file, REMOTE_APK) { sent ->
                    checkCancelled()
                    update("uploading", (sent.toDouble() / file.length().coerceAtLeast(1)).coerceIn(0.0, 1.0))
                }
                update("installing")
                val result = adb.shell("pm install -r \"$REMOTE_APK\"").trim()
                adb.shell("rm -f \"$REMOTE_APK\"")
                if (!result.contains("Success")) {
                    val code = Regex("""INSTALL_[A-Z_]+""").find(result)?.value
                    throw InstallFailure("install_failed", code ?: result.take(200))
                }
                update("starting")
                // The update stops the TV app; open it again so the phone can reconnect.
                adb.shell("monkey -p $TV_PACKAGE -c android.intent.category.LEANBACK_LAUNCHER 1")
            }
            update("done", running = false)
        } catch (failure: InstallFailure) {
            fail(failure.code, failure.detail)
        } catch (error: AdbException) {
            if (cancelled.get()) fail("cancelled", "") else fail(
                when (error.error) {
                    AdbError.UNREACHABLE -> "unreachable"
                    AdbError.REJECTED -> "rejected"
                    AdbError.APPROVAL_TIMEOUT -> "approval_timeout"
                    AdbError.TLS_REQUIRED -> "tls_required"
                    AdbError.PUSH_FAILED -> "upload_failed"
                    AdbError.CLOSED, AdbError.PROTOCOL -> "connection_lost"
                },
                error.detail,
            )
        } catch (error: Exception) {
            fail(if (cancelled.get()) "cancelled" else "connection_lost", error.message.orEmpty())
        } finally {
            client = null
        }
    }

    /** The build for the TV's ABIs ([abiList] is ro.product.cpu.abilist); a universal one fits all. */
    private fun chooseApk(apks: List<Apk>, abiList: String): Apk? {
        apks.firstOrNull { it.abi == "universal" }?.let { return it }
        val abis = abiList.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        for (abi in abis) apks.firstOrNull { it.abi == abi }?.let { return it }
        return if (apks.size == 1 && abis.isEmpty()) apks.single() else null
    }

    /** Downloads [apk] into the cache (once per checksum) and checks its size and SHA-256. */
    private fun download(apk: Apk): File {
        val directory = File(context.cacheDir, "tv-app").apply { mkdirs() }
        val target = File(directory, "${apk.sha256.lowercase(Locale.ROOT)}.apk")
        if (target.isFile && target.length() == apk.bytes && sha256(target) == apk.sha256.lowercase(Locale.ROOT)) {
            return target
        }
        directory.listFiles()?.forEach { it.delete() }
        update("downloading", 0.0)
        val partial = File(directory, "download.part")
        try {
            val connection = openFollowingRedirects(URL(apk.url))
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            connection.inputStream.use { source ->
                partial.outputStream().use { sink ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled()
                        val count = source.read(buffer)
                        if (count < 0) break
                        sink.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        received += count
                        if (received > apk.bytes + 1024) throw InstallFailure("checksum", "too large")
                        update("downloading", (received.toDouble() / apk.bytes.coerceAtLeast(1)).coerceIn(0.0, 1.0))
                    }
                }
            }
            connection.disconnect()
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (received != apk.bytes || hash != apk.sha256.lowercase(Locale.ROOT)) {
                throw InstallFailure("checksum", "$received bytes, $hash")
            }
            if (!partial.renameTo(target)) throw InstallFailure("download_failed", "cache")
            return target
        } catch (failure: InstallFailure) {
            partial.delete()
            throw failure
        } catch (error: IOException) {
            partial.delete()
            if (cancelled.get()) throw InstallFailure("cancelled", "")
            throw InstallFailure("download_failed", error.message.orEmpty())
        }
    }

    /** GitHub release links redirect to their storage host; only https is followed. */
    private fun openFollowingRedirects(start: URL): HttpURLConnection {
        var url = start
        repeat(MAX_REDIRECTS + 1) {
            if (url.protocol != "https") throw InstallFailure("download_failed", "https only")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                url = URL(url, location ?: throw InstallFailure("download_failed", "HTTP $code"))
                return@repeat
            }
            if (code != 200) {
                connection.disconnect()
                throw InstallFailure("download_failed", "HTTP $code")
            }
            return connection
        }
        throw InstallFailure("download_failed", "too many redirects")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { source ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun checkCancelled() {
        if (cancelled.get()) throw InstallFailure("cancelled", "")
    }

    private fun keyName() = "OyunCevirmeni@" + (Build.MODEL ?: "phone").replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun update(step: String, progress: Double? = null, running: Boolean = true) {
        state = mapOf("step" to step, "progress" to progress, "running" to running)
    }

    private fun fail(code: String, detail: String) {
        if (BuildConfig.DEBUG) Log.w(TAG, "TV app update failed: $code $detail")
        state = mapOf("step" to "failed", "error" to code, "detail" to detail.take(300), "running" to false)
    }

    private class InstallFailure(val code: String, val detail: String) : Exception("$code: $detail")

    companion object {
        const val TV_PACKAGE = "com.abrebostudio.consolegametranslator_tv"
        private const val REMOTE_APK = "/data/local/tmp/oyuncevirmeni-tv.apk"
        private const val TAG = "TvAppInstaller"
        private const val MAX_REDIRECTS = 5
    }
}
