package com.abrebostudio.consolegametranslator

import android.content.Context
import com.abrebostudio.consolegametranslator.lgtv.JschShell
import com.abrebostudio.consolegametranslator.lgtv.LgHdPackage
import com.abrebostudio.consolegametranslator.lgtv.LgInstallError
import com.abrebostudio.consolegametranslator.lgtv.LgInstallException
import com.abrebostudio.consolegametranslator.lgtv.LgInstaller
import com.abrebostudio.consolegametranslator.lgtv.LgKeys
import com.abrebostudio.consolegametranslator.lgtv.LgShell
import com.abrebostudio.consolegametranslator.lgtv.LgUnreachableReason
import com.abrebostudio.consolegametranslator.samsungtv.InstallLog
import io.flutter.FlutterInjector
import java.io.File
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * "LG TV uygulaması (Beta)": puts our TV app on an LG TV in developer mode, without a computer, and opens it with this
 * phone's address and pairing code (lgtv/, from CouchSubs). The TV's own key is fetched once with the passphrase shown
 * on the TV and stays in the app's no-backup folder. Runs on its own thread; Dart polls [status].
 */
internal class LgTvAppInstaller(
    private val folder: File,
    private val packageBytes: () -> ByteArray,
    private val log: InstallLog = InstallLog { SessionLog.add("lg-app", it) },
    private val shell: (host: String, key: ByteArray) -> LgShell = { host, key -> JschShell(host, key) },
    private val downloadKey: (host: String) -> ByteArray = { LgInstaller.downloadKey(it) },
    private val whyUnreachable: (host: String) -> LgUnreachableReason = { LgUnreachableReason.probe(it) },
    private val executor: Executor = Executors.newSingleThreadExecutor(),
    private val now: () -> Long = System::currentTimeMillis,
    private val pollIntervalMs: Long = 2_000,
) {
    constructor(context: Context) : this(
        File(context.noBackupFilesDir, "lg-tv"),
        {
            context.assets.open(FlutterInjector.instance().flutterLoader().getLookupKeyForAsset("assets/tv/lg-receiver.ipk"))
                .use { it.readBytes() }
        },
    )

    private val keys = LgKeys(File(folder, "keys"))
    private val hostFile = File(folder, "host")
    private val renewedFile = File(folder, "renewed")
    @Volatile private var state: Map<String, Any?> = mapOf("step" to "idle", "running" to false)

    init {
        LgHdPackage.storeFile = File(folder, "screens")
    }

    fun status(): Map<String, Any?> = state

    /** The TV our app was last installed on or opened on, if its key is still here. */
    fun savedHost(): String? =
        runCatching { hostFile.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() && keys.load(it) != null }

    fun hasKey(host: String): Boolean = keys.load(host) != null

    /** The TV app's own line about its screen; an old Full HD TV whose system does not say gets the 720p package by it. */
    fun rememberScreen(host: String, line: String) = LgHdPackage.remember(host, line)

    /**
     * Installs or updates our app if needed and opens it. [passphrase]: from the TV's Developer Mode app, needed once per
     * TV. [address] and [code]: where the opened app connects. False when an install is already running.
     */
    @Synchronized
    fun start(host: String, passphrase: String, replace: Boolean, address: String?, code: String?): Boolean {
        if (state["running"] == true) return false
        val pairing = if (address != null && code != null) LgInstaller.Pairing(address, code) else null
        update("connecting")
        executor.execute {
            state = try {
                val key = key(host, passphrase)
                val connection = shell(host, key)
                val ipk = packageBytes()
                val version = LgHdPackage.version(ipk) ?: throw LgInstallException(LgInstallError.PACKAGE_MISSING)
                val installer = LgInstaller(connection, { step -> update(step.name.lowercase(Locale.ROOT)) }, log,
                    pollIntervalMs = pollIntervalMs, host = host, pairing = pairing)
                val result = installer.ensureInstalled(ipk, "${LgInstaller.APP_ID}_${version}_all.ipk", version, replace)
                folder.mkdirs()
                if (keys.load(host) == null) keys.save(host, key)
                hostFile.writeText(host)
                renew(installer, host)
                mapOf("step" to "done", "running" to false, "version" to result.version, "installed" to result.installed)
            } catch (error: LgInstallException) {
                // The TV makes a new key when developer mode is switched on again: the old one never works again.
                if (error.error == LgInstallError.KEY_REFUSED) keys.remove(host)
                val reason = if (error.error == LgInstallError.UNREACHABLE) whyUnreachable(host).name else error.error.name
                log.write("LG: $reason ${error.detail.orEmpty()}")
                failed(reason, error.detail)
            } catch (error: Exception) {
                log.write("LG: ${error.javaClass.simpleName} ${error.message.orEmpty()}")
                failed(LgInstallError.INSTALL_FAILED.name, error.message ?: error.javaClass.simpleName)
            }
        }
        return true
    }

    private fun key(host: String, passphrase: String): ByteArray {
        // The same TV at a new address still takes the key saved under the old one; another TV refuses it.
        if (passphrase.isBlank()) return keys.load(host) ?: savedHost()?.let(keys::load) ?: throw LgInstallException(LgInstallError.PASSPHRASE_NEEDED)
        return LgInstaller.decodeKey(downloadKey(host), passphrase) { key, text -> JschShell.decryptOtherFormat(key, text) }
            .also { keys.save(host, it) }
    }

    /**
     * Developer mode ends after 1000 hours and takes our app with it; like the TV's own "Extend" button this starts the
     * time over, at most every 20 hours. Without it the app only stays as long as LG gives it.
     */
    private fun renew(installer: LgInstaller, host: String) {
        val last = runCatching { renewedFile.readText().split(' ') }.getOrNull()
        if (last?.size == 2 && last[0] == host && now() - (last[1].toLongOrNull() ?: 0L) < RENEW_INTERVAL_MS) return
        try {
            val hours = installer.renewSession()
            log.write("LG geliştirici modu süresi: ${hours?.let { "$it saat" } ?: "uzatılamadı"}")
            if (hours != null) renewedFile.writeText("$host ${now()}")
        } catch (error: Exception) {
            log.write("LG geliştirici modu süresi uzatılamadı: ${error.javaClass.simpleName}")
        }
    }

    private fun failed(error: String, detail: String?) = mapOf(
        "step" to "failed", "running" to false, "error" to error.lowercase(Locale.ROOT), "detail" to detail.orEmpty(),
    )

    private fun update(step: String) {
        state = mapOf("step" to step, "running" to true)
    }

    private companion object {
        const val RENEW_INTERVAL_MS = 20 * 3600 * 1000L
    }
}
