// SPDX-License-Identifier: AGPL-3.0-only
// Masaüstündeki windows/src/CouchSubs.TvInstall/Samsung/SamsungTvInstaller.cs'in telefon karşılığı: mantık aynıdır,
// sdb ve imza TizenSdb.Core yerine bu klasördeki Kotlin kodudur.
package com.abrebostudio.consolegametranslator.samsungtv

import java.io.File
import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Kurulumun TV ile konuşan kısmı; testlerde gerçek TV yerine sahtesi kullanılır. */
interface SamsungTvShell {
    /** Hazır (imzalı) paketi gönderip `vd_appinstall` ile kurar; TV'nin bütün çıktısını döner. */
    fun install(): String
    fun shell(command: String): String
}

/** Her adım ve TV'nin bütün yanıtları [sink]'e yazılır (uygulamada SessionLog: "Sorun bildir" ile gelir). */
class InstallLog(private val sink: ((String) -> Unit)?) {
    fun write(line: String) {
        sink?.invoke(line)
    }
}

/** Kurulumun ilerleyişi. */
enum class InstallStep { CONNECTING, READING, SIGN_IN, CERTIFICATE, SIGNING, INSTALLING, UNINSTALLING, LAUNCHING }

/**
 * sdb `0 was_execute` yanıtının anlamı (Windows SamsungAppLaunch, Mac/iPhone SamsungSdbOpen ile aynı). FAILED: açılamadı;
 * LAUNCHED: kapalıydı, yeni açıldı; RESUMED: zaten çalışıyordu, yalnız öne geldi (sayfa yeniden yüklenmez); UNREACHABLE:
 * sdb'ye bağlanılamadı ya da bağlantı koptu (geliştirici modu kapalı, Host PC IP başka cihaz, TV o an ağda değil).
 */
enum class SdbOpen { FAILED, LAUNCHED, RESUMED, UNREACHABLE }

/**
 * Samsung TV uygulamamızı geliştirici modu açık TV'ye bu telefondan kurar: TV'nin DUID'ini okur, gerekirse
 * Samsung hesabıyla TV'ye özel sertifika alır, paketi imzalar, kurar ve açar. Çağrılar bloklar; IO iş parçacığında çalışır.
 *
 * @param signIn Sertifika yoksa çağrılır; Samsung girişi bitene kadar bloklar (arayüz giriş sayfasını gösterir).
 */
