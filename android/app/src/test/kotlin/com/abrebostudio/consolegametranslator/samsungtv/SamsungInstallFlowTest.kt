package com.abrebostudio.consolegametranslator.samsungtv

import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.pkcs.PKCS10CertificationRequest
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/**
 * The whole install from the phone against a pretend Samsung TV over a real socket: read the TV, sign in, get the
 * certificate, sign the real receiver package, send it, install, open. Only Samsung's own servers and the TV are fake.
 */
class SamsungInstallFlowTest {
    private val archive = listOf("../../assets/tv/samsung-receiver.zip", "../assets/tv/samsung-receiver.zip", "assets/tv/samsung-receiver.zip")
        .map(::File).first { it.exists() }.readBytes()
    private val receiver = SamsungReceiverPackage.from(archive)
    private val folder = Files.createTempDirectory("samsung-tv").toFile()
    private val steps = CopyOnWriteArrayList<InstallStep>()
    private val lines = CopyOnWriteArrayList<String>()
    private val samsung = FakeSamsung()
    private var signIns = 0
    private val tvs = ArrayList<FakeTv>()

    private fun tv(configure: FakeTv.() -> Unit = {}) = FakeTv().apply(configure).also { tvs.add(it) }

    @After fun closeTvs() = tvs.forEach { it.close() }

    private fun installer(tv: FakeTv, signIn: () -> SamsungAccount = { signIns++; SamsungAccount("tok", "user", "a@b.c") }) =
        SamsungInstaller("127.0.0.1", File(folder, "profiles"), { SdbKey.loadOrCreate(File(folder, "sdbkey")) },
            SamsungCertificates(samsung), signIn, { steps.add(it) }, InstallLog { lines.add(it) }, tv.port, killSettleMs = 0)

    private fun failure(block: () -> Unit): SamsungInstallException =
        runCatching(block).exceptionOrNull() as? SamsungInstallException ?: throw AssertionError("must fail")

