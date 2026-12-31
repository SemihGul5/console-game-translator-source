package com.abrebostudio.consolegametranslator

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Native dialogs and notifications follow the saved interface language. */
internal object AppUiLanguage {
    const val preferenceKey = "app_language"
    val preferences = setOf("system", "tr", "en", "ar", "th", "hu", "fa", "vi", "id", "cs", "uk")

    fun preference(context: Context): String =
        context.getSharedPreferences("personalization_settings", Context.MODE_PRIVATE)
            .getString(preferenceKey, "system")?.takeIf { it in preferences } ?: "system"

    private fun code(context: Context): String {
        val saved = preference(context)
        if (saved != "system") return saved
        return when (val language = context.resources.configuration.locales[0].language) {
            "in" -> "id" // Android's older code for Indonesian.
            in preferences -> language
            else -> "en"
        }
    }

    fun text(context: Context, source: String): String =
        when (code(context)) {
            "tr" -> source
            "ar" -> arabic[source] ?: source
            "th" -> thai[source] ?: source
            "hu" -> hungarian[source] ?: source
            "fa" -> persian[source] ?: source
            "vi" -> vietnamese[source] ?: source
            "id" -> indonesian[source] ?: source
            "cs" -> czech[source] ?: source
            "uk" -> ukrainian[source] ?: source
            else -> english[source] ?: source
        }