class SamsungInstaller(
    private val host: String,
    private val profilesDirectory: File,
    private val sdbKey: () -> SdbKey,
    private val certificates: SamsungCertificates,
    private val signIn: (() -> SamsungAccount)?,
    progress: (InstallStep) -> Unit = {},
    private val log: InstallLog = InstallLog(null),
    private val port: Int = SdbConnection.PORT,
    private val killSettleMs: Long = KILL_SETTLE_MS,
    private val wideScreen: Boolean = false,
) {
    private val report = progress

    /** Adımların süreleri (ms; testlerde kısaltılır); verilmezse [TvStall.limitFor]. */
    var stallLimits: (String) -> Long? = { TvStall.limitFor(it) }

    /** Sürmekte olan denemenin bekçisi. */
    private var stall: TvStall? = null

    /** Bu çağrıda paket kuruldu mu (ikinci deneme güncel bulsa da "kuruldu" sayılır). */
    private var installCompleted = false

    @Volatile private var cancelled = false
    @Volatile private var current: SdbConnection? = null

    /** Kullanıcı vazgeçti: TV bağlantısı kapanır, süren kurulum [SamsungInstallError.CANCELLED] ile biter. */
    fun cancel() {
        cancelled = true
        current?.close()
    }

    private fun checkCancelled() {
        if (cancelled) throw SamsungInstallException(SamsungInstallError.CANCELLED)
    }

    /** Yeni adım: bekçinin süresi baştan başlar, arayüz adımı yazar. */
    private fun step(step: InstallStep) {
        checkCancelled()
        stall?.enter(step)
        report(step)
    }

    companion object {
        const val APP_ID = "CGTransTV1.Receiver"
        const val PACKAGE_ID = "CGTransTV1"

        /** Desteklenen en eski Tizen: 2.4 (2016, deneysel; #71 e göre elle kurulumu çalışıyor). 2.3 ve eskisi reddedilir. */
        const val MINIMUM_TIZEN = "2.4"

        /** Bu sürüme kadar (dahil) TV, kurulumdan önce dağıtıcının cihaz profilini (device-profile.xml) ister. */
        const val DEVICE_PROFILE_UP_TO = "4.0"

        /** `0 was_execute` yanıtı uygulamanın yeni açıldığını söylüyor mu ("app_id[…] launched"; Windows/Mac/iPhone ile aynı). */
        fun sdbLaunched(reply: String): Boolean = sdbOpen(reply) == SdbOpen.LAUNCHED

        /**
         * `0 was_execute` yanıtı: "app_id[…] launched" yeni açıldı; "app_id[…] resumed" zaten çalışıyordu, yalnız öne geldi
         * (sayfa yeniden yüklenmez; #1248). Windows SamsungTvInstaller.LaunchResult, Mac/iPhone SamsungLauncher.sdbOpen ile aynı.
         */
        fun sdbOpen(reply: String): SdbOpen = when {
            reply.contains("fail", ignoreCase = true) -> SdbOpen.FAILED
            reply.contains("] launched") -> SdbOpen.LAUNCHED
            reply.contains("] resumed") -> SdbOpen.RESUMED
            else -> SdbOpen.FAILED
        }

        /** Kapatma ile yeniden açma arasındaki bekleme (TV süreci bırakabilsin). */
        const val KILL_SETTLE_MS = 1_500L

        /** Çalışan uygulamayı kapatma komutları: önce uygulama kimliği, sonra paket kimliği (TV yazılımına göre biri tutar). */
        val KILL_COMMANDS = listOf("0 was_kill $APP_ID", "0 was_kill $PACKAGE_ID")

        /**
         * sdb ile açar (Windows OpenWithAsync, Mac/iPhone SamsungLauncher.openOverSdb ile aynı sıra). [restart]: önce
         * `was_kill`, [pause] kadar beklenip `was_execute`; TV hâlâ "resumed" derse paket kimliğiyle bir kez daha.
         */
        internal fun openOverSdb(restart: Boolean, shell: (String) -> String, pause: () -> Unit, log: (String) -> Unit): SdbOpen {
            fun execute(): SdbOpen {
                val reply = shell("0 was_execute $APP_ID")
                log("Uygulama açılıyor: ${reply.trim()}")
                return sdbOpen(reply)
            }
            if (!restart) return execute()
            var result = SdbOpen.FAILED
            for (kill in KILL_COMMANDS) {
                val reply = try { shell(kill) } catch (error: IOException) { error.message ?: "" }
                log("Uygulama kapatılıyor ($kill): ${reply.trim()}")
                pause()
                result = execute()
                if (result != SdbOpen.RESUMED) return result
            }
            return result
        }

        fun isTooOld(platform: String) =platform.isNotEmpty() && SamsungDiagnostics.isNewer(MINIMUM_TIZEN, platform)

        fun needsDeviceProfile(platform: String) =
            platform.isNotEmpty() && !isTooOld(platform) && !SamsungDiagnostics.isNewer(platform, DEVICE_PROFILE_UP_TO)

        /** Tizen 2.x'te cihaz profilinin konduğu klasör (Tizen Studio ve Apps2Samsung ile aynı). */
        const val LEGACY_DEVICE_PROFILE_DIRECTORY = "/home/developer"

        /**
         * Cihaz profilinin TV'deki yolu: Tizen 3.0–4.0'da `sdk_toolpath`, Tizen 2.x'te (2016) `/home/developer`. 2.4 TV
         * profili yalnız orada arar; #71'de çalışan kurulum (Apps2Samsung) oraya gönderiyordu, profili `/opt/usr/apps/tmp`'ye
         * gönderen her 2.4 kurulumu `install failed[118]` verdi (#890). Windows/Mac ve iPhone ile aynı.
         */
        fun deviceProfileRemotePath(platform: String, toolPath: String) =
            (if (LegacyTizenPackage.applies(platform)) LEGACY_DEVICE_PROFILE_DIRECTORY else toolPath) + "/device-profile.xml"

        private val duidPattern = Regex("""^[A-Za-z0-9_\-+=/]{8,}$""")
        fun isDuid(text: String) = duidPattern.matches(text)

        internal fun safeName(duid: String) = duid.replace(Regex("""[^A-Za-z0-9_\-]"""), "_")

        /**
         * Kurar; TV başka sertifikayla kurulmuş eski kopya ya da paket kimliği yüzünden reddederse eski kopyayı kaldırıp
         * bir kez daha dener. Sonuç yine başarısızsa TV'nin söylediği sebeple [SamsungInstallException] atar.
         *
         * @param alternative İki deneme de sebepsiz (yalın `[118]`) başarısız olursa çağrılır: başka biçimde hazırlanmış
         * paketi sıraya koyup adını döner (yoksa null); o paketle üçüncü kez denenir.
         * @param keepExisting TV'deki kopyaya dokunulmaz (`vd_appuninstall` yok): kullanıcı kaldırmayı onaylamadıysa sonuç
         * [SamsungInstallError.OLD_COPY] olur. Bilgisayardan kurulmuş, çalışan kopya sorulmadan silinmesin. Sebepsiz
         * `[118]`'de [alternative] yine bir kez denenir.
         */
        /** Takılma ya da bağlantı kopması: yeni bağlantıyla bir kez daha denenir. */
        fun isRetryable(error: Exception): Boolean = when (error) {
            is TvStepTimeoutException -> true
            is SamsungInstallException -> error.error == SamsungInstallError.CONNECTION_LOST
            is IOException -> true
            else -> false
        }

        /**
         * Güncellemeden önce TV'de çalışan uygulamamız kapatılır (`was_kill`, uygulama ve paket kimliğiyle; bekçinin kapat-aç'ıyla
         * aynı komutlar): kurulum açık sayfanın altından paketi değiştirmesin, sonra açılan uygulama yeni sürümü temiz yüklesin.
         * Kapatılamazsa (uygulama zaten kapalı, eski TV komutu tanımıyor) kurulum yine sürer. Windows/Mac ve iPhone ile aynı.
         */
        fun closeOverSdb(shell: (String) -> String, pause: () -> Unit, log: (String) -> Unit) {
            for (kill in KILL_COMMANDS) {
                val reply = try { shell(kill) } catch (error: IOException) { error.message ?: "" }
                log("Güncellemeden önce eski uygulama kapatılıyor ($kill): ${reply.trim()}")
            }
            pause()
        }

        fun installWithRecovery(tv: SamsungTvShell, progress: (InstallStep) -> Unit, log: InstallLog, alternative: (() -> String?)? = null,
                                keepExisting: Boolean = false) {
            val output = tv.install()
            log.write("vd_appinstall çıktısı:\n${output.trim()}")
            val problem = SamsungDiagnostics.classify(output)
            if (problem == InstallProblem.NONE) return
            log.write("Kurulum başarısız: $problem")
            if (keepExisting && SamsungDiagnostics.removingOldCopyMayHelp(problem)) {
                log.write("TV yeni paketi kabul etmedi; eski kopya onaysız kaldırılmıyor.")
                val kept = if (problem == InstallProblem.OTHER) alternative?.invoke() else null
                if (kept != null) {
                    val second = tv.install()
                    log.write("İkinci deneme ($kept) vd_appinstall çıktısı:\n${second.trim()}")
                    val secondProblem = SamsungDiagnostics.classify(second)
                    if (secondProblem == InstallProblem.NONE) return
                    throw SamsungInstallException(SamsungInstallError.OLD_COPY, SamsungDiagnostics.summary(second))
                }
                throw SamsungInstallException(SamsungInstallError.OLD_COPY, SamsungDiagnostics.summary(output))
            }
            if (!SamsungDiagnostics.removingOldCopyMayHelp(problem))
                throw SamsungInstallException(SamsungDiagnostics.toError(problem), SamsungDiagnostics.summary(output))
            progress(InstallStep.UNINSTALLING)
            fun remove(): String {
                val removal = StringBuilder()
                for (id in listOf(PACKAGE_ID, APP_ID)) {
                    try {
                        removal.append("$id: ${tv.shell("0 vd_appuninstall $id").trim()}\n")
                    } catch (error: IOException) {
                        removal.append("$id: ${error.message}\n")
                    }
                }
                return removal.toString().trim()
            }
            log.write("Eski kopya kaldırıldı mı:\n${remove()}")
            val retry = tv.install()
            log.write("İkinci deneme vd_appinstall çıktısı:\n${retry.trim()}")
            val retryProblem = SamsungDiagnostics.classify(retry)
            if (retryProblem == InstallProblem.NONE) return
            // TV iki kez de sebep söylemediyse (yalın [118]) ve başka biçimde hazırlanabilen paket varsa onunla bir kez daha.
            val label = if (problem == InstallProblem.OTHER && retryProblem == InstallProblem.OTHER) alternative?.invoke() else null
            if (label != null) {
                log.write("Eski kopya kaldırıldı mı:\n${remove()}")
                val last = tv.install()
                log.write("Üçüncü deneme ($label) vd_appinstall çıktısı:\n${last.trim()}")
                val lastProblem = SamsungDiagnostics.classify(last)
                if (lastProblem == InstallProblem.NONE) return
                throw SamsungInstallException(SamsungDiagnostics.toError(lastProblem), SamsungDiagnostics.summary(last))
            }
            throw SamsungInstallException(SamsungDiagnostics.toError(retryProblem), SamsungDiagnostics.summary(retry))
        }
    }

    data class Result(val version: String, val installed: Boolean)

    /** Bu TV için kayıtlı geçerli sertifika var mı (giriş gerekmeden kurulabilir mi)? */
    fun profileFor(duid: String) = SigningProfile(File(profilesDirectory, safeName(duid)))

    /**
     * TV'deki sürüme bakar; yoksa ya da [version]'dan eskiyse imzalayıp kurar, sonra uygulamayı açar.
     * @param wgt İmzasız paket (uygulamayla gelir).
     * @param replace TV yeni paketi eski kopyanın üstüne kabul etmezse eski kopya (ya da bizim kimliğimizi kullanan başka bir
     * uygulama) kaldırılıp kurulsun mu (yalnız kullanıcı onayıyla).
     */
    fun ensureInstalled(wgt: () -> ByteArray, version: String?, replace: Boolean = false): Result {
        log.write("--- Samsung kurulumu (telefon) başlıyor: TV $host, paket $version")
        installCompleted = false
        try {
            // Her adımın süre sınırı var (TvStall); takılırsa ya da bağlantı koparsa yeni bağlantıyla bir kez daha denenir.
            val found = TvStall.retryOnce(log::write, { !cancelled && isRetryable(it) }) {
                val watch = TvStall(stallLimits)
                stall = watch
                try { watch.run { installCore(wgt, version, replace) } } finally { stall = null }
            }
            val result = Result(found.version, found.installed || installCompleted)
            log.write(if (result.installed) "Kurulum tamam." else "TV'de ${result.version} sürümü var; kurulum gerekmedi.")
            return result
        } catch (error: Exception) {
            if (cancelled) throw SamsungInstallException(SamsungInstallError.CANCELLED)
            throw reported(error)
        }
    }

    /** Hatayı günlüğe yazar ve arayüzün bildiği türe çevirir. */
    private fun reported(failure: Exception): Exception {
        try {
            throw failure
        } catch (error: TvStepTimeoutException) {
            log.write("HATA ${SamsungInstallError.CONNECTION_LOST}: ${error.gaveUp}")
            return SamsungInstallException(SamsungInstallError.CONNECTION_LOST, error.gaveUp)
        } catch (error: SamsungInstallException) {
            log.write("HATA ${error.error}: ${error.detail}")
            return error
        } catch (error: IOException) {
            // Adımların arasında TV bağlantıyı kapattı ya da yanıt vermedi: genel "kurulamadı"ya düşmesin.
            log.write("Bağlantı koptu: $error")
            return SamsungInstallException(SamsungInstallError.CONNECTION_LOST, error.message ?: error.javaClass.simpleName)
        } catch (error: Exception) {
            log.write("Beklenmeyen hata: $error")
            return error
        }
    }

    /**
     * Kurulu TV uygulamasını geliştirici bağlantısıyla (sdb, `was_execute`) açar; arka plandaysa öne getirir. sdb izin
     * sormaz, TV'de bildirim çıkarmaz. [restart]: önce `was_kill` ile kapatılır, sonra açılır (sayfa temiz yüklenir).
     */
    fun openApp(restart: Boolean = false): SdbOpen = try {
        connect(quick = true).use { device ->
            openOverSdb(restart, shell = { device.shell(it) }, pause = { Thread.sleep(killSettleMs) }, log = log::write)
        }
    } catch (error: Exception) {
        log.write("Uygulama açılamadı: ${error.message}")
        SdbOpen.UNREACHABLE
    }

    private fun installCore(wgt: () -> ByteArray, version: String?, replace: Boolean): Result {
        step(InstallStep.CONNECTING)
        connect().use { device ->
            current = device
            checkCancelled()
            // Takılınca bağlantı kapatılır: bekleyen okuma hatayla döner (soketin 120 sn'lik süresi beklenmez).
            stall?.onStall { device.close() }
            step(InstallStep.READING)
            val capabilities = device.capability()
            val platform = capabilities["platform_version"]?.trim() ?: ""
            val toolPath = capabilities["sdk_toolpath"]?.trim()?.takeIf { it.isNotEmpty() } ?: "/opt/usr/apps/tmp"
            log.write("TV: Tizen ${platform.ifEmpty { "?" }}, sdk_toolpath $toolPath")
            if (isTooOld(platform)) throw SamsungInstallException(SamsungInstallError.TOO_OLD, "Tizen $platform")
            if (platform.isNotEmpty() && SamsungDiagnostics.isNewer("5.0", platform)) log.write("Tizen $platform: 2016–2018 TV si, destek deneysel.")

            var onTv = readInstalledVersion(device)
            if (lastForeign) {
                // Bizim kimliğimizle başka bir uygulama: yalnız kullanıcı onaylarsa kaldırılır.
                if (!replace) throw SamsungInstallException(SamsungInstallError.FOREIGN_APP, "TV'deki uygulamanın adı bizimki değil")
                step(InstallStep.UNINSTALLING)
                for (id in listOf(PACKAGE_ID, APP_ID)) {
                    val reply = try { device.shell("0 vd_appuninstall $id").trim() } catch (error: IOException) { error.message ?: "" }
                    log.write("Diğer uygulama kaldırılıyor (kullanıcı onayladı) $id: $reply")
                }
                onTv = null
            }
            if (version != null && onTv != null && !SamsungDiagnostics.isNewer(version, onTv)) {
                launch(device)
                return Result(onTv, false)
            }
            log.write(if (onTv == null) "TV'de uygulamamız görünmüyor; kuruluyor." else "TV'de $onTv var, ${version ?: "yeni sürüm"} kuruluyor.")

            val duid = readDuid(device)
            log.write("DUID okundu (${duid.length} karakter).")
            var profile = profileFor(duid)
            log.write("Kayıtlı sertifika: ${profile.describe(Date(), duid)}")
            if (!profile.isValid() || !profile.isFor(duid)) {
                val login = signIn ?: throw SamsungInstallException(SamsungInstallError.LOGIN_FAILED, "giriş gerekiyor")
                step(InstallStep.SIGN_IN)
                log.write("Samsung hesabıyla giriş bekleniyor.")
                val account = login()
                log.write("Samsung girişi tamam; sertifika isteniyor.")
                step(InstallStep.CERTIFICATE)
                profile = certificates.create(duid, account, profile)
                log.write("Yeni sertifika: ${profile.describe(Date(), duid)}")
            }

            if (needsDeviceProfile(platform)) pushDeviceProfile(device, profile, platform, toolPath)

            step(InstallStep.SIGNING)
            val key = profile.privateKey()
            // Tizen 2.x (2016): #71'de çalışan paket: o config.xml ve SHA-512 imza (Apps2Samsung'un TizenSdb'si, #890);
            // TV yine yalın [118] derse SHA-256 imzalı yalın paket (#638).
            val legacy = LegacyTizenPackage.applies(platform)
            fun sign(unsigned: ByteArray, digest: WgtSigner.Digest = WgtSigner.Digest.SHA512) = WgtSigner.sign(unsigned,
                WgtSigner.Signer(key, SamsungCertificates.chain(profile.author())),
                WgtSigner.Signer(key, SamsungCertificates.chain(profile.distributor())), digest)
            val original = wgt()
            val signed = if (legacy) {
                sign(LegacyTizenPackage.adapt(original)).also {
                    log.write("Tizen $platform: imza SHA-512 ile üretildi (#71'de çalışan paketle aynı).")
                }
            } else {
                // Yalnız 21:9 / 32:9 Samsung monitörde paket geniş yüzeyle hazırlanır.
                if (wideScreen) log.write("Ultra geniş monitör: paket geniş yüzeyle hazırlanıyor.")
                sign(if (wideScreen) WideScreenPackage.adapt(original) else original)
            }
            log.write("Paket imzalandı (${signed.size} bayt).")
            if (onTv != null) {
                stall?.enter("closing")
                closeOverSdb(shell = { device.shell(it) }, pause = { Thread.sleep(killSettleMs) }, log = log::write)
            }
            step(InstallStep.INSTALLING)
            try {
                val shell = SdbShell(device, signed, toolPath)
                var lean = false
                val alternative: (() -> String?)? = if (!legacy) null else {
                    {
                        shell.signed = sign(LegacyTizenPackage.adapt(original, lean = true), WgtSigner.Digest.SHA256)
                        lean = true
                        log.write("Tizen $platform: yalın paket hazırlandı (${LegacyTizenPackage.LEAN_REMOVED} çıkarıldı), imza SHA-256.")
                        "yalın paket"
                    }
                }
                installWithRecovery(shell, ::step, log, alternative, keepExisting = !replace)
                installCompleted = true
                if (legacy) log.write("Tizen $platform: ${if (lean) "yalın paket SHA-256" else "tam paket SHA-512"} imzayla kuruldu.")
            } catch (error: SamsungInstallException) {
                if (error.error == SamsungInstallError.CERTIFICATE_REJECTED) {
                    // TV bu sertifikayı kabul etmiyor; bir sonraki denemede Samsung'dan yenisi istensin.
                    profile.discard()
                    log.write("Kayıtlı sertifika bırakıldı; bir sonraki denemede yenisi alınacak.")
                }
                if (!legacy || onTv == null || replace) throw error
                // Tizen 2.x: TV'deki kopya (ör. Tizen Studio ile elle kurulmuş) yerinde; yeni paket kurulamadı diye
                // çalışan uygulama "kurulamadı" gösterilmez, o açılır (#638).
                log.write("Tizen $platform: yeni paket kurulamadı (${error.error}); TV'deki $onTv korunuyor ve açılıyor.")
                launch(device)
                return Result(onTv, false)
            }
            val after = readInstalledVersion(device)
            if (version != null && after != null && SamsungDiagnostics.isNewer(version, after))
                throw SamsungInstallException(SamsungInstallError.INSTALL_FAILED,
                    "TV kurulumu bitirdi ama TV'de hâlâ $after sürümü var ($version kurulmalıydı)")
            launch(device)
            return Result(after ?: version ?: "", true)
        }
    }

    /** Son `vd_applist`'te bizim kimliğimizle başka bir uygulama (adı bizimki değil) kurulu muydu. */
    private var lastForeign = false

    private fun readInstalledVersion(device: SdbConnection): String? = try {
        lastForeign = false
        val listing = device.shell("0 vd_applist")
        lastForeign = SamsungDiagnostics.isForeignApp(listing)
        SamsungDiagnostics.installedVersion(listing).also {
            log.write("vd_applist: ${if (it == null) "uygulama yok" else if (lastForeign) "bizim kimliğimizle başka bir uygulama ($it)" else "uygulama $it"} (${listing.length} karakter)")
        }
    } catch (error: IOException) {
        log.write("vd_applist okunamadı: ${error.message}")
        null
    }

    /**
     * Uygulamayı açar; açılmasa da kurulum başarılıdır. TV "resumed" derse eski sayfa hâlâ çalışıyordur (yeni sürüm
     * yüklenmedi, akışa bağlanmıyor; #1248): uygulama kapatılıp yeniden açılır (Windows, Mac ve iPhone ile aynı).
     */
    private fun launch(device: SdbConnection) {
        step(InstallStep.LAUNCHING)
        try {
            val shell: (String) -> String = { device.shell(it) }
            val pause = { Thread.sleep(killSettleMs) }
            if (openOverSdb(false, shell, pause, log::write) != SdbOpen.RESUMED) return
            log.write("Uygulama zaten çalışıyordu (eski sayfa); kapatılıp yeniden açılıyor")
            openOverSdb(true, shell, pause, log::write)
        } catch (error: IOException) {
            log.write("Uygulama açılamadı (kurulum yine tamam): ${error.message}")
        }
    }

    /**
     * Tizen 2.4–4.0: sertifika alınırken saklanan cihaz profili TV'ye gönderilir ([deviceProfileRemotePath]); Tizen 2.x'te
     * `/home/developer`'a gönderilemezse `sdk_toolpath` denenir.
     */
    private fun pushDeviceProfile(device: SdbConnection, profile: SigningProfile, platform: String, toolPath: String) {
        if (!profile.deviceProfileFile.exists()) {
            log.write("Cihaz profili (device-profile.xml) yok; gönderilmeden kuruluyor.")
            return
        }
        val remote = deviceProfileRemotePath(platform, toolPath)
        val fallback = "$toolPath/device-profile.xml"
        for (target in if (remote == fallback) listOf(remote) else listOf(remote, fallback)) {
            try {
                device.push(profile.deviceProfileFile.readBytes(), target)
                log.write("Cihaz profili gönderildi: $target")
                return
            } catch (error: IOException) {
                log.write("Cihaz profili gönderilemedi ($target): ${error.message}")
            }
        }
    }

    private fun connect(quick: Boolean = false): SdbConnection = try {
        SdbConnection.connect(host, sdbKey(), port, quick = quick).also { log.write("sdb bağlantısı kuruldu ($host:$port).") }
    } catch (error: IOException) {
        throw SamsungInstallException(SamsungInstallError.UNREACHABLE, "sdb $host:$port: ${error.message}")
    }

    private fun readDuid(device: SdbConnection): String {
        // Yavaş TV'lerde ilk yanıt boş gelebiliyor; birkaç kez dene.
        var last = ""
        repeat(3) {
            last = device.shell("0 getduid")
            val duid = last.split('\n')[0].trim()
            if (isDuid(duid)) return duid
            Thread.sleep(500)
        }
        throw SamsungInstallException(SamsungInstallError.UNREACHABLE,
            "TV kimliği (DUID) okunamadı; TV'nin yanıtı: ${last.trim().ifEmpty { "boş" }}")
    }

    /** Gerçek TV: paket `sdk_toolpath`'e gönderilir ve `vd_appinstall` ile kurulur. */
    private class SdbShell(private val device: SdbConnection, var signed: ByteArray, private val toolPath: String) : SamsungTvShell {
        private val remote = "$toolPath/cgt-%08x.wgt".format(SecureRandom().nextInt())

        /** TizenSdb'deki gibi hata da çıktıya yazılır; tanı çıktıdan yapılır. */
        override fun install(): String {
            val output = StringBuilder()
            try {
                device.push(signed, remote)
                output.append("Push complete.\n")
                output.append(device.shell("0 vd_appinstall $APP_ID $remote"))
            } catch (error: Exception) {
                // Bağlantı koptuysa sebep eski kopya değildir: kaldırma önerilmez, yeni bağlantıyla bir kez daha denenir.
                val lost = error is EOFException || error is SocketException || error is SocketTimeoutException
                output.append("\ninstall failed: ${if (lost) "transport connection lost: " else ""}${error.javaClass.simpleName}: ${error.message}\n")
            }
            return output.toString()
        }

        override fun shell(command: String) = device.shell(command)
    }
}
