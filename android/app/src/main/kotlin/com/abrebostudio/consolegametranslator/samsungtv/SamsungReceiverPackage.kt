package com.abrebostudio.consolegametranslator.samsungtv

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The unsigned TV app, taken from the receiver archive in the phone app (assets/tv/samsung-receiver.zip). */
class SamsungReceiverPackage private constructor(val wgt: ByteArray, val version: String) {
    companion object {
        /** What the computer setup installs too (tool/package_samsung_installer.ps1); guides and licences stay out. */
        private val FILES = listOf("config.xml", "index.html", "style.css", "platform.js", "receiver.js", "app.js", "icon.png")

        fun from(archive: ByteArray): SamsungReceiverPackage {
            val entries = WgtSigner.readEntries(archive).associateBy { it.name }
            val missing = FILES.filter { it !in entries }
            if (missing.isNotEmpty())
                throw SamsungInstallException(SamsungInstallError.INSTALL_FAILED, "TV paketi eksik: ${missing.joinToString()}")
            val config = entries.getValue("config.xml").data.toString(Charsets.UTF_8)
            val version = Regex("""<widget\b[^>]*\bversion="(\d+(?:\.\d+)+)"""").find(config)?.groupValues?.get(1)
                ?: throw SamsungInstallException(SamsungInstallError.INSTALL_FAILED, "TV paketinde sürüm yok")
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                for (name in FILES) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(entries.getValue(name).data)
                    zip.closeEntry()
                }
            }
            return SamsungReceiverPackage(out.toByteArray(), version)
        }
    }
}