    fun localizedContext(context: Context): Context {
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(code(context)))
        return context.createConfigurationContext(configuration)
    }

    private val persian = mapOf(
        "Uygulama güncellemesi" to "به‌روزرسانی برنامه",
        "Uygulama güncellendi" to "برنامه به‌روزرسانی شد",
        "Oyuna dönmek için dokun." to "برای بازگشت به بازی لمس کنید.",
        "Sony'nin giriş sayfası açılıyor…" to "صفحه ورود Sony در حال باز شدن است…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to "صفحه ورود Sony باز نشد. اینترنت خود را بررسی کنید و دوباره تلاش کنید یا روی «باز کردن در مرورگر» بزنید.",
        "Samsung girişi" to "ورود به Samsung",
        "Tarayıcıda aç" to "باز کردن در مرورگر",
        "Tekrar dene" to "تلاش دوباره",
        "Samsung'un giriş sayfası açılıyor…" to "صفحه ورود Samsung در حال باز شدن است…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to "صفحه ورود Samsung باز نشد. دوباره تلاش کنید یا روی «باز کردن در مرورگر» بزنید؛ پس از ورود به برنامه برگردید، نصب خودکار ادامه می‌یابد.",
        "Yeni oyunlar" to "بازی‌های جدید",
        "Ücretsiz deneme" to "دوره آزمایشی رایگان",
        "Ücretsiz denemen bitiyor" to "دوره آزمایشی رایگان شما رو به پایان است",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to "{0} دقیقه باقی مانده است. برای دیدن طرح‌ها ضربه بزنید.",
        "Ücretsiz denemen sona erdi" to "دوره آزمایشی رایگان شما تمام شد",
        "Çeviriye devam etmek için dokun ve bir paket seç." to "ضربه بزنید و برای ادامه ترجمه یک طرح انتخاب کنید.",
        "Güvenli bağlantı" to "اتصال امن",
        "İptal" to "لغو",
        "Ekran kapalıyken çeviri" to "ترجمه با صفحه خاموش",
        "Şimdi değil" to "اکنون نه",
        "Ayarları aç" to "باز کردن تنظیمات",
        "Durdur" to "توقف",
        "Çeviri durumu" to "وضعیت ترجمه",
        "Remote Play altyazı çevirisi" to "ترجمه زیرنویس Remote Play",
        "Remote Play karesi bekleniyor" to "در انتظار تصویر Remote Play",
        "Remote Play oturumu" to "جلسه Remote Play",
        "Remote Play bağlı" to "Remote Play متصل است",
        "Çeviri hazırlanıyor" to "در حال آماده‌سازی ترجمه",
        "Çeviri beklemede" to "ترجمه در انتظار است",
        "Çeviri çalışıyor" to "ترجمه در حال اجراست",
        "Menüye dönmek için dokun." to "برای بازگشت به منو ضربه بزنید.",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to
            "در انتظار اولین فریم تصویر. اعلان فعال می‌ماند.",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to
            "فریم تصویر جدیدی نیست. وقتی تصویر برگردد، ترجمه ادامه می‌یابد.",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to
            "PS5 در پس‌زمینه متصل می‌ماند. برای بازگشت به منو ضربه بزنید.",
    )

    private val hungarian = mapOf(
        "Uygulama güncellemesi" to "Alkalmazásfrissítés",
        "Uygulama güncellendi" to "Az alkalmazás frissült",
        "Oyuna dönmek için dokun." to "Koppints, hogy visszatérj a játékhoz.",
        "Sony'nin giriş sayfası açılıyor…" to "A Sony bejelentkezési oldala megnyílik…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to "A Sony bejelentkezési oldala nem nyílt meg. Ellenőrizd az internetet, és próbáld újra, vagy koppints a Megnyitás böngészőben gombra.",
        "Samsung girişi" to "Samsung-bejelentkezés",
        "Tarayıcıda aç" to "Megnyitás böngészőben",
        "Tekrar dene" to "Újra",
        "Samsung'un giriş sayfası açılıyor…" to "A Samsung bejelentkezési oldala megnyílik…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to "A Samsung bejelentkezési oldala nem nyílt meg. Próbáld újra, vagy koppints a Megnyitás böngészőben gombra; bejelentkezés után térj vissza az alkalmazásba, a telepítés magától folytatódik.",
        "Yeni oyunlar" to "Új játékok",
        "Ücretsiz deneme" to "Ingyenes próba",
        "Ücretsiz denemen bitiyor" to "Hamarosan lejár az ingyenes próba",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to "Még {0} perc. Koppints a csomagok megtekintéséhez.",
        "Ücretsiz denemen sona erdi" to "Az ingyenes próba lejárt",
        "Çeviriye devam etmek için dokun ve bir paket seç." to "Koppints, és válassz csomagot a fordítás folytatásához.",
        "Güvenli bağlantı" to "Biztonságos kapcsolat",
        "İptal" to "Mégse",
        "Ekran kapalıyken çeviri" to "Fordítás kikapcsolt képernyővel",
        "Şimdi değil" to "Most nem",
        "Ayarları aç" to "Beállítások megnyitása",
        "Durdur" to "Leállítás",
        "Çeviri durumu" to "Fordítás állapota",
        "Remote Play altyazı çevirisi" to "Remote Play feliratfordítás",
        "Remote Play karesi bekleniyor" to "Várakozás a Remote Play képére",
        "Remote Play oturumu" to "Remote Play munkamenet",
        "Remote Play bağlı" to "A Remote Play csatlakoztatva",
        "Çeviri hazırlanıyor" to "Fordítás előkészítése",
        "Çeviri beklemede" to "A fordítás várakozik",
        "Çeviri çalışıyor" to "A fordítás fut",
        "Menüye dönmek için dokun." to "Koppints a menühöz való visszatéréshez.",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to "Az első videóképkocka még nem érkezett meg. Az értesítés aktív marad.",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to "Nincsenek új videóképkockák. A fordítás folytatódik, amint visszatér a kép.",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to "A PS5 a háttérben csatlakoztatva marad. Koppints a menühöz való visszatéréshez.",
    )

    private val thai = mapOf(
        "Uygulama güncellemesi" to "การอัปเดตแอป",
        "Uygulama güncellendi" to "อัปเดตแอปแล้ว",
        "Oyuna dönmek için dokun." to "แตะเพื่อกลับไปที่เกม",
        "Sony'nin giriş sayfası açılıyor…" to "กำลังเปิดหน้าลงชื่อเข้าใช้ของ Sony…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to "เปิดหน้าลงชื่อเข้าใช้ของ Sony ไม่ได้ ตรวจสอบอินเทอร์เน็ตแล้วลองอีกครั้ง หรือแตะเปิดในเบราว์เซอร์",
        "Samsung girişi" to "ลงชื่อเข้าใช้ Samsung",
        "Tarayıcıda aç" to "เปิดในเบราว์เซอร์",
        "Tekrar dene" to "ลองอีกครั้ง",
        "Samsung'un giriş sayfası açılıyor…" to "กำลังเปิดหน้าลงชื่อเข้าใช้ของ Samsung…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to "เปิดหน้าลงชื่อเข้าใช้ของ Samsung ไม่ได้ ลองอีกครั้งหรือแตะ “เปิดในเบราว์เซอร์” เมื่อลงชื่อเข้าใช้เสร็จให้กลับมาที่แอป การติดตั้งจะดำเนินต่อเอง",
        "Yeni oyunlar" to "เกมใหม่",
        "Ücretsiz deneme" to "ทดลองใช้ฟรี",
        "Ücretsiz denemen bitiyor" to "ช่วงทดลองใช้ฟรีใกล้หมดแล้ว",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to "เหลืออีก {0} นาที แตะเพื่อดูแพ็กเกจ",
        "Ücretsiz denemen sona erdi" to "ช่วงทดลองใช้ฟรีสิ้นสุดแล้ว",
        "Çeviriye devam etmek için dokun ve bir paket seç." to "แตะแล้วเลือกแพ็กเกจเพื่อแปลต่อ",
        "Güvenli bağlantı" to "การเชื่อมต่อที่ปลอดภัย",
        "İptal" to "ยกเลิก",
        "Ekran kapalıyken çeviri" to "แปลขณะปิดหน้าจอ",
        "Şimdi değil" to "ไว้ภายหลัง",
        "Ayarları aç" to "เปิดการตั้งค่า",
        "Durdur" to "หยุด",
        "Çeviri durumu" to "สถานะการแปล",
        "Remote Play altyazı çevirisi" to "การแปลคำบรรยาย Remote Play",
        "Remote Play karesi bekleniyor" to "กำลังรอภาพ Remote Play",
        "Remote Play oturumu" to "เซสชัน Remote Play",
        "Remote Play bağlı" to "เชื่อมต่อ Remote Play แล้ว",
        "Çeviri hazırlanıyor" to "กำลังเตรียมการแปล",
        "Çeviri beklemede" to "การแปลกำลังรอ",
        "Çeviri çalışıyor" to "กำลังแปล",
        "Menüye dönmek için dokun." to "แตะเพื่อกลับไปที่เมนู",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to "ยังไม่ได้รับเฟรมวิดีโอแรก การแจ้งเตือนจะยังคงแสดงอยู่",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to "ไม่มีเฟรมวิดีโอใหม่ จะแปลต่อเมื่อภาพกลับมา",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to "PS5 ยังเชื่อมต่อในเบื้องหลัง แตะเพื่อกลับไปที่เมนู",
    )

    private val arabic = mapOf(
        "Uygulama güncellemesi" to "تحديث التطبيق",
        "Uygulama güncellendi" to "تم تحديث التطبيق",
        "Oyuna dönmek için dokun." to "اضغط للعودة إلى اللعبة.",
        "Sony'nin giriş sayfası açılıyor…" to "جارٍ فتح صفحة تسجيل الدخول إلى Sony…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to "تعذّر فتح صفحة تسجيل الدخول إلى Sony. تحقق من الإنترنت وحاول مجددًا أو اضغط على «فتح في المتصفح».",
        "Samsung girişi" to "تسجيل الدخول إلى Samsung",
        "Tarayıcıda aç" to "فتح في المتصفح",
        "Tekrar dene" to "إعادة المحاولة",
        "Samsung'un giriş sayfası açılıyor…" to "جارٍ فتح صفحة تسجيل الدخول من Samsung…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to "تعذّر فتح صفحة تسجيل الدخول من Samsung. أعد المحاولة أو اضغط على «فتح في المتصفح»؛ بعد تسجيل الدخول عد إلى التطبيق وسيستمر التثبيت تلقائيًا.",
        "Yeni oyunlar" to "ألعاب جديدة",
        "Ücretsiz deneme" to "التجربة المجانية",
        "Ücretsiz denemen bitiyor" to "تجربتك المجانية على وشك الانتهاء",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to "بقي {0} دقيقة. اضغط لعرض الباقات.",
        "Ücretsiz denemen sona erdi" to "انتهت تجربتك المجانية",
        "Çeviriye devam etmek için dokun ve bir paket seç." to "اضغط واختر باقة لمواصلة الترجمة.",
        "Güvenli bağlantı" to "اتصال آمن",
        "İptal" to "إلغاء",
        "Ekran kapalıyken çeviri" to "الترجمة والشاشة مغلقة",
        "Şimdi değil" to "ليس الآن",
        "Ayarları aç" to "فتح الإعدادات",
        "Durdur" to "إيقاف",
        "Çeviri durumu" to "حالة الترجمة",
        "Remote Play altyazı çevirisi" to "ترجمة نصوص Remote Play",
        "Remote Play karesi bekleniyor" to "بانتظار صورة Remote Play",
        "Remote Play oturumu" to "جلسة Remote Play",
        "Remote Play bağlı" to "Remote Play متصل",
        "Çeviri hazırlanıyor" to "جارٍ تجهيز الترجمة",
        "Çeviri beklemede" to "الترجمة قيد الانتظار",
        "Çeviri çalışıyor" to "الترجمة قيد التشغيل",
        "Menüye dönmek için dokun." to "اضغط للعودة إلى القائمة.",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to
            "لم يصل إطار الفيديو الأول بعد. سيبقى الإشعار نشطًا.",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to
            "لا توجد إطارات فيديو جديدة. ستُستأنف الترجمة عند عودة الصورة.",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to
            "اتصال PS5 مستمر في الخلفية. اضغط للعودة إلى القائمة.",
    )

    private val vietnamese = mapOf(
        "Uygulama güncellemesi" to "Cập nhật ứng dụng",
        "Uygulama güncellendi" to "Ứng dụng đã được cập nhật",
        "Oyuna dönmek için dokun." to "Chạm để quay lại trò chơi.",
        "Sony'nin giriş sayfası açılıyor…" to "Đang mở trang đăng nhập của Sony…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to
            "Không mở được trang đăng nhập của Sony. Hãy kiểm tra internet rồi thử lại, hoặc chạm Mở trong trình duyệt.",
        "Samsung girişi" to "Đăng nhập Samsung",
        "Tarayıcıda aç" to "Mở trong trình duyệt",
        "Tekrar dene" to "Thử lại",
        "Samsung'un giriş sayfası açılıyor…" to "Đang mở trang đăng nhập của Samsung…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to
            "Không mở được trang đăng nhập của Samsung. Hãy thử lại hoặc chạm Mở trong trình duyệt; đăng nhập xong hãy quay lại ứng dụng, việc cài đặt sẽ tự tiếp tục.",
        "Yeni oyunlar" to "Game mới",
        "Ücretsiz deneme" to "Dùng thử miễn phí",
        "Ücretsiz denemen bitiyor" to "Sắp hết thời gian dùng thử miễn phí",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to "Còn {0} phút. Chạm để xem các gói.",
        "Ücretsiz denemen sona erdi" to "Đã hết thời gian dùng thử miễn phí",
        "Çeviriye devam etmek için dokun ve bir paket seç." to
            "Chạm và chọn một gói để tiếp tục dịch.",
        "Güvenli bağlantı" to "Kết nối an toàn",
        "İptal" to "Hủy",
        "Ekran kapalıyken çeviri" to "Dịch khi tắt màn hình",
        "Şimdi değil" to "Để sau",
        "Ayarları aç" to "Mở cài đặt",
        "Durdur" to "Dừng",
        "Çeviri durumu" to "Trạng thái dịch",
        "Remote Play altyazı çevirisi" to "Dịch phụ đề Remote Play",
        "Remote Play karesi bekleniyor" to "Đang chờ hình ảnh Remote Play",
        "Remote Play oturumu" to "Phiên Remote Play",
        "Remote Play bağlı" to "Remote Play đã kết nối",
        "Çeviri hazırlanıyor" to "Đang chuẩn bị dịch",
        "Çeviri beklemede" to "Đang chờ dịch",
        "Çeviri çalışıyor" to "Đang dịch",
        "Menüye dönmek için dokun." to "Chạm để quay lại menu.",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to
            "Đang chờ khung hình đầu tiên. Thông báo vẫn được giữ.",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to
            "Không có khung hình mới. Sẽ dịch tiếp khi có hình ảnh.",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to
            "PS5 vẫn kết nối trong nền. Chạm để quay lại menu.",
    )

    private val indonesian = mapOf(
        "Uygulama güncellemesi" to "Pembaruan aplikasi",
        "Uygulama güncellendi" to "Aplikasi telah diperbarui",
        "Oyuna dönmek için dokun." to "Ketuk untuk kembali ke game.",
        "Sony'nin giriş sayfası açılıyor…" to "Membuka halaman masuk Sony…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to
            "Halaman masuk Sony tidak terbuka. Periksa internetmu lalu coba lagi, atau ketuk Buka di browser.",
        "Samsung girişi" to "Login Samsung",
        "Tarayıcıda aç" to "Buka di browser",
        "Tekrar dene" to "Coba lagi",
        "Samsung'un giriş sayfası açılıyor…" to "Membuka halaman masuk Samsung…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to
            "Halaman masuk Samsung tidak terbuka. Coba lagi atau ketuk Buka di browser; setelah masuk, kembali ke aplikasi dan pemasangan berlanjut sendiri.",
        "Yeni oyunlar" to "Game baru",
        "Ücretsiz deneme" to "Uji coba gratis",
        "Ücretsiz denemen bitiyor" to "Uji coba gratismu hampir berakhir",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to
            "Sisa {0} menit. Ketuk untuk melihat paket.",
        "Ücretsiz denemen sona erdi" to "Uji coba gratismu sudah berakhir",
        "Çeviriye devam etmek için dokun ve bir paket seç." to
            "Ketuk dan pilih paket untuk terus menerjemahkan.",
        "Güvenli bağlantı" to "Koneksi aman",
        "İptal" to "Batal",
        "Ekran kapalıyken çeviri" to "Terjemahkan saat layar mati",
        "Şimdi değil" to "Jangan sekarang",
        "Ayarları aç" to "Buka setelan",
        "Durdur" to "Hentikan",
        "Çeviri durumu" to "Status terjemahan",
        "Remote Play altyazı çevirisi" to "Terjemahan subtitle Remote Play",
        "Remote Play karesi bekleniyor" to "Menunggu gambar Remote Play",
        "Remote Play oturumu" to "Sesi Remote Play",
        "Remote Play bağlı" to "Remote Play terhubung",
        "Çeviri hazırlanıyor" to "Menyiapkan terjemahan",
        "Çeviri beklemede" to "Terjemahan menunggu",
        "Çeviri çalışıyor" to "Terjemahan berjalan",
        "Menüye dönmek için dokun." to "Ketuk untuk kembali ke menu.",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to
            "Menunggu frame pertama. Notifikasi tetap aktif.",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to
            "Tidak ada frame baru. Terjemahan berlanjut saat gambar kembali.",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to
            "PS5 tetap terhubung di latar belakang. Ketuk untuk kembali ke menu.",
    )

    private val czech = mapOf(
        "Uygulama güncellemesi" to "Aktualizace aplikace",
        "Uygulama güncellendi" to "Aplikace byla aktualizována",
        "Oyuna dönmek için dokun." to "Klepnutím se vrátíš ke hře.",
        "Sony'nin giriş sayfası açılıyor…" to "Otevírá se přihlašovací stránka Sony…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to
            "Přihlašovací stránku Sony se nepodařilo otevřít. Zkontrolujte internet a zkuste to znovu, nebo klepněte na Otevřít v prohlížeči.",
        "Samsung girişi" to "Přihlášení k Samsungu",
        "Tarayıcıda aç" to "Otevřít v prohlížeči",
        "Tekrar dene" to "Zkusit znovu",
        "Samsung'un giriş sayfası açılıyor…" to "Otevírá se přihlašovací stránka Samsungu…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to
            "Přihlašovací stránku Samsungu se nepodařilo otevřít. Zkuste to znovu, nebo klepněte na Otevřít v prohlížeči; po přihlášení se vraťte do aplikace a instalace bude sama pokračovat.",
        "Yeni oyunlar" to "Nové hry",
        "Ücretsiz deneme" to "Zkušební doba zdarma",
        "Ücretsiz denemen bitiyor" to "Bezplatná zkušební doba brzy skončí",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to
            "Zbývá {0} min. Klepnutím zobrazíte tarify.",
        "Ücretsiz denemen sona erdi" to "Bezplatná zkušební doba skončila",
        "Çeviriye devam etmek için dokun ve bir paket seç." to
            "Chcete-li překládat dál, klepněte a vyberte tarif.",
        "Güvenli bağlantı" to "Zabezpečené připojení",
        "İptal" to "Zrušit",
        "Ekran kapalıyken çeviri" to "Překlad s vypnutou obrazovkou",
        "Şimdi değil" to "Teď ne",
        "Ayarları aç" to "Otevřít nastavení",
        "Durdur" to "Zastavit",
        "Çeviri durumu" to "Stav překladu",
        "Remote Play altyazı çevirisi" to "Překlad titulků Remote Play",
        "Remote Play karesi bekleniyor" to "Čeká se na obraz Remote Play",
        "Remote Play oturumu" to "Relace Remote Play",
        "Remote Play bağlı" to "Remote Play připojeno",
        "Çeviri hazırlanıyor" to "Příprava překladu",
        "Çeviri beklemede" to "Překlad čeká",
        "Çeviri çalışıyor" to "Překlad běží",
        "Menüye dönmek için dokun." to "Klepnutím se vrátíte do nabídky.",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to
            "Čeká se na první snímek obrazu. Oznámení zůstává aktivní.",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to
            "Žádné nové snímky. Překlad bude pokračovat, až se obraz vrátí.",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to
            "PS5 zůstává připojená na pozadí. Klepnutím se vrátíte do nabídky.",
    )

    private val ukrainian = mapOf(
        "Uygulama güncellemesi" to "Оновлення застосунку",
        "Uygulama güncellendi" to "Застосунок оновлено",
        "Oyuna dönmek için dokun." to "Торкніться, щоб повернутися до гри.",
        "Sony'nin giriş sayfası açılıyor…" to "Відкривається сторінка входу Sony…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to
            "Не вдалося відкрити сторінку входу Sony. Перевірте інтернет і спробуйте ще раз або торкніться «Відкрити в браузері».",
        "Samsung girişi" to "Вхід у Samsung",
        "Tarayıcıda aç" to "Відкрити в браузері",
        "Tekrar dene" to "Спробувати ще раз",
        "Samsung'un giriş sayfası açılıyor…" to "Відкривається сторінка входу Samsung…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to
            "Не вдалося відкрити сторінку входу Samsung. Спробуйте ще раз або торкніться «Відкрити в браузері»; після входу поверніться в застосунок, і встановлення продовжиться саме.",
        "Yeni oyunlar" to "Нові ігри",
        "Ücretsiz deneme" to "Безплатний пробний період",
        "Ücretsiz denemen bitiyor" to "Безплатний пробний період закінчується",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to
            "Залишилося {0} хв. Торкніться, щоб переглянути тарифи.",
        "Ücretsiz denemen sona erdi" to "Безплатний пробний період закінчився",
        "Çeviriye devam etmek için dokun ve bir paket seç." to
            "Щоб перекладати далі, торкніться й виберіть тариф.",
        "Güvenli bağlantı" to "Захищене з’єднання",
        "İptal" to "Скасувати",
        "Ekran kapalıyken çeviri" to "Переклад із вимкненим екраном",
        "Şimdi değil" to "Не зараз",
        "Ayarları aç" to "Відкрити налаштування",
        "Durdur" to "Зупинити",
        "Çeviri durumu" to "Стан перекладу",
        "Remote Play altyazı çevirisi" to "Переклад субтитрів Remote Play",
        "Remote Play karesi bekleniyor" to "Очікування зображення Remote Play",
        "Remote Play oturumu" to "Сеанс Remote Play",
        "Remote Play bağlı" to "Remote Play підключено",
        "Çeviri hazırlanıyor" to "Підготовка перекладу",
        "Çeviri beklemede" to "Переклад очікує",
        "Çeviri çalışıyor" to "Переклад триває",
        "Menüye dönmek için dokun." to "Торкніться, щоб повернутися до меню.",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to
            "Очікування першого кадру відео. Сповіщення залишається активним.",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to
            "Нових кадрів немає. Переклад продовжиться, коли повернеться зображення.",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to
            "PS5 залишається підключеною у фоні. Торкніться, щоб повернутися до меню.",
    )

    private val english = mapOf(
        "Uygulama güncellemesi" to "App update",
        "Uygulama güncellendi" to "The app was updated",
        "Oyuna dönmek için dokun." to "Tap to return to your game.",
        "Sony'nin giriş sayfası açılıyor…" to "Opening Sony’s sign-in page…",
        "Sony'nin giriş sayfası açılamadı. İnternetini kontrol edip tekrar dene ya da Tarayıcıda aç'a dokun." to "Sony’s sign-in page didn’t open. Check your internet and try again, or tap Open in browser.",
        "Samsung girişi" to "Samsung sign-in",
        "Tarayıcıda aç" to "Open in browser",
        "Tekrar dene" to "Try again",
        "Samsung'un giriş sayfası açılıyor…" to "Opening Samsung's sign-in page…",
        "Samsung'un giriş sayfası açılamadı. Tekrar dene ya da Tarayıcıda aç'a dokun; giriş bitince uygulamaya dön, kurulum kendiliğinden sürer." to "Samsung's sign-in page didn't open. Try again or tap Open in browser; when you have signed in, come back to the app and the install goes on by itself.",
        "Yeni oyunlar" to "New games",
        "Ücretsiz deneme" to "Free trial",
        "Ücretsiz denemen bitiyor" to "Your free trial is ending",
        "{0} dakika kaldı. Paketlere bakmak için dokun." to "{0} min left. Tap to see the plans.",
        "Ücretsiz denemen sona erdi" to "Your free trial has ended",
        "Çeviriye devam etmek için dokun ve bir paket seç." to "Tap and choose a plan to keep translating.",
        "Güvenli bağlantı" to "Secure connection",
        "İptal" to "Cancel",
        "Ekran kapalıyken çeviri" to "Translate with screen off",
        "Şimdi değil" to "Not now",
        "Ayarları aç" to "Open settings",
        "Durdur" to "Stop",
        "Çeviri durumu" to "Translation status",
        "Remote Play altyazı çevirisi" to "Remote Play subtitle translation",
        "Remote Play karesi bekleniyor" to "Waiting for Remote Play video",
        "Remote Play oturumu" to "Remote Play session",
        "Remote Play bağlı" to "Remote Play connected",
        "Çeviri hazırlanıyor" to "Preparing translation",
        "Çeviri beklemede" to "Translation waiting",
        "Çeviri çalışıyor" to "Translation running",
        "Menüye dönmek için dokun." to "Tap to return to the menu.",
        "İlk video karesi henüz alınmadı. Bildirim açık kalıyor." to
            "Waiting for the first video frame. The notification stays active.",
        "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek." to
            "No new video frames. Translation will resume when video returns.",
        "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun." to
            "PS5 stays connected in the background. Tap to return to the menu.",
    )
}
