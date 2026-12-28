// SPDX-License-Identifier: AGPL-3.0-only
// WebView settings and page handling from CouchSubs (PsnLoginScreen.kt, PsnWebLogin and LoginClient).
package com.abrebostudio.consolegametranslator

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** How Sony's sign-in page was left. [Redirect] holds the one-time code: never log it. */
internal sealed interface PsnSignInEnd {
    class Redirect(val url: String) : PsnSignInEnd
    data object Cancelled : PsnSignInEnd
    data object Browser : PsnSignInEnd
    data object Google : PsnSignInEnd
}

/** The addresses the sign-in page watches for; plain strings, so they are tested without Android. */
internal object PsnSignInPages {
    private const val REDIRECT = "https://remoteplay.dl.playstation.net/remoteplay/redirect"
    private const val SIGN_IN = "https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/authorize?"

    fun isSignIn(url: String?) = url != null && url.startsWith(SIGN_IN)

    fun isRedirect(url: String): Boolean = url == REDIRECT || url.startsWith("$REDIRECT?")

    /** Google refuses to sign in inside an app ("disallowed_useragent"), so that sign-in goes to the browser. */
    fun isGoogle(url: String): Boolean = runCatching { java.net.URI(url) }.getOrNull()
        ?.let { it.scheme == "https" && it.host.equals("accounts.google.com", ignoreCase = true) } ?: false
}

/**
 * Sony's own sign-in page. Its last page is caught here, so nobody copies an address from a browser. The password goes
 * only to Sony; the host of the open page is always shown.
 */
