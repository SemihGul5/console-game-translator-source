package com.abrebostudio.consolegametranslator

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.abrebostudio.consolegametranslator.samsungtv.InstallLog
import com.abrebostudio.consolegametranslator.samsungtv.SamsungAccount
import com.abrebostudio.consolegametranslator.samsungtv.SamsungCertificates
import com.abrebostudio.consolegametranslator.samsungtv.SamsungInstallError
import com.abrebostudio.consolegametranslator.samsungtv.SamsungInstallException
import com.abrebostudio.consolegametranslator.samsungtv.SamsungInstaller
import com.abrebostudio.consolegametranslator.samsungtv.SamsungLogin
import com.abrebostudio.consolegametranslator.samsungtv.SamsungReceiverPackage
import com.abrebostudio.consolegametranslator.samsungtv.SdbKey
import io.flutter.FlutterInjector
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * "Samsung TV'ye telefondan kur (Beta)": installs our Samsung TV app on a TV with developer mode on, without a computer
 * (samsungtv/, from CouchSubs). The signing key and certificates stay in the app's no-backup folder; the Samsung
 * session is only used to ask Samsung for the certificate and is not kept. Runs on its own thread; Dart polls [status].
 */
internal class SamsungTvAppInstaller(private val context: Context, private val activity: () -> Activity?) {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var installer: SamsungInstaller? = null
    @Volatile private var listener: SamsungLogin.Listener? = null
    @Volatile private var dialog: SamsungSignInDialog? = null
    @Volatile private var state: Map<String, Any?> = mapOf("step" to "idle", "running" to false)

    fun status(): Map<String, Any?> = state

    /** False when an install is already running. [replace]: the user agreed to remove the old copy from the TV. */
    @Synchronized
    fun start(host: String, replace: Boolean): Boolean {
        if (state["running"] == true) return false
        update("connecting")
        val folder = File(context.noBackupFilesDir, "samsung-tv")
        val log = InstallLog { SessionLog.add("samsung-tv", it) }
        val install = SamsungInstaller(
            host = host,
            profilesDirectory = File(folder, "profiles"),
            sdbKey = { SdbKey.loadOrCreate(File(folder, "sdbkey")) },
            certificates = SamsungCertificates(log = log::write),
            signIn = ::signIn,
            progress = { step -> update(step.name.lowercase(Locale.ROOT)) },
            log = log,
        )
        installer = install
        executor.execute {
            state = try {
                val receiver = SamsungReceiverPackage.from(receiverArchive())
                val result = install.ensureInstalled({ receiver.wgt }, receiver.version, replace)
                mapOf("step" to "done", "running" to false, "version" to result.version, "installed" to result.installed)
            } catch (error: SamsungInstallException) {
                failed(error.error, error.detail)
            } catch (error: Exception) {
                failed(SamsungInstallError.INSTALL_FAILED, error.message ?: error.javaClass.simpleName)
            } finally {
                installer = null
            }
        }
        return true
    }

    fun cancel() {
        installer?.cancel()
        listener?.close()
    }

    /** The screen went away: the sign-in page cannot stay without its activity. */
    fun closeSignIn() {
        if (dialog != null) cancel()
    }

    private fun failed(error: SamsungInstallError, detail: String?) = mapOf(
        "step" to "failed", "running" to false, "error" to error.name.lowercase(Locale.ROOT), "detail" to detail.orEmpty(),
    )

    private fun update(step: String) {
        state = mapOf("step" to step, "running" to true)
    }

    private fun receiverArchive(): ByteArray =
        context.assets.open(FlutterInjector.instance().flutterLoader().getLookupKeyForAsset("assets/tv/samsung-receiver.zip"))
            .use { it.readBytes() }

    /** Shows Samsung's own sign-in page and waits for its answer; the password never reaches our code. */
    private fun signIn(): SamsungAccount {
        val waiting = SamsungLogin.Listener()
        listener = waiting
        main.post {
            val host = activity()
            if (host == null || host.isFinishing || host.isDestroyed) waiting.close()
            else dialog = SamsungSignInDialog(host, onClosed = { waiting.close() }).also { it.show() }
        }
        try {
            return waiting.await(SIGN_IN_TIMEOUT_MS)
        } finally {
            listener = null
            main.post {
                dialog?.dismiss()
                dialog = null
            }
        }
    }

    private companion object {
        const val SIGN_IN_TIMEOUT_MS = 10 * 60 * 1000L
    }
}
