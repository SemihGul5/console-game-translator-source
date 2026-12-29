// SPDX-License-Identifier: AGPL-3.0-only
package com.abrebostudio.consolegametranslator.samsungtv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 2016 Samsung TV'lerde (Tizen 2.x) config.xml sadeleşir (#621); yeni TV'lerde paket değişmez. */
class LegacyTizenPackageTest {
    /** Depodaki gerçek config.xml (testler android/app'te çalışır). */
    private val config: String = listOf("../../samsung_tv/config.xml", "../samsung_tv/config.xml", "samsung_tv/config.xml")
        .map(::File).first { it.exists() }.readText()

    private fun wgt(config: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in listOf("config.xml" to config.toByteArray(), "index.html" to "<p>x</p>".toByteArray())) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun configOf(wgt: ByteArray) =
        WgtSigner.readEntries(wgt).first { it.name == "config.xml" }.data.toString(Charsets.UTF_8)

    @Test
    fun yalnizTizen2deUygulanir() {
        assertTrue(LegacyTizenPackage.applies("2.4.0"))
        assertTrue(LegacyTizenPackage.applies("2.4"))
        assertFalse(LegacyTizenPackage.applies("3.0"))
        assertFalse(LegacyTizenPackage.applies("4.0"))
        assertFalse(LegacyTizenPackage.applies("6.5"))
        assertFalse(LegacyTizenPackage.applies(""))
    }

    /** Paketimizden Tizen 2.4'ün tanımadığı tek satır, TV adresini okuma izni, çıkar; gerisi aynı kalır. */
    @Test
    fun paketimizdenYalnizTanimadigiIzinCikar() {
        val adapted = configOf(LegacyTizenPackage.adapt(wgt(config)))
        assertEquals(config.lines().filterNot { it.contains("privilege/network.public\"") }, adapted.lines())
        assertEquals(config.lines().size - 1, adapted.lines().size)
    }

    /** Bizde olmayan geniş yüzey ayarı da çıkar. */
    @Test
    fun taninmayanSatirlarCikar() {
        val extra = config.replace("</widget>", """  <tizen:metadata key="http://tizen.org/metadata/app_ui_type/base_screen_resolution" value="extensive"/>
</widget>""")
        assertEquals(configOf(LegacyTizenPackage.adapt(wgt(config))), configOf(LegacyTizenPackage.adapt(wgt(extra))))
    }

    /** Yalın paket (#638): SHA-512 imzalı paket yalın [118] alırsa denenir. */
    @Test
    fun yalinPakettenProfilVeAgIzniCikar() {
        val adapted = configOf(LegacyTizenPackage.adapt(wgt(config), lean = true))
        assertFalse(adapted.contains("<tizen:profile"))
        assertFalse(adapted.contains("privilege/network.get"))
        for (kept in listOf("tv.window", "tv.inputdevice", "internet"))
            assertTrue(kept, adapted.contains("http://tizen.org/privilege/$kept\""))
        assertTrue(adapted.contains("required_version=\"2.4\""))
        assertTrue(adapted.contains("<tizen:application id=\"CGTransTV1.Receiver\" package=\"CGTransTV1\""))
        javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(adapted.byteInputStream())
    }

    @Test
    fun digerDosyalarAyniKalir() {
        val files = WgtSigner.readEntries(LegacyTizenPackage.adapt(wgt(config)))
        assertEquals(listOf("config.xml", "index.html"), files.map { it.name })
        assertArrayEquals("<p>x</p>".toByteArray(), files[1].data)
    }

    @Test
    fun cikarilacakSatirYoksaPaketDegismez() {
        val plain = wgt("<widget><tizen:privilege name=\"http://tizen.org/privilege/internet\"/></widget>")
        assertArrayEquals(plain, LegacyTizenPackage.adapt(plain))
    }
}