internal class PsnSignInDialog(
    private val activity: Activity,
    private val url: String,
    private val onEnd: (PsnSignInEnd) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar)
    private val holder = FrameLayout(activity)
    private val host = TextView(activity)
    private val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
    private val message = TextView(activity)
    private val retry = Button(activity)
    private var webView: WebView? = null
    private var attempt = 0
    private var ended = false
    private val timeout = Runnable { fail(null) }

    fun show() {
        val pad = (12 * activity.resources.displayMetrics.density).toInt()
        val bar = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad / 2, pad / 2, pad / 2)
            addView(host.apply {
                setTextColor(Color.WHITE)
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.START
                textDirection = View.TEXT_DIRECTION_LTR
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(button("Tarayıcıda aç") { end(PsnSignInEnd.Browser) })
            addView(button("İptal") { end(PsnSignInEnd.Cancelled) })
        }
        message.apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(pad * 2, pad * 2, pad * 2, pad)
        }
        retry.apply {
            text = tr("Tekrar dene")
            setTextColor(Color.WHITE)
            isAllCaps = false
            backgroundTintList = android.content.res.ColorStateList.valueOf(BUTTON)
            setOnClickListener { load() }
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BACKGROUND)
            fitsSystemWindows = true
            addView(bar)
            addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, pad / 2))
            addView(message)
            addView(retry, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = pad * 2 })
            addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        dialog.setContentView(content)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnKeyListener { _, code, event ->
            val page = webView
            if (code != KeyEvent.KEYCODE_BACK || page == null || !page.canGoBack()) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_UP) page.goBack()
            true
        }
        dialog.setOnCancelListener { end(PsnSignInEnd.Cancelled) }
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        load()
    }

    fun cancel() = end(PsnSignInEnd.Cancelled)

    private fun end(result: PsnSignInEnd) {
        if (ended) return
        ended = true
        handler.removeCallbacksAndMessages(null)
        val page = webView
        webView = null
        // The page is removed after its own callback has returned.
        handler.post { destroy(page) }
        runCatching { dialog.dismiss() }
        onEnd(result)
    }

    private fun tr(source: String) = AppUiLanguage.text(activity, source)

    private fun button(label: String, action: () -> Unit) =
        Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
            text = tr(label)
            setTextColor(QUIET)
            textSize = 14f
            isAllCaps = false
            setOnClickListener { action() }
        }

    private fun load() {
        destroy(webView)
        webView = null
        val current = ++attempt
        retry.visibility = View.GONE
        message.visibility = View.VISIBLE
        message.text = tr("Sony'nin giriş sayfası açılıyor…")
        host.text = ""
        progress.visibility = View.VISIBLE
        progress.progress = 0
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, PAGE_TIMEOUT_MS)
        // Every sign-in starts clean, so another account's session is not reused. The page opens only after the old
        // cookies are gone: a late removal would delete the ones Sony sets first and leave the page blank.
        var opened = false
        val open = Runnable {
            if (!opened && !ended && current == attempt) {
                opened = true
                openPage()
            }
        }
        try {
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies { handler.post(open) }
        } catch (error: RuntimeException) {
            // WebView is missing or being updated right now.
            return fail(error.javaClass.simpleName)
        }
        // Some phones never answer the removal.
        handler.postDelayed(open, COOKIE_WAIT_MS)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openPage() {
        val view = try {
            WebView(activity)
        } catch (error: RuntimeException) {
            return fail(error.javaClass.simpleName)
        }
        webView = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        // The sign-in moves between sonyentertainmentnetwork.com, sony.com and playstation.com.
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(page: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.INVISIBLE
            }
        }
        view.webViewClient = object : WebViewClient() {
            private fun leaves(page: WebView, address: String): Boolean {
                if (page !== webView) return false
                val result = when {
                    PsnSignInPages.isRedirect(address) -> PsnSignInEnd.Redirect(address)
                    PsnSignInPages.isGoogle(address) -> PsnSignInEnd.Google
                    else -> return false
                }
                end(result)
                return true
            }

            override fun shouldOverrideUrlLoading(page: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && leaves(page, request.url.toString())

            override fun onPageStarted(page: WebView, address: String, favicon: Bitmap?) {
                // Not every redirect (after a POST) asks shouldOverrideUrlLoading.
                if (leaves(page, address)) return page.stopLoading()
                if (page === webView) host.text = Uri.parse(address).host.orEmpty()
            }

            override fun onPageCommitVisible(page: WebView, address: String) = shown(page)

            override fun onPageFinished(page: WebView, address: String) = shown(page)

            override fun onReceivedError(page: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (page === webView && request.isForMainFrame) fail("${error.errorCode}")
            }

            override fun onReceivedHttpError(page: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (page === webView && request.isForMainFrame) fail("HTTP ${response.statusCode}")
            }

            override fun onReceivedSslError(page: WebView, sslHandler: SslErrorHandler, error: SslError) {
                sslHandler.cancel()
                if (page === webView) fail("SSL ${error.primaryError}")
            }

            override fun onRenderProcessGone(page: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Without "true" Android closes the whole app.
                if (page === webView) fail("WebView")
                return true
            }
        }
        holder.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.loadUrl(url)
    }

    private fun shown(page: WebView) {
        if (page !== webView) return
        handler.removeCallbacks(timeout)
        message.visibility = View.GONE
    }

    private fun fail(detail: String?) {
        if (ended) return
        handler.removeCallbacks(timeout)
        SessionLog.add("psn", "giriş sayfası açılamadı: ${detail ?: "süre doldu"}")
        attempt++
        val failed = webView
        webView = null
        handler.post { destroy(failed) }
        progress.visibility = View.INVISIBLE
        message.visibility = View.VISIBLE
        message.text = tr("Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun.") +
            (detail?.let { " ($it)" } ?: "")
        retry.visibility = View.VISIBLE
    }

    private fun destroy(view: WebView?) {
        view ?: return
        runCatching {
            view.stopLoading()
            holder.removeView(view)
            view.destroy()
        }
    }

    private companion object {
        const val PAGE_TIMEOUT_MS = 30_000L
        const val COOKIE_WAIT_MS = 5_000L
        val BACKGROUND = Color.rgb(0x09, 0x0D, 0x18)
        val QUIET = Color.rgb(0xA9, 0xB4, 0xC8)
        val BUTTON = Color.rgb(0x1B, 0x2A, 0x44)
    }
}
