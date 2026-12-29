package com.abrebostudio.consolegametranslator.lgtv

import com.abrebostudio.consolegametranslator.LgTvAppInstaller
import com.abrebostudio.consolegametranslator.samsungtv.InstallLog
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.command.AbstractCommandSupport
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.openssl.jcajce.JcePEMEncryptorBuilder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.StringWriter
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Collections

/**
 * The whole phone install against a real SSH server that plays an LG TV in developer mode: the bundled package, the TV's
 * passphrase-protected key, jsch and our command lines.
 */
class LgInstallFlowTest {
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val ipk = File("../../assets/tv/lg-receiver.ipk").readBytes()
    private val folder: File = Files.createTempDirectory("lg-flow").toFile()
    private val commands = Collections.synchronizedList(mutableListOf<String>())
    private val log = Collections.synchronizedList(mutableListOf<String>())
    private var uploaded: ByteArray? = null
    private var installed: String? = null
    private var systemInfo = """{"returnValue":true,"modelName":"OLED55C24LA","UHD":"true","sdkVersion":"7.3.0"}"""
    private lateinit var tv: SshServer
    private var downloads = 0

    private inner class TvCommand(private val line: String) : AbstractCommandSupport(line, null) {
        override fun run() {
            commands += line
            val reply = when {
                line.startsWith("cat /media/developer/apps") -> installed?.let {
                    """{"id":"${LgInstaller.APP_ID}","version":"$it","vendor":"Abrebo Studio","title":"Console Game Translator TV"}"""
                } ?: "cat: can't open"
                line.contains("cat > ") -> { uploaded = inputStream.readBytes(); "" }
                line.startsWith("wc -c") -> "${uploaded!!.size}\n"
                line.contains("getSystemInfo") -> systemInfo
                line.contains("dev/install") -> { installed = LgHdPackage.version(ipk); """{"returnValue":true,"details":{"state":"installed"}}""" }
                else -> ""
            }
            outputStream.write(reply.toByteArray())
            outputStream.flush()
            onExit(0)
        }
    }

    @Before
    fun startTv() {
        tv = SshServer.setUpDefaultServer().apply {
            host = "127.0.0.1"
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider().apply { algorithm = "RSA"; keySize = 2048 }
            // Like webOS 3 and 4: only the old ssh-rsa (SHA-1) signature, which jsch refuses unless it is asked for.
            signatureFactories = listOf(BuiltinSignatures.rsa)
            setPublickeyAuthenticator { name, key, _ -> name == "prisoner" && KeyUtils.compareKeys(key, pair.public) }
            setCommandFactory { _, line -> TvCommand(line) as Command }
            start()
        }
    }

    @After
    fun stopTv() {
        tv.stop(true)
        LgHdPackage.storeFile = null
        folder.deleteRecursively()
    }

    private fun keyServer(): ByteArray {
        downloads++
        val writer = StringWriter()
        JcaPEMWriter(writer).use {
            it.writeObject(pair.private, JcePEMEncryptorBuilder("AES-128-CBC").setProvider(BouncyCastleProvider()).build("A1B2C3".toCharArray()))
        }
        return writer.toString().toByteArray()
    }

    private fun installer(port: Int = tv.port) = LgTvAppInstaller(
        folder, { ipk }, InstallLog { log += it },
        shell = { _, key -> JschShell("127.0.0.1", key, port = port, connectTimeoutMs = 5_000) },
        downloadKey = { keyServer() },
        whyUnreachable = { LgUnreachableReason.DEV_MODE_OFF },
        executor = { it.run() },
        pollIntervalMs = 1,
    )

    @Test
    fun installsWithThePassphraseThenOpensWithoutIt() {
        val first = installer()
        assertNull(first.savedHost())
        assertTrue(first.start("192.168.1.40", "a1b2c3", replace = false, address = null, code = null))
        assertEquals("done ${first.status()}", "done", first.status()["step"])
        assertEquals(true, first.status()["installed"])
        assertArrayEquals(ipk, uploaded)
        assertEquals("192.168.1.40", first.savedHost())
        assertEquals(1, downloads)

        // The app was closed since: a new installer reads the key and the TV from the phone.
        commands.clear()
        val later = installer()
        assertEquals("192.168.1.40", later.savedHost())
        assertTrue(later.start("192.168.1.40", "", replace = false, address = "192.168.1.13:50123", code = "004211"))
        assertEquals("done", later.status()["step"])
        assertEquals(false, later.status()["installed"])
        assertEquals(1, downloads)
        assertTrue(commands.any { it.contains("applicationManager/launch") && it.contains(""""params":{"address":"192.168.1.13:50123","code":"004211"}""") })
        assertFalse("the code stays out of the log", log.any { "004211" in it })
    }

    @Test
    fun saysWhatIsMissing() {
        val app = installer()
        app.start("192.168.1.40", "", replace = false, address = null, code = null)
        assertEquals("passphrase_needed", app.status()["error"])
        app.start("192.168.1.40", "ZZZZZZ", replace = false, address = null, code = null)
        assertEquals("wrong_passphrase", app.status()["error"])
        assertFalse(app.hasKey("192.168.1.40"))
        tv.stop(true)
        app.start("192.168.1.40", "A1B2C3", replace = false, address = null, code = null)
        assertEquals("dev_mode_off", app.status()["error"])
        assertNull(app.savedHost())
    }

    @Test
    fun aKeyTheTvNoLongerTakesIsForgotten() {
        val app = installer()
        app.start("192.168.1.40", "A1B2C3", replace = false, address = null, code = null)
        assertEquals("done", app.status()["step"])
        tv.setPublickeyAuthenticator { _, _, _ -> false }
        app.start("192.168.1.40", "", replace = false, address = null, code = null)
        assertEquals("key_refused", app.status()["error"])
        assertNull("the passphrase is asked again", app.savedHost())
    }

    @Test
    fun theSameTvAtANewAddressNeedsNoPassphrase() {
        val app = installer()
        app.start("192.168.1.40", "A1B2C3", replace = false, address = null, code = null)
        app.start("192.168.1.77", "", replace = false, address = null, code = null)
        assertEquals("done", app.status()["step"])
        assertEquals("192.168.1.77", app.savedHost())
        assertEquals(1, downloads)
    }

    @Test
    fun anOldFullHdTvGetsThe720pPackage() {
        systemInfo = """{"returnValue":true,"modelName":"43LH590V-ZE","UHD":"false","sdkVersion":"03.70.50"}"""
        val app = installer()
        app.start("192.168.1.40", "A1B2C3", replace = false, address = null, code = null)
        assertEquals("done", app.status()["step"])
        assertArrayEquals(LgHdPackage.adapt(ipk), uploaded)
    }

    @Test
    fun theBundledPackageIsOursAndReadable() {
        val source = org.json.JSONObject(File("../../lg_tv/appinfo.json").readText())
        assertEquals(source.getString("version"), LgHdPackage.version(ipk))
        assertEquals(LgInstaller.APP_ID, source.getString("id"))
        assertEquals(LgInstaller.OUR_TITLE, source.getString("title"))
        assertEquals(LgInstaller.OUR_VENDOR, source.getString("vendor"))
        assertNull(LgHdPackage.version("no package".toByteArray()))
        assertTrue(LgHdPackage.adapt(ipk) != null)
    }
}
