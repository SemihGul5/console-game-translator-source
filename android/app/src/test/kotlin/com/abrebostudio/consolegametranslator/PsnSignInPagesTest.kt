package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PsnSignInPagesTest {
    private val redirect = "https://remoteplay.dl.playstation.net/remoteplay/redirect"

    @Test
    fun onlySonysOwnRedirectEndsTheSignIn() {
        assertTrue(PsnSignInPages.isRedirect("$redirect?code=v3.abc&state=x"))
        assertTrue(PsnSignInPages.isRedirect("$redirect?error=access_denied"))
        assertFalse(PsnSignInPages.isRedirect("${redirect}ed?code=x"))
        assertFalse(PsnSignInPages.isRedirect("https://example.com/?next=$redirect?code=x"))
        assertFalse(PsnSignInPages.isRedirect("http://remoteplay.dl.playstation.net/remoteplay/redirect?code=x"))
    }

    @Test
    fun googleSignInGoesToTheBrowser() {
        assertTrue(PsnSignInPages.isGoogle("https://accounts.google.com/o/oauth2/v2/auth?x=1"))
        assertFalse(PsnSignInPages.isGoogle("https://my.account.sony.com/?next=accounts.google.com"))
        assertFalse(PsnSignInPages.isGoogle("https://accounts.google.com.example.com/"))
    }

    @Test
    fun onlySonysSignInPageIsOpened() {
        assertTrue(PsnSignInPages.isSignIn("https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/authorize?state=x"))
        assertFalse(PsnSignInPages.isSignIn("https://example.com/2.0/oauth/authorize?state=x"))
        assertFalse(PsnSignInPages.isSignIn(null))
    }
}
