package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UsageStatisticsTest {
    @Test
    fun `values are short, clean and well named`() {
        val values = UsageStatistics.values(mapOf(
            "seconds" to 12, "success" to true, "minutes" to 3.9, "empty" to null, "Bad Name" to "x",
            "reason" to "kisi@example.com 192.168.1.27 " + "uzun ".repeat(60),
        ))
        assertEquals(setOf("seconds", "success", "minutes", "reason"), values.keys)
        assertEquals(12L, values["seconds"])
        assertEquals(1L, values["success"])
        assertEquals(3L, values["minutes"])
        val reason = values["reason"].toString()
        assertEquals(100, reason.length)
        assertFalse(reason, reason.contains("example.com") || reason.contains("1.27"))
    }

    @Test
    fun `a Dart stack trace becomes frames`() {
        val frames = UsageStatistics.dartFrames("""
            #0      _HomeScreenState._openPs5 (package:gametranslate/main.dart:3930:7)
            #1      main (package:gametranslate/main.dart:74)
            <asynchronous suspension>
            #2      List.[] (dart:core-patch/growable_array.dart)
        """.trimIndent())
        assertEquals(3, frames.size)
        assertEquals("_HomeScreenState", frames[0].className)
        assertEquals("_openPs5", frames[0].methodName)
        assertEquals("package:gametranslate/main.dart", frames[0].fileName)
        assertEquals(3930, frames[0].lineNumber)
        assertEquals("main", frames[1].methodName)
        assertEquals("[]", frames[2].methodName)
        assertTrue(UsageStatistics.dartFrames("no stack").isEmpty())
    }

    @Test
    fun `nothing is collected before the user agrees and never for advertising`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (key in listOf(
            "firebase_analytics_collection_enabled", "firebase_crashlytics_collection_enabled",
            "google_analytics_adid_collection_enabled", "google_analytics_ssaid_collection_enabled",
            "google_analytics_default_allow_ad_storage", "google_analytics_default_allow_ad_user_data",
            "google_analytics_default_allow_ad_personalization_signals",
        )) assertTrue(key, manifest.contains("android:name=\"$key\" android:value=\"false\""))
        assertTrue(manifest.contains("com.google.android.gms.permission.AD_ID\" tools:node=\"remove\""))
    }
}
