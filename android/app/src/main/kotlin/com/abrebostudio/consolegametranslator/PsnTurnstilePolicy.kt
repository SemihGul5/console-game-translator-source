package com.abrebostudio.consolegametranslator

import java.net.URI
import java.util.Locale

/** Keep the broker page fixed while allowing Turnstile's nested challenge resources. */
internal class PsnTurnstilePolicy(private val page: String) {
    fun allowsNavigation(url: String, isMainFrame: Boolean): Boolean =
        url == page || (!isMainFrame && allowsResource(url))

    fun allowsResource(url: String): Boolean {
        if (url == page || url == "about:blank" || url == "about:srcdoc") return true
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        // Turnstile chooses different challenge/probe endpoints per session.
        // These hosts also appear in the Cloudflare iframe's own CSP.
        return host == "challenges.cloudflare.com" || host.endsWith(".challenges.cloudflare.com") ||
            host == "ca1.cloudflarecaptcha.com" || host == "ca2.cloudflarecaptcha.com" ||
            host == "dnstest.dev"
    }
}

internal object PsnTurnstileRetry {
    const val MAX_RETRIES = 2

    /** Errors that repeat on every attempt; retrying them only delays the message. */
    private val permanentErrors = setOf(
        android.webkit.WebViewClient.ERROR_BAD_URL,
        android.webkit.WebViewClient.ERROR_UNSUPPORTED_SCHEME,
        android.webkit.WebViewClient.ERROR_UNSAFE_RESOURCE,
        android.webkit.WebViewClient.ERROR_FILE,
        android.webkit.WebViewClient.ERROR_FILE_NOT_FOUND,
    )

    /** Mobile networks often drop the first DNS or TLS attempt; retry everything else. */
    fun shouldRetry(errorCode: Int, retriesDone: Int, maxRetries: Int = MAX_RETRIES): Boolean =
        retriesDone < maxRetries && errorCode !in permanentErrors

    fun delayMillis(retriesDone: Int): Long = 1_000L shl retriesDone
}