    @Test fun theBundledReceiverIsTheSourceTree() {
        val sources = File(listOf("../../samsung_tv", "../samsung_tv", "samsung_tv").first { File(it, "config.xml").exists() })
        val entries = WgtSigner.readEntries(receiver.wgt).associate { it.name to it.data }
        assertEquals(setOf("config.xml", "index.html", "style.css", "receiver.js", "platform.js", "app.js", "icon.png"), entries.keys)
        for ((name, data) in entries) {
            val source = File(sources, name).readBytes()
            if (name.endsWith(".png")) assertArrayEquals(name, source, data)
            // Git may check the sources out with other line endings than the ones packaged.
            else assertEquals("$name: run tool/package_samsung_receiver.ps1", String(source).replace("\r\n", "\n"), String(data).replace("\r\n", "\n"))
        }
        assertTrue(String(entries.getValue("config.xml")).contains("""id="${SamsungInstaller.APP_ID}" package="${SamsungInstaller.PACKAGE_ID}""""))
        assertTrue(String(entries.getValue("config.xml")).contains("<name>${SamsungDiagnostics.OUR_TITLE}</name>"))
        assertTrue(String(entries.getValue("config.xml")).contains("""version="${receiver.version}""""))
    }

    @Test fun firstInstallSignsInOnceAndInstallsTheSignedReceiver() {
        val tv = tv()
        val result = installer(tv).ensureInstalled({ receiver.wgt }, receiver.version)
        assertEquals(SamsungInstaller.Result(receiver.version, true), result)
        assertEquals(1, signIns)
        assertEquals(listOf(InstallStep.CONNECTING, InstallStep.READING, InstallStep.SIGN_IN, InstallStep.CERTIFICATE,
            InstallStep.SIGNING, InstallStep.INSTALLING, InstallStep.LAUNCHING), steps.toList())
        val names = ArrayList<String>()
        ZipInputStream(ByteArrayInputStream(tv.packages.single())).use { zip -> while (true) names.add((zip.nextEntry ?: break).name) }
        assertEquals(listOf("author-signature.xml", "signature1.xml", "config.xml", "index.html", "style.css", "platform.js", "receiver.js", "app.js", "icon.png"), names)
        assertTrue(tv.commands.none { it.contains("uninstall") })
        assertEquals("0 was_execute CGTransTV1.Receiver", tv.commands.last())
        // Nothing that identifies the TV or the account is written to the log.
        assertTrue(lines.none { it.contains(FakeTv.DUID) || it.contains("tok") || it.contains("a@b.c") })

        // An update of the same TV needs no second sign-in and closes the running app first.
        tv.installed = "1.0.0"
        installer(tv).ensureInstalled({ receiver.wgt }, receiver.version)
        assertEquals(1, signIns)
        assertEquals(receiver.version, tv.installed)
        assertTrue(tv.commands.contains("0 was_kill CGTransTV1.Receiver"))
    }

    @Test fun anUpToDateTvOnlyOpensTheApp() {
        val tv = tv { installed = receiver.version }
        assertEquals(SamsungInstaller.Result(receiver.version, false), installer(tv).ensureInstalled({ receiver.wgt }, receiver.version))
        assertEquals(0, signIns)
        assertTrue(tv.packages.isEmpty())
        assertEquals("0 was_execute CGTransTV1.Receiver", tv.commands.last())
    }

    /** Opening from the phone: nothing is read, installed or asked; a running app is only restarted when told to. */
    @Test fun openingOnlySendsTheOpenCommand() {
        val tv = tv { installed = receiver.version; execute = "app_id[CGTransTV1.Receiver] resumed" }
        assertEquals(SdbOpen.RESUMED, installer(tv).openApp())
        assertEquals(listOf("0 was_execute CGTransTV1.Receiver"), tv.commands.toList())
        tv.execute = "app_id[CGTransTV1.Receiver] launched"
        assertEquals(SdbOpen.LAUNCHED, installer(tv).openApp(restart = true))
        assertEquals(listOf("0 was_kill CGTransTV1.Receiver", "0 was_execute CGTransTV1.Receiver"), tv.commands.drop(1))
        tv.execute = "app_id[CGTransTV1.Receiver] launch failed"
        assertEquals(SdbOpen.FAILED, installer(tv).openApp())
        assertEquals(0, signIns)
        assertTrue(tv.packages.isEmpty())
    }

    @Test fun aTvThatIsOffIsUnreachableAtOnce() {
        val tv = tv()
        tv.close()
        val started = System.nanoTime()
        assertEquals(SdbOpen.UNREACHABLE, installer(tv).openApp())
        assertTrue(System.nanoTime() - started < 6_000_000_000)
        assertTrue(tv.commands.isEmpty())
    }

    @Test fun anUltraWideMonitorGetsTheWidePage() {
        fun page(wide: Boolean): String {
            val tv = tv()
            SamsungInstaller("127.0.0.1", File(folder, "profiles"), { SdbKey.loadOrCreate(File(folder, "sdbkey")) }, SamsungCertificates(samsung),
                { SamsungAccount("tok", "user", "a@b.c") }, port = tv.port, killSettleMs = 0, wideScreen = wide)
                .ensureInstalled({ receiver.wgt }, receiver.version)
            return String(WgtSigner.readEntries(tv.packages.single()).first { it.name == "index.html" }.data)
        }
        assertTrue(page(true).contains("width=device-width"))
        assertTrue(page(false).contains("width=1920,initial-scale=1"))
    }

    @Test fun aCopyInstalledFromTheComputerIsRemovedOnlyAfterTheUserAgrees() {
        val tv = tv { installed = "1.1.0"; otherCertificate = true }
        assertEquals(SamsungInstallError.OLD_COPY, failure { installer(tv).ensureInstalled({ receiver.wgt }, receiver.version) }.error)
        assertEquals("1.1.0", tv.installed)
        assertTrue(tv.commands.none { it.contains("uninstall") })

        val result = installer(tv).ensureInstalled({ receiver.wgt }, receiver.version, replace = true)
        assertTrue(result.installed)
        assertEquals(receiver.version, tv.installed)
        assertTrue(tv.commands.contains("0 vd_appuninstall CGTransTV1"))
        assertEquals(1, signIns)
    }

    @Test fun anOldCopyIsNotRemovedEvenWhenTheListCannotBeRead() {
        val tv = tv { installed = "1.1.0"; otherCertificate = true; listing = "closed" }
        assertEquals(SamsungInstallError.OLD_COPY, failure { installer(tv).ensureInstalled({ receiver.wgt }, receiver.version) }.error)
        assertEquals("1.1.0", tv.installed)
    }

    @Test fun aRejectedCertificateIsAskedForAgainNextTime() {
        val tv = tv { answer = "install failed[118, -12]\nreason: Check certificate error : :Invalid format of certificate in signature.:<-2>" }
        assertEquals(SamsungInstallError.CERTIFICATE_REJECTED, failure { installer(tv).ensureInstalled({ receiver.wgt }, receiver.version) }.error)
        tv.answer = null
        assertTrue(installer(tv).ensureInstalled({ receiver.wgt }, receiver.version).installed)
        assertEquals(2, signIns)
    }

    @Test fun aFullTvAndAnOldTvAreNamed() {
        val full = tv { answer = "app_id[CGTransTV1.Receiver] download failed[116]" }
        assertEquals(SamsungInstallError.NOT_ENOUGH_SPACE, failure { installer(full).ensureInstalled({ receiver.wgt }, receiver.version) }.error)
        val old = tv { platform = "2.3" }
        assertEquals(SamsungInstallError.TOO_OLD, failure { installer(old).ensureInstalled({ receiver.wgt }, receiver.version) }.error)
        assertTrue(old.packages.isEmpty())
    }

    @Test fun tizen4GetsTheDeviceProfileFirst() {
        val tv = tv { platform = "4.0" }
        assertTrue(installer(tv).ensureInstalled({ receiver.wgt }, receiver.version).installed)
        assertEquals(listOf("/opt/usr/apps/tmp/device-profile.xml"), tv.otherFiles)
    }

    @Test fun aTvFrom2016GetsTheProfileInItsOwnFolderAndAPlainerPackageOnTheSecondTry() {
        val tv = tv { platform = "2.4.0"; answers.add("app_id[CGTransTV1.Receiver] install failed[118]") }
        assertTrue(installer(tv).ensureInstalled({ receiver.wgt }, receiver.version).installed)
        assertEquals(listOf("/home/developer/device-profile.xml"), tv.otherFiles)
        val configs = tv.packages.map { wgt -> String(WgtSigner.readEntries(wgt).first { it.name == "config.xml" }.data) }
        assertEquals(listOf(true, false), configs.map { it.contains("<tizen:profile") })
    }

    @Test fun aDroppedConnectionIsTriedOnceMore() {
        val tv = tv { dropInstalls = 1 }
        assertTrue(installer(tv).ensureInstalled({ receiver.wgt }, receiver.version).installed)
        assertEquals(receiver.version, tv.installed)
    }

    @Test fun aConnectionThatKeepsDroppingNeverSuggestsRemovingTheOldCopy() {
        val tv = tv { dropInstalls = 9; installed = "1.0.0" }
        assertEquals(SamsungInstallError.CONNECTION_LOST, failure { installer(tv).ensureInstalled({ receiver.wgt }, receiver.version) }.error)
        assertEquals("1.0.0", tv.installed)
    }

    @Test fun samsungRefusingTheAccountIsACertificateError() {
        samsung.refuse = true
        val tv = tv()
        assertEquals(SamsungInstallError.CERTIFICATE_FAILED, failure { installer(tv).ensureInstalled({ receiver.wgt }, receiver.version) }.error)
        assertTrue(tv.packages.isEmpty())
    }

    @Test fun cancellingDuringTheInstallStopsIt() {
        val tv = tv { hangOnInstall = true }
        val install = installer(tv)
        var error: Throwable? = null
        val worker = thread { error = runCatching { install.ensureInstalled({ receiver.wgt }, receiver.version) }.exceptionOrNull() }
        assertTrue(tv.waitForInstall())
        install.cancel()
        worker.join(10_000)
        assertFalse(worker.isAlive)
        assertEquals(SamsungInstallError.CANCELLED, (error as SamsungInstallException).error)
    }

    @Test fun aTvThatStopsAnsweringEndsWithAConnectionError() {
        val tv = tv { hangOnInstall = true }
        val install = installer(tv).apply { stallLimits = { if (it == "installing") 400L else TvStall.limitFor(it) } }
        assertEquals(SamsungInstallError.CONNECTION_LOST, failure { install.ensureInstalled({ receiver.wgt }, receiver.version) }.error)
    }

    /** Samsung's certificate service with a small test CA. */
    private class FakeSamsung : HttpPost {
        var refuse = false
        override fun post(url: String, contentType: String, body: ByteArray): HttpReply {
            if (refuse) return HttpReply(401, "Unauthorized", """{"message":"Invalid access token"}""".toByteArray())
            if (url == SamsungCertificates.DISTRIBUTOR_PROFILE_URL) return HttpReply(200, "OK", "<profile/>".toByteArray())
            val text = String(body, Charsets.ISO_8859_1)
            val end = "-----END CERTIFICATE REQUEST-----"
            val pem = text.substring(text.indexOf("-----BEGIN CERTIFICATE REQUEST-----"), text.indexOf(end) + end.length)
            val request = JcaPKCS10CertificationRequest(PEMParser(StringReader(pem)).readObject() as PKCS10CertificationRequest)
            return HttpReply(200, "OK", SamsungCsr.pem(TestCertificates.issue("CN=Test", request.publicKey).encoded, "CERTIFICATE"))
        }
    }

    /** A Samsung TV's sdbd that takes any number of connections and keeps what is installed. */
    private class FakeTv {
        companion object { const val DUID = "A1B2C3D4E5F6G" }

        private val server = ServerSocket(0)
        val port get() = server.localPort
        @Volatile var platform = "6.5"
        @Volatile var installed: String? = null
        @Volatile var otherCertificate = false
        @Volatile var answer: String? = null
        val answers = java.util.concurrent.ConcurrentLinkedQueue<String>()
        @Volatile var listing: String? = null
        @Volatile var execute = "app_id[CGTransTV1.Receiver] launched"
        @Volatile var dropInstalls = 0
        @Volatile var hangOnInstall = false
        @Volatile private var installing = false
        val commands = CopyOnWriteArrayList<String>()
        val packages = CopyOnWriteArrayList<ByteArray>()
        val otherFiles = CopyOnWriteArrayList<String>()
        private val sockets = CopyOnWriteArrayList<Socket>()

        init {
            thread(isDaemon = true) {
                while (true) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    sockets.add(socket)
                    thread(isDaemon = true) { runCatching { socket.use(::serve) } }
                }
            }
        }

        fun close() {
            server.close()
            sockets.forEach { runCatching { it.close() } }
        }

        fun waitForInstall(): Boolean {
            repeat(200) { if (installing) return true; Thread.sleep(25) }
            return false
        }

        private fun versionOf(wgt: ByteArray) = Regex("""<widget\b[^>]*\bversion="([^"]+)"""")
            .find(String(WgtSigner.readEntries(wgt).first { it.name == "config.xml" }.data))!!.groupValues[1]

        private fun reply(command: String, drop: () -> Nothing): String {
            commands.add(command)
            return when {
                command == "0 getduid" -> "$DUID\n"
                command == "0 vd_applist" -> listing ?: buildString {
                    append("\t-------------app_title  =  Jellyfin----\n\t-------------app_tizen_id  =  AprZAARz4r.Jellyfin----\n\t-------------app_version  =  1.2.3----\n\t--------\n")
                    installed?.let { append("\t-------------app_title  =  Console Game Translator TV----\n\t-------------app_tizen_id  =  CGTransTV1.Receiver----\n\t-------------app_version  =  $it----\n\t--------\n") }
                }
                command.startsWith("0 vd_appinstall CGTransTV1.Receiver ") -> {
                    installing = true
                    if (hangOnInstall) while (true) Thread.sleep(50)
                    if (dropInstalls > 0) { dropInstalls--; drop() }
                    answers.poll() ?: answer ?: if (otherCertificate && installed != null)
                        "app_id[CGTransTV1.Receiver] install failed[118, -12]\nreason: Check certificate error : :Package with the same id and different certificate has been already installed.:<-12>"
                    else {
                        installed = versionOf(packages.last())
                        "app_id[CGTransTV1.Receiver] installing[100]\nspend time for pkgcmd is [1234]ms\ncmd_ret:0"
                    }
                }
                command.startsWith("0 vd_appuninstall ") -> { installed = null; "uninstall completed" }
                command.startsWith("0 was_execute ") -> execute
                else -> "ok"
            }
        }

        private fun serve(socket: Socket) {
            val input = socket.getInputStream().buffered()
            val output = socket.getOutputStream()
            fun send(frame: SdbFrame) { output.write(SdbFrame.encode(frame)); output.flush() }
            fun next() = SdbFrame.read(input)
            check(next().command == SdbFrame.CNXN)
            send(SdbFrame(SdbFrame.CNXN, 0x01000000, 4096, "device::fake".toByteArray()))
            var id = 100
            while (true) {
                val open = next()
                if (open.command != SdbFrame.OPEN) continue
                val service = String(open.payload).trimEnd('\u0000')
                val local = open.arg0
                val mine = ++id
                send(SdbFrame(SdbFrame.OKAY, mine, local))
                fun write(data: ByteArray) {
                    send(SdbFrame(SdbFrame.WRTE, mine, local, data))
                    check(next().command == SdbFrame.OKAY)
                }
                when {
                    service == "capability:" -> write("xxplatform_version:$platform\nsdk_toolpath:/opt/usr/apps/tmp\n".toByteArray())
                    service.startsWith("shell:") -> write(reply(service.removePrefix("shell:")) { socket.close(); error("dropped") }.toByteArray())
                    service == "sync:" -> {
                        val all = ByteArrayOutputStream()
                        var done = false
                        while (!done) {
                            val frame = next()
                            check(frame.command == SdbFrame.WRTE)
                            send(SdbFrame(SdbFrame.OKAY, mine, local))
                            all.write(frame.payload)
                            done = store(all.toByteArray())
                        }
                        write(SdbFrame.syncPacket("OKAY", ByteArray(0)))
                    }
                }
                send(SdbFrame(SdbFrame.CLSE, mine, local))
                next()
            }
        }

        /** True when DONE has arrived and the file is stored. */
        private fun store(all: ByteArray): Boolean {
            val buffer = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN)
            val data = ByteArrayOutputStream()
            var path = ""
            while (buffer.remaining() >= 8) {
                val id = ByteArray(4).also { buffer.get(it) }.toString(Charsets.US_ASCII)
                val length = buffer.int
                if (buffer.remaining() < length) return false
                val payload = ByteArray(length).also { buffer.get(it) }
                when (id) {
                    "SEND" -> path = String(payload)
                    "DATA" -> data.write(payload)
                    "DONE" -> {
                        if (path.endsWith(".wgt")) packages.add(data.toByteArray()) else otherFiles.add(path)
                        return true
                    }
                }
            }
            return false
        }
    }
}
