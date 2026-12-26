// SPDX-License-Identifier: AGPL-3.0-only
// WebView settings and error handling from CouchSubs (TvInstallScreen.kt, SamsungSignIn).
package com.abrebostudio.consolegametranslator

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.abrebostudio.consolegametranslator.samsungtv.SamsungLogin

/**
 * Samsung's own sign-in page. When the user has signed in, Samsung posts the answer to this phone (SamsungLogin.Listener)
 * and the install goes on by itself. "Tarayıcıda aç" does the same in the phone's browser, with its saved passwords.
 */
internal class SamsungSignInDialog(private val activity: Activity, private val onClosed: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar)
    private val holder = FrameLayout(activity)
    private val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
    private val message = TextView(activity)
    private val retry = Button(activity)
    private var webView: WebView? = null
    private var visible = false
    private val timeout = Runnable { if (!visible) fail(null) }

    fun show() {
        val pad = (12 * activity.resources.displayMetrics.density).toInt()
        val bar = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
            addView(TextView(activity).apply {
                text = tr("Samsung girişi")
                setTextColor(Color.WHITE)
                textSize = 17f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(button("Tarayıcıda aç") { openInBrowser() })
            addView(button("İptal") { onClosed() })
        }
        message.apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(pad * 2, pad * 2, pad * 2, pad)
        }
        retry.apply {
            text = tr("Tekrar dene")
            setOnClickListener { load() }
        }
        val notice = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(message)
            addView(retry, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BACKGROUND)
            fitsSystemWindows = true
            addView(bar)
            addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, pad / 2))
            addView(notice)
            addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        dialog.setContentView(content)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener { onClosed() }
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        load()
    }

    fun dismiss() {
        handler.removeCallbacks(timeout)
        destroyPage()
        runCatching { dialog.dismiss() }
    }

    private fun tr(source: String) = AppUiLanguage.text(activity, source)

    private fun button(label: String, action: () -> Unit) =
        Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
            text = tr(label)
            setTextColor(ACCENT)
            setOnClickListener { action() }
        }

    private fun openInBrowser() {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SamsungLogin.authorizeUrl)))
        } catch (_: ActivityNotFoundException) {
            fail(null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun load() {
        destroyPage()
        visible = false
        retry.visibility = View.GONE
        message.visibility = View.VISIBLE
        message.text = tr("Samsung'un giriş sayfası açılıyor…")
        progress.visibility = View.VISIBLE
        progress.progress = 0
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, PAGE_TIMEOUT_MS)
        val view = try {
            WebView(activity)
        } catch (error: RuntimeException) {
            // WebView is missing or being updated right now.
            return fail(error.javaClass.simpleName)
        }
        webView = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            // The answer goes from Samsung's https page to http://localhost.
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            // Samsung's account pages have trouble with the WebView's "; wv" mark.
            userAgentString = userAgentString.replace("; wv", "")
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.INVISIBLE
            }
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(page: WebView, url: String) = shown(page)

            override fun onPageFinished(page: WebView, url: String) = shown(page)

            override fun onReceivedError(page: WebView, request: WebResourceRequest, error: WebResourceError) {
                // The answer's own address is this phone; its errors are not the sign-in page's.
                if (page !== webView || !request.isForMainFrame || isCallback(request.url)) return
                fail("${error.errorCode}")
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
        view.loadUrl(SamsungLogin.authorizeUrl)
    }

    private fun isCallback(uri: Uri) = uri.host == "localhost" && uri.port == SamsungLogin.CALLBACK_PORT

    private fun shown(page: WebView) {
        if (page !== webView) return
        visible = true
        handler.removeCallbacks(timeout)
        message.visibility = View.GONE
    }

    private fun fail(detail: String?) {
        handler.removeCallbacks(timeout)
        SessionLog.add("samsung-tv", "giriş sayfası açılamadı: ${detail ?: "süre doldu"}")
        // The page is removed after its own callback has returned.
        val failed = webView
        webView = null
        handler.post { destroy(failed) }
        progress.visibility = View.INVISIBLE
        message.visibility = View.VISIBLE
        message.text = tr("Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer.") +
            (detail?.let { " ($it)" } ?: "")
        retry.visibility = View.VISIBLE
    }

    private fun destroyPage() {
        val view = webView
        webView = null
        destroy(view)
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
        val BACKGROUND = Color.rgb(0x09, 0x0D, 0x18)
        val ACCENT = Color.rgb(0x4D, 0xE2, 0xD0)
    }
}
