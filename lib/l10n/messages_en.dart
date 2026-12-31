import 'messages_tv_en.dart';

// English interface messages, keyed by their Turkish source text.
const englishMessages = <String, String>{
  "Uygulamayı geliştirmemize yardım eder misin?":
      "Will you help us improve the app?",
  "Kullanım istatistiği ve çökme raporu gönderilsin mi? Böylece kurulumun veya çevirinin nerede takıldığını görüp düzeltiriz.":
      "Send usage statistics and crash reports? They show us where setup or translation gets stuck, so we can fix it.",
  "Gönderilir: telefon modeli, kurulum adımları, bağlantının ve çevirinin çalışıp çalışmadığı, seçtiğin oyun ve dil, deneme ve satın alma adımları, hata kayıtları.":
      "Sent: phone model, setup steps, whether the connection and translation work, the game and language you choose, trial and purchase steps, and error records.",
  "Gönderilmez: oyundaki yazılar, çeviriler, adın, e-postan ve konsol hesabın. Reklam için kullanılmaz.":
      "Not sent: text from your games, translations, your name, your email and your console account. Never used for advertising.",
  "İstediğin zaman Ayarlar’dan değiştirebilirsin.":
      "You can change this at any time in Settings.",
  "İzin ver":
      "Allow",
  "İzin verme":
      "Don’t allow",
  "Kullanım istatistiği ve çökme raporu":
      "Usage statistics and crash reports",
  "Adın ve oyundaki yazılar olmadan gönderilir":
      "Sent without your name or any game text",
  'Kişiselleştir': 'Personalize',
  'Uygulama dili Model B’nin hedef dilini otomatik ayarlar.':
      'The app language automatically sets Model B’s target language.',
  'Temizle': 'Clear',
  'Yenile': 'Refresh',
  '1,5× · dengeli': '1.5× · balanced',
  'Bu oyunun çeviri paketi telefonun belleğine sığmadı. Diğer uygulamaları kapatıp tekrar dene.':
      "This game's translation pack did not fit in the phone's memory. Close other apps and try again.",
  'Ücretsiz denemen hazır. Remote Play bağlantısıyla başlar.':
      'Your free trial is ready. It starts when Remote Play connects.',
  'Geliştirmeye katkıda bulun': 'Help improve the app',
  'Geliştiriciye gönder': 'Send to developer',
  'İstersen son çevirilerinden bir dosyayı geliştiriciyle paylaşabilirsin. E-posta için en fazla 5.000 kayıt ve 5 MiB hazırlanır.':
      'You can choose to share a file of recent translations with the developer. Up to 5,000 entries and 5 MiB are prepared for email.',
  'Dosyada yalnızca çeviri kayıtları bulunur; API anahtarların ve uygulama hesabı bilgilerin eklenmez. Paylaştığın kayıtlar uygulamayı geliştirmek için kullanılır.':
      'The file contains only translation records, with no API keys or app account details. Shared records are used to improve the app.',
  '{0} kayıt • {1} MiB\nAlıcı: {2}': '{0} entries • {1} MiB\nTo: {2}',
  'Dosyayı açılan e-postanın ekinden inceleyebilirsin. Gönderimi e-posta uygulamasında sen tamamlarsın.':
      'You can review the attachment in the email draft. You complete sending in your email app.',
  'E-posta taslağını aç': 'Open email draft',
  'E-posta uygulaması seç': 'Choose an email app',
  '{0} - Çeviri kaydı katkısı': '{0} - Translation contribution',
  'Çeviri kayıtlarını uygulamanın geliştirilmesi amacıyla isteğe bağlı olarak paylaşıyorum.\n\nÇeviri dosyası ektedir.':
      'I am voluntarily sharing translation records to help improve the app.\n\nThe translation file is attached.',
  'Paylaşılacak çeviri kaydı yok.':
      'There are no translation records to share.',
  'Gönderimi e-posta uygulamasından tamamlayabilirsin.':
      'You can complete sending in your email app.',
  'E-posta taslağı açılamadı. Önbelleği dışarı aktararak bize gönderebilirsin.':
      'The email draft could not be opened. You can export the cache and send it to us.',
  'E-posta uygulaması bulunamadı. Önbelleği dışarı aktararak abrebostudio@gmail.com adresine gönderebilirsin.':
      'No email app was found. You can export the cache and send it to abrebostudio@gmail.com.',
  'Gelişmiş': 'Advanced',
  'Çeviri önbelleği': 'Translation cache',
  'Saklama sınırları, yedekleme ve temizleme':
      'Retention limits, backup and cleanup',
  'Gemini ve DeepL çevirilerini cihazında sakla; tekrar eden altyazılarda API isteğini azalt.':
      'Keep Gemini and DeepL translations on your device to reduce API requests for repeated subtitles.',
  'Kayıtlı çeviriler': 'Saved translations',
  '{0} çeviri • {1} MiB': '{0} translations • {1} MiB',
  'Her sağlayıcı için saklama sınırları': 'Retention limits per provider',
  'Saklama süresi': 'Retention period',
  'En fazla çeviri': 'Maximum translations',
  'En fazla alan': 'Maximum space',
  '{0} gün': '{0} days',
  '{0} çeviri': '{0} translations',
  '{0} MiB': '{0} MiB',
  'Gün sınırı kayıt tarihinden hesaplanır. Sınırları azaltmak eski kayıtları kaldırabilir; okumak saklama süresini uzatmaz.':
      'Age is measured from the date a translation was saved. Lowering limits can remove older entries; reading an entry does not extend its retention.',
  'Sınırları kaydet': 'Save limits',
  'Varsayılana dön': 'Restore defaults',
  'Yedekle ve geri yükle': 'Backup and restore',
  'Dosya altyazı metinlerini içerir; API anahtarlarını ve hesap bilgilerini içermez. İçeri aktarma mevcut kayıtları birleştirir; ayarlarını değiştirmez. Model A/B oturum önbelleği yedeğe dahil değildir.':
      'The file contains subtitle text, but no API keys or account details. Import merges saved entries without changing your settings. Model A/B session caches are not included.',
  'Dışarı aktar': 'Export',
  'İçeri aktar': 'Import',
  'Önbelleği içeri aktar': 'Import translation cache',
  'Geçerli kayıt: {0}\nSüresi dolmuş veya ileri tarihli: {1}\nDosya içindeki tekrarlar: {2}\n\nMevcut kayıtlarla birleştirilir; aynı çevirinin en yenisi korunur. Seçtiğin saklama sınırları uygulanır.':
      'Valid entries: {0}\nExpired or future-dated: {1}\nDuplicates in the file: {2}\n\nEntries are merged with your cache, keeping the newest version of a translation. Your retention limits still apply.',
  '{0} önbelleği temizlensin mi?': 'Clear the {0} cache?',
  'Kaydedilmiş çeviriler kaldırılır. Aynı metinler için yeniden çeviri isteği gerekebilir.':
      'Saved translations will be removed. Translating the same text again may require another API request.',
  'Önbelleği temizle': 'Clear cache',
  'Önbellek sınırları kaydedildi.': 'Cache limits saved.',
  'Seçilen önbellek temizlendi.': 'Selected cache cleared.',
  'Önbellek dosyası kaydedildi.': 'Cache backup saved.',
  'Önbellek içeri alındı.': 'Cache imported.',
  'Önbellek yönetimi bu platformda kullanılamıyor.':
      'Cache management is unavailable on this platform.',
  'Önbellek bilgileri alınamadı. Tekrar dene.':
      'Cache information could not be loaded. Try again.',
  'Önbelleği değiştirmeden önce çeviriyi durdur.':
      'Stop translation before changing the cache.',
  'Önbellek işleminin tamamlanmasını bekle.':
      'Wait for the cache operation to finish.',
  'Önbellek işlemi tamamlanamadı. Dosyayı ve kullanılabilir alanı kontrol et.':
      'The cache operation could not be completed. Check the file and available storage.',
  'Önce açık dosya seçimini tamamla.':
      'Finish the current file selection first.',
  'Dosya seçimi için uygulamayı aç.': 'Open the app to select a file.',
  'Bu cihazda dosya seçici açılamadı.':
      'The file picker could not be opened on this device.',
  'En fazla 5 anahtar ekleyebilirsin. Bir anahtar sınıra ulaşırsa hazır diğer anahtara geçilir; hepsi bekliyorsa önbellek ve yüklü Model A/B kullanılır.':
      'You can add up to 5 keys. If one reaches its limit, another available key is used. When all keys are waiting, cached translations and installed Model A/B take over.',
  'Aynı Google projesindeki anahtarlar ortak kotayı kullanır. Anahtar eklemek proje kotasını artırmaz; diğer anahtarın da kullanılabilir kotası olmalıdır.':
      'Keys in the same Google project share a quota. Adding a key does not increase the project quota; the other key must also have quota available.',
  'Anahtar {0}': 'Key {0}',
  'Kullanılıyor': 'In use',
  'Bu anahtarı sil': 'Remove this key',
  'Tüm anahtarları sil': 'Remove all keys',
  'Test et ve ekle': 'Test and add',
  'Bu Gemini anahtarı zaten kayıtlı.': 'This Gemini key is already saved.',
  'En fazla 5 Gemini anahtarı kaydedebilirsin.':
      'You can save up to 5 Gemini keys.',
  'Gemini beklerken önce önbellek, ardından bu dil çifti için yüklü Model A veya Model B kullanılır. İkisi de hazırsa Model A seçilir. Yerel paketleri ilgili modelin dil paketleri bölümünden indirebilirsin.':
      'While Gemini waits, cached translations are used first, then an installed Model A or Model B for this language pair. Model A takes priority when both are ready. Download local packs from the corresponding model’s language packs section.',
  'Model A ile yerel çeviri kullanılıyor.':
      'Using Model A for local translation.',
  'Model B ile yerel çeviri kullanılıyor.':
      'Using Model B for local translation.',
  'Bu dil çifti için yerel paket yüklü değil. Model A veya B dil paketini indir. Önbellekteki çeviriler kullanılabilir.':
      'No local pack is installed for this language pair. Download a Model A or B language pack. Cached translations remain available.',
  'Yerel paket açılamadı. Model A veya B dil paketini yeniden indir. Önbellekteki çeviriler kullanılabilir.':
      'The local pack could not be opened. Download the Model A or B language pack again. Cached translations remain available.',
  'Yerel paketler kontrol ediliyor.': 'Checking local language packs.',
  'Gemini bekliyor. Model A ile yerel çeviri kullanılıyor.':
      'Gemini is waiting. Using Model A for local translation.',
  'Gemini bekliyor. Model B ile yerel çeviri kullanılıyor.':
      'Gemini is waiting. Using Model B for local translation.',
  'Gemini bekliyor. Bu dil çifti için yerel paket yüklü değil. Model A veya B dil paketini indir. Önbellekteki çeviriler kullanılabilir.':
      'Gemini is waiting. No local pack is installed for this language pair. Download a Model A or B language pack. Cached translations remain available.',
  'Gemini bekliyor. Yerel paket açılamadı. Model A veya B dil paketini yeniden indir. Önbellekteki çeviriler kullanılabilir.':
      'Gemini is waiting. The local pack could not be opened. Download the Model A or B language pack again. Cached translations remain available.',
  'Gemini günlük kotası doldu. Yerel paketler kontrol ediliyor.':
      'Gemini’s daily quota is exhausted. Checking local language packs.',
  'Hemen abone olun': 'Subscribe now',
  'İsterseniz abone olmadan {0} dakika ücretsiz deneyebilirsiniz.':
      'You can also try it free for {0} minutes without subscribing.',
  'Paketleri ve fiyatları görün': 'View plans and prices',
  'Premium paketlerini ve fiyatlarını inceleyebilirsiniz.':
      'Explore Premium plans and prices.',
  'Ücretsiz denemeniz devam ediyor. Kalan süre: {0}.':
      'Your free trial is active. Time remaining: {0}.',
  'Ücretsiz deneme hakkınız bitti. Devam etmek için Premium’a geçin.':
      'Your free trial is used up. Go Premium to continue.',
  'Ücretsiz deneme hakkın bitti. Çeviriye devam etmek için aşağıdan bir Premium paketi seç.':
      'Your free trial is used up. Choose a Premium plan below to keep translating.',
  'Abone olmadan deneyin': 'Try without subscribing',
  'Google hesabınızla {0} dakika ücretsiz deneyebilirsiniz.':
      'Try it free for {0} minutes with your Google account.',
  'Ücretsiz deneme süresi kontrol ediliyor.':
      'Checking the free trial duration.',
  'Gemini hazır. Güncel altyazı bekleniyor.':
      'Gemini is ready. Waiting for the current subtitle.',
  'Gemini bekliyor. {0} sn sonra güncel altyazıyla yeniden denenecek.':
      'Gemini is waiting. It will retry with the current subtitle in {0} seconds.',
  'Gemini (ücretsiz katman)': 'Gemini (free tier)',
  'Apple Çeviri': 'Apple Translate',
  'Apple Çeviri dilleri': 'Apple Translate languages',
  'Apple Çeviri için seçili kaynak ve hedef dil paketlerini önce indir.':
      'Download the language packs for the selected source and target languages for Apple Translate first.',
  'Gemini 3.5 Flash-Lite': 'Gemini 3.5 Flash-Lite',
  'Ücretsiz Gemini API anahtarı al': 'Get a free Gemini API key',
  'Google AI Studio kullanım ve limitleri': 'Google AI Studio usage and limits',
  'Gemini API anahtarı': 'Gemini API key',
  'Gemini API anahtarı gerekli': 'Gemini API key required',
  'Gemini bölümüne anahtarını girip test et ve kaydet.':
      'Enter your key in the Gemini section, then test and save it.',
  'Gemini internet ve kendi API anahtarını gerektirir. Altyazı metinleri Google’a gönderilir. Ücretsiz katmanda bu içerikler Google ürünlerini geliştirmek için kullanılabilir.':
      'Gemini requires internet access and your own API key. Subtitle text is sent to Google. On the free tier, this content may be used to improve Google products.',
  'Google AI Studio’da Google hesabınla giriş yap, bir proje ve API anahtarı oluştur. Ücretsiz kullanım için projen Free Tier olmalı; faturalandırmayı etkinleştirme. Anahtarı aşağıya yapıştır.':
      'Sign in to Google AI Studio with your Google account, create a project and an API key. For free usage, your project must be on the Free Tier; do not enable billing. Paste your key below.',
  'Ücretsiz kullanım sınırlıdır; istek ve token kotaları projene göre değişir. Ücretli bir proje anahtarı kullanırsan Google ücretlendirebilir. Bağlantı testi kısa bir çeviri isteği gönderir.':
      'Free usage is limited; request and token quotas vary by project. Google may charge if you use a paid project key. The connection test sends one short translation request.',
  'Anahtar yalnızca cihazda şifreli saklanır.':
      'Your key is stored encrypted only on this device.',
  'Geçerli bir Gemini API anahtarı gir.': 'Enter a valid Gemini API key.',
  'Gemini anahtarı silindi.': 'Gemini key deleted.',
  'Gemini bağlantısı başarılı. Çeviri için hazır.':
      'Gemini connection successful. Ready to translate.',
  'Gemini işlemi tamamlanamadı. Tekrar dene.':
      'Could not complete the Gemini operation. Try again.',
  'Gemini bu platformda kullanılamıyor.':
      'Gemini is not available on this platform.',
  'Gemini için metin ve dil seçimini kontrol et.':
      'Check the text and language selection for Gemini.',
  'Gemini bu altyazı için çeviri döndürmedi.':
      'Gemini did not return a translation for this subtitle.',
  'Gemini bu altyazı için tam bir çeviri döndürmedi.':
      'Gemini did not return a complete translation for this subtitle.',
  'Gemini çeviri yanıtı geçersiz.': 'Invalid Gemini translation response.',
  'Gemini bağlantısı kurulamadı. İnternet bağlantını kontrol et.':
      'Could not connect to Gemini. Check your internet connection.',
  'Gemini günlük kotası doldu. Google AI Studio kullanım ekranını kontrol et.':
      'Your Gemini daily quota is exhausted. Check usage in Google AI Studio.',
  'Gemini istek sınırına ulaşıldı. Biraz bekle veya Google AI Studio limitlerini kontrol et.':
      'Gemini rate limit reached. Wait a while or check your Google AI Studio limits.',
  'Gemini API anahtarı kabul edilmedi. Anahtarı ve proje erişimini kontrol et.':
      'Gemini rejected the API key. Check the key and project access.',
  'Gemini isteği kabul edilmedi. API anahtarını, bölge uygunluğunu ve proje ayarlarını kontrol et.':
      'Gemini rejected the request. Check your API key, regional availability and project settings.',
  'Gemini modeli bu projede kullanılamıyor. Google AI Studio erişimini kontrol et.':
      'The Gemini model is unavailable in this project. Check access in Google AI Studio.',
  'Gemini şu anda yanıt veremiyor. Biraz sonra tekrar dene.':
      'Gemini is currently unavailable. Try again shortly.',
  'Gemini anahtarı okunamadı. Anahtarı yeniden gir.':
      'Could not read your Gemini key. Enter it again.',
  'Gemini anahtarı kaydedilemedi. Tekrar dene.':
      'Could not save your Gemini key. Try again.',
  'Ücretsiz dene': 'Try for free',
  'ÜCRETSİZ DENEME': 'FREE TRIAL',
  '{0} dakika ücretsiz çeviri': '{0} minutes of free translation',
  'Google ile {0} dk ücretsiz dene': 'Try {0} minutes free with Google',
  'Ödeme bilgisi gerekmez. Otomatik abonelik başlamaz.':
      'No payment details needed. No automatic subscription.',
  'Premium paketleri': 'Premium plans',
  'Planını seç': 'Choose your plan',
  'Önce ücretsiz dene': 'Try it free first',
  '{0} dakika ücretsiz dene': 'Try {0} minutes free',
  'tek ödeme': 'one-time',
  'Google Play ile güvenli ödeme': 'Secure payment with Google Play',
  'İstediğin zaman iptal': 'Cancel anytime',
  'Diyaloglar, görevler ve menüler oynarken çevrilir':
      'Dialogue, quests and menus are translated as you play',
  'Altyazılar TV’de oyunun üstünde görünür':
      'Subtitles appear over the game on your TV',
  'Desteklenen oyunlarda hazır, özenli çeviriler':
      'Carefully prepared translations for supported games',
  'Oyun iste': 'Request a game',
  '{0} - Oyun isteği': '{0} - Game request',
  'Oyun adı: {0}\nİstenen dil:\n\nEk not:':
      'Game title: {0}\nRequested language:\n\nAdditional notes:',
  'İsteği kopyala': 'Copy request',
  'İstek metni kopyalandı.': 'Request text copied.',
  'Altyazı dili': 'Subtitle language',
  'Bu dilde henüz oyun paketi yok.':
      'No game packs are available in this language yet.',
  'Bu seçim arayüz dilini ve oyun kütüphanesindeki dil filtresini belirler.':
      'This sets the interface language and the game library language filter.',
  'Dil değiştirilemez': 'Cannot change language',
  'Dili veya oyunu değiştirmek için çeviriyi durdur.':
      'Stop translation to change the language or game.',
  'Seçili: {0} · {1}': 'Selected: {0} · {1}',
  'Seçili model bu dili desteklemiyor. Yalnızca oyun paketindeki metinler gösterilir.':
      'The selected model does not support this language. Only text from the game pack is shown.',
  'Kullanımı göster': 'Show usage',
  'DeepL (önerilen)': 'DeepL (recommended)',
  'Kalan: {0} karakter (%{1})': 'Remaining: {0} characters ({1}%)',
  'Kalan: Limitsiz': 'Remaining: Unlimited',
  'Ücretsiz DeepL API anahtarı al': 'Get a free DeepL API key',
  'DeepL’nin sitesinde ücretsiz bir API hesabı oluştur, API anahtarını buraya yapıştır.':
      'Create a free API account on DeepL’s website, then paste your API key here.',
  'DeepL hesabı: {0} / {1} karakter': 'DeepL account: {0} / {1} characters',
  'Limitsiz': 'Unlimited',
  'DeepL sayacı birkaç dakika gecikmeli güncellenebilir.':
      'DeepL usage may take a few minutes to update.',
  'DeepL kullanım bilgisi alınamadı. Tekrar dene.':
      'Could not retrieve DeepL usage. Try again.',
  'DeepL API anahtarı': 'DeepL API key',
  'DeepL API anahtarı gerekli': 'DeepL API key required',
  'DeepL bölümüne anahtarını girip test et ve kaydet.':
      'Enter your key in the DeepL section, then test and save it.',
  'DeepL internet bağlantısı ve kendi API anahtarını gerektirir. Altyazı metinleri çeviri için DeepL’ye gönderilir; kullanım DeepL hesabının kotasından düşer.':
      'DeepL requires an internet connection and your own API key. Subtitle text is sent to DeepL for translation and counts toward your DeepL account quota.',
  'Anahtar kayıtlı • değiştirmek için yaz': 'Key saved • type to replace it',
  'Free / Pro otomatik seçilir. Anahtar cihazda şifreli saklanır.':
      'Free / Pro is selected automatically. Your key is stored encrypted on this device.',
  'Anahtarı göster': 'Show key',
  'Anahtarı gizle': 'Hide key',
  'Test et ve kaydet': 'Test and save',
  'Anahtarı sil': 'Delete key',
  'DeepL anahtarı silindi.': 'DeepL key deleted.',
  'DeepL bağlantısı başarılı. Çeviri için hazır.':
      'DeepL connection successful. Ready to translate.',
  'Geçerli bir DeepL API anahtarı gir.': 'Enter a valid DeepL API key.',
  'DeepL API anahtarı kabul edilmedi. Anahtarını kontrol et.':
      'DeepL rejected the API key. Check your key.',
  'DeepL karakter kotası doldu. DeepL hesabını kontrol et.':
      'Your DeepL character quota is exhausted. Check your DeepL account.',
  'DeepL istek sınırına ulaşıldı. Biraz sonra tekrar dene.':
      'DeepL rate limit reached. Try again shortly.',
  'DeepL dil seçimini kontrol et.': 'Check your DeepL language selection.',
  'DeepL şu anda yanıt veremiyor. Biraz sonra tekrar dene.':
      'DeepL is currently unavailable. Try again shortly.',
  'DeepL bağlantısı kurulamadı. İnternet bağlantını kontrol et.':
      'Could not connect to DeepL. Check your internet connection.',
  'DeepL çeviri yanıtı geçersiz.': 'Invalid DeepL translation response.',
  'DeepL anahtarı okunamadı. Anahtarı yeniden gir.':
      'Could not read your DeepL key. Enter it again.',
  'DeepL anahtarı kaydedilemedi. Tekrar dene.':
      'Could not save your DeepL key. Try again.',
  'DeepL işlemi tamamlanamadı. Tekrar dene.':
      'Could not complete the DeepL operation. Try again.',
  'DeepL bu platformda kullanılamıyor.':
      'DeepL is not available on this platform.',
  ...tvEnglishMessages,
  'Yazı tipi': 'Font',
  'Oyun fontu': 'Game font',
  'Sistem fontu': 'System font',
  'İndirilen çevirileri sil?': 'Delete the downloaded translations?',
  '{0} oyununun telefondaki çevirileri silinir. Seçiliyse seçim kaldırılır. Oyunu tekrar seçerek çevirileri yeniden indirebilirsin.':
      'The translations for {0} will be removed from this phone. Its selection will also be cleared if selected. Select the game again to download the translations again.',
  'Sil': 'Delete',
  'İndirilen çeviriler silindi.': 'Downloaded translations deleted.',
  'İndirildi': 'Downloaded',
  'Çeviriler silinemedi. Tekrar dene.':
      "Couldn't delete the translations. Try again.",
  "En avantajlı": "Best value",
  "Uzun vadeli kullanım için tek ödeme.": "One payment for long-term use.",
  "Haftalık plana göre %{0} tasarruf":
      "Save {0}% compared with the weekly plan",
  "12 aylık ödemeye göre %{0} tasarruf":
      "Save {0}% compared with 12 monthly payments",
  "Çeviri dosyası indiriliyor…": "Downloading the translation file…",
  "Çeviri belleğe yükleniyor…": "Loading translations into memory…",
  'Oyun listesini yenile': 'Refresh game library',
  'Henüz oyun eklenmedi.': 'No games added yet.',
  'Oyun adıyla ara': 'Search by game name',
  'Aramayı temizle': 'Clear search',
  'Aramana uygun oyun bulunamadı.': 'No games match your search.',
  'Oyun seçilmedi': 'No game selected',
  'Daha hızlı ve doğru çeviri için oyun kütüphanesinde oyunun varsa seç. Listede yoksa oyun seçmeden devam edebilirsin.':
      'For faster, more accurate translations, select your game if it is in the game library. If it is not listed, you can continue without selecting a game.',
  'Seçmeden devam et': 'Continue without a game',
  'Oyun kütüphanesini aç': 'Open game library',
  'Oyun çevirileri hazırlanıyor…': 'Preparing game translations…',
  'Oyun çevirileri yüklenemedi': "Couldn't load game translations",
  'Oyun listesi yenilenemedi. Kayıtlı oyunlarını kullanabilirsin.':
      "Couldn't refresh the game library. Your saved games are still available.",
  'Oyun erişimi doğrulanamadı.': "Couldn't verify access to the game library.",
  'Oyun çeviri dosyası doğrulanamadı.':
      "Couldn't verify the game translation file.",
  'Oyun dosyası indirilemedi.': "Couldn't download the game file.",
  'Oyun dosyası çok büyük.': 'The game file is too large.',
  'Konsol: {0}\n': 'Console: {0}\n',
  'Çevrildi · {0} Yerel': 'Translated · {0} Local',
  "Console Game Translator": "Console Game Translator",
  "Oyun Çevirmeni": "Console Game Translator",
  "Oyununu kendi dilinde yaşa": "Experience your game in your language",
  "Ayar kaydedilemedi": "Couldn't save setting",
  "Uygulama dili": "App language",
  "Uygulamanın arayüzü şu anda Türkçe. Çeviri kaynak ve hedef dilleri ana ekrandaki dil bölümünden seçebilirsin.":
      "Choose the app's interface language. Game translation languages are selected separately on the home screen.",
  "Model C hazır": "Model C is ready",
  "HPLT İngilizce → Türkçe paketi çevrimdışı kullanıma hazır.":
      "The HPLT English → Turkish pack is ready for offline use.",
  "Model C indirilemedi": "Couldn't download Model C",
  "İnternet bağlantını kontrol edip tekrar dene.":
      "Check your internet connection and try again.",
  "Dil paketi hazır": "Language pack is ready",
  "Seçilen hedef dil çevrimdışı kullanıma hazır.":
      "The selected target language is ready for offline use.",
  "Model indirilemedi": "Couldn't download model",
  "İnternet bağlantını kontrol et.": "Check your internet connection.",
  "Dil seçilemedi": "Couldn't select language",
  "Tekrar dene.": "Try again.",
  "Model değiştirilemez": "Can't change model",
  "Çeviri devam ederken model değiştirilemez. Önce çeviriyi durdurup tekrar dene.":
      "You can't change the model while translation is running. Stop translation and try again.",
  "Motor seçilemedi": "Couldn't select engine",
  "Dil çiftine uygun paketi seçip indir.":
      "Select and download the pack for your language pair.",
  "{0} / {1} adım tamamlandı": "{0} / {1} steps completed",
  "Bir daha gösterme": "Don't show again",
  "Yine de başlat": "Start anyway",
  "Android TV’yi eşleştir": "Pair your Android TV",
  "TV açık ve telefonla aynı Wi-Fi ağına bağlı olsun. İlk eşleştirme için TV uygulamasını açıp ekrandaki 6 haneli kodu gir. Eşleştirmeden sonra TV uygulamasını açmadan bağlanabilirsin.":
      "Keep the TV on and connected to the same Wi-Fi network as your phone. For the first pairing, open the TV app and enter the 6-digit code shown on screen. Once paired, you can connect without opening the TV app.",
  "TV bulunamadı. TV’nin açık ve iki cihazın aynı Wi-Fi ağında olduğundan emin ol.":
      "No TV found. Make sure your TV is on and both devices are on the same Wi-Fi network.",
  "Bir TV bulundu.": "One TV found.",
  "{0} TV bulundu. Kendi TV ekranındaki adresle eşleşeni seç.":
      "{0} TVs found. Select the address shown on your TV screen.",
  "Ağ taraması yapılamadı. Aynı Wi-Fi ağını kontrol et.":
      "Couldn't scan the network. Check that both devices are on the same Wi-Fi network.",
  "TV aranıyor…": "Searching for TVs…",
  "TV’yi ağda bul": "Find TV on network",
  "TV ekranındaki adresle eşleşeni seç": "Select the address shown on your TV",
  "TV ekranındaki adres": "Address shown on TV",
  "TV ekranındaki 6 haneli kod": "6-digit code shown on TV",
  "Bağlantıyı iptal et": "Cancel connection",
  "İptal": "Cancel",
  "TV kimliğini doğrula": "Verify TV identity",
  "Bu değer TV ekranındaki “Güvenli bağlantı kimliği” ile aynı mı? Yalnızca tamamı eşleşiyorsa onayla.":
      "Does this match the “Secure connection identity” on your TV screen? Confirm only if the entire value matches.",
  "Eşleşmiyor / İptal": "Doesn't match / Cancel",
  "Tamamı eşleşiyor": "Everything matches",
  "Android TV eşleştirildi. Altyazılar bağlantı açılınca TV’ye gönderilir.":
      "Android TV paired. Subtitles will be sent to the TV once connected.",
  "TV’ye bağlanılamadı. Adres, kod ve aynı Wi-Fi ağını kontrol et.":
      "Couldn't connect to the TV. Check the address, code and Wi-Fi network.",
  "Bağlanıyor…": "Connecting…",
  "Eşleştir ve bağlan": "Pair and connect",
  "Türkçe": "Turkish",
  "Oyun seçilmedi · canlı çeviri kullanılıyor":
      "No game selected · using live translation",
  "Oyun çeviri dosyası yükleniyor…": "Loading game translation file…",
  "Seçili oyun katalogda bulunamadı.":
      "The selected game wasn't found in the catalog.",
  "Oyun kataloğu okunamadı.": "Couldn't read the game catalog.",
  "Oyun çeviri verisi belleğe alınamadı.":
      "Couldn't load game translation data into memory.",
  "{0} seçili": "{0} selected",
  "Unable to load asset": "Unable to load asset",
  "Oyun çeviri dosyası bulunamadı.": "Game translation file not found.",
  "Oyun çevirileri Premium ya da ücretsiz deneme ile indirilir. Denemeyi başlatmak için hesabınla giriş yap.":
      "Game translations are downloaded with Premium or the free trial. Sign in with your account to start the trial.",
  "Ücretsiz denemen bitti. Oyun çevirilerini indirmek için Premium al.":
      "Your free trial has ended. Get Premium to download game translations.",
  "Oyun çeviri verisi okunamadı.": "Couldn't read game translation data.",
  "Seçili modelin dil paketleri okunamadı.":
      "Couldn't read the selected model's language packs.",
  "Dil paketi indirilemedi.": "Couldn't download language pack.",
  "Dil paketi indirilemedi": "Couldn't download language pack",
  "Bağlantını kontrol edip tekrar dene.":
      "Check your connection and try again.",
  "Model C • HPLT v2.0": "Model C • HPLT v2.0",
  "İngilizce → Türkçe • çevrimdışı • yaklaşık 80 MB • 64-bit ARM Android. HPLT v2.0 tabanlı INT8 CTranslate2 paketi.":
      "English → Turkish • offline • about 80 MB • 64-bit ARM Android. INT8 CTranslate2 pack based on HPLT v2.0.",
  "HPLT İngilizce → Türkçe": "HPLT English → Turkish",
  "İndirildi • cihazda hazır": "Downloaded • ready on device",
  "İndirilmedi": "Not downloaded",
  "Hazır": "Ready",
  "İndir": "Download",
  "Atıf: HPLT, translate-en-tr-v2.0-hplt_opus; WindyTranslate INT8 dönüşümü. CC BY 4.0.":
      "Attribution: HPLT, translate-en-tr-v2.0-hplt_opus; WindyTranslate INT8 conversion. CC BY 4.0.",
  "Model A hedef dilleri": "Model A target languages",
  "Model B dilleri": "Model B languages",
  "İngilizceden seçtiğin dile çevrimdışı paket indir.":
      "Download an offline pack to translate from English to your chosen language.",
  "İndirilen diller seçili çeviri motorunda kullanılabilir.":
      "Downloaded languages can be used with the selected translation engine.",
  "Durumu yenile": "Refresh status",
  "Dil seçenekleri yüklenemedi.": "Couldn't load language options.",
  "Yeniden dene": "Try again",
  "İndirildi • İngilizceden kullanılabilir":
      "Downloaded • available from English",
  "İndirilmedi • yaklaşık 20 MB": "Not downloaded • about 20 MB",
  "Seçili": "Selected",
  "Seç": "Select",
  "İndirildi • çeviri seçiminde kullanılabilir":
      "Downloaded • available for translation",
  "Android TV’ye bağlanılıyor": "Connecting to Android TV",
  "Bağlantı tamamlanınca çeviriyi başlatabilirsin.":
      "You can start translating once connected.",
  "Hedef dil paketi gerekli": "Target language pack required",
  "Model A için seçili hedef dil paketini önce indir.":
      "Download the selected target language pack for Model A first.",
  "Model C paketi gerekli": "Model C pack required",
  "HPLT İngilizce → Türkçe paketini önce indir.":
      "Download the HPLT English → Turkish pack first.",
  "Çeviri durdurulamadı": "Couldn't stop translation",
  "Önce PlayStation 5’i kurup kaydet.":
      "Set up and register your PlayStation 5 first.",
  "Android TV gerekli": "Android TV required",
  "Önce Android TV’yi eşleştirip bağla.":
      "Pair and connect your Android TV first.",
  "Dil paketleri hazırlanamadı": "Couldn't prepare language packs",
  "Çeviri başlatılamadı": "Couldn't start translation",
  "PS5 durumu okunamadı": "Couldn't read PS5 status",
  "Lütfen birkaç saniye sonra tekrar dene.":
      "Please try again in a few seconds.",
  "PS5’e bağlanılıyor": "Connecting to PS5",
  "Bağlantı tamamlanana kadar PS5 kaydını kaldıramazsın. Biraz bekleyip tekrar dene.":
      "You can't remove the PS5 registration while connecting. Wait a moment and try again.",
  "PS5 görüntüsü yenileniyor": "Refreshing PS5 video",
  "Remote Play bağlantısı açık. Görüntü yüzeyi hazırlanıyor.":
      "Remote Play is connected. Preparing the video surface.",
  "Remote Play bağlantısı kesilsin mi?": "Disconnect Remote Play?",
  "PS5’teki Remote Play oturumu ve devam eden çeviri durur. PS5 kaydın korunur; daha sonra yeniden bağlanabilirsin.":
      "The PS5 Remote Play session and current translation will stop. Your PS5 registration will be kept so you can reconnect later.",
  "Bağlantıyı kes": "Disconnect",
  "Remote Play kesildi. PS5 kaydı korundu.":
      "Remote Play disconnected. PS5 registration kept.",
  "Bağlantı kesilemedi": "Couldn't disconnect",
  "Kayıtlı PS5 kaldırılsın mı?": "Remove registered PS5?",
  "Bu işlem telefondaki kayıtlı PS5 ve PSN eşleştirme bilgilerini siler. Tekrar eklemek için Sony hesabını doğrulayıp PS5’i yeniden kaydetmen gerekir. Kurulum genellikle yaklaşık 2–5 dakika sürer; Sony hesabı doğrulaması veya ağ bağlantısı yavaşsa daha uzun sürebilir.\n\nDevam etmek istiyor musun?":
      "This removes the saved PS5 and PSN pairing information from your phone. To add it again, you'll need to verify your Sony account and register your PS5 again. Setup usually takes about 2–5 minutes; Sony account verification or a slow network may take longer.\n\nDo you want to continue?",
  "PS5’i kaldır": "Remove PS5",
  "Remote Play açık": "Remote Play is active",
  "Önce Remote Play bağlantısını kes. PS5 kaydı bağlantı kapandıktan sonra kaldırılabilir.":
      "Disconnect Remote Play first. You can remove the PS5 registration once disconnected.",
  "PS5 kayıtlı cihazlardan kaldırıldı.": "PS5 removed from saved devices.",
  "PS5 kaldırılamadı": "Couldn't remove PS5",
  "Çeviri başladı": "Translation started",
  "Daha doğru sonuç için oyundaki yazıların bulunduğu OCR alanlarını ve çevrilen altyazının ekranda gösterileceği alanı ayarla. Bu ayarlar her oyun görüntüsüne göre değişebilir.":
      "For more accurate results, adjust the OCR areas around the game's text and the area where translated subtitles appear. These settings may vary between games.",
  "Daha sonra": "Later",
  "Alanları ayarla": "Adjust areas",
  "Altyazı": "Subtitles",
  "Ana sayfa": "Home",
  "Profil": "Profile",
  "Ayarlar": "Settings",
  "Altyazı görünümü": "Subtitle appearance",
  "Remote Play bağlı": "Remote Play connected",
  "Çeviri açık • görüntü yenileniyor": "Translation on • refreshing video",
  "Çeviri açık • PS5 yeniden bağlanıyor, lütfen bekleyin":
      "Translation on • reconnecting to PS5, please wait",
  "PS5 kaydı hazır": "PS5 registration ready",
  "Kurulu değil": "Not set up",
  "Bağlı": "Connected",
  "Yeniden bağlanıyor": "Reconnecting",
  "Bağlanıyor": "Connecting",
  "Görüntü yenileniyor": "Refreshing video",
  "Lütfen bekleyin": "Please wait",
  "PS5 kaydı kontrol ediliyor…": "Checking PS5 registration…",
  "PS5 açılıyor…": "Opening PS5…",
  "Görüntü yenileniyor…": "Refreshing video…",
  "PS5 yeniden bağlanıyor…": "Reconnecting to PS5…",
  "PS5’e bağlanıyor…": "Connecting to PS5…",
  "Remote Play’e dön": "Return to Remote Play",
  "Remote Play’i aç": "Open Remote Play",
  "Android TV": "Android TV",
  "TV’ye bağlantı kuruluyor": "Connecting to TV",
  "TV’deki uygulamamız kapalı görünüyor. TV’de bir kez aç, kendiliğinden bağlanır.":
      "Our app on the TV seems to be closed. Open it once on the TV and it connects by itself.",
  "TV’ye ulaşılamıyor. TV açık ve telefonla aynı ağda mı bak, sonra TV’deki uygulamamızı bir kez aç.":
      "The TV can’t be reached. Check that it is on and on the same network as the phone, then open our app once on the TV.",
  "TV bu telefonu artık tanımıyor. “TV’yi eşleştir”e dokunup yeniden eşleştir.":
      "The TV no longer recognises this phone. Tap “Pair TV” and pair again.",
  "Bağlı • {0}": "Connected • {0}",
  "Şifreli": "Encrypted",
  "Şifresiz": "Unencrypted",
  "Altyazıları TV ekranında göster": "Show subtitles on your TV screen",
  "Eşleştirme kayıtlı • TV bağlı değil": "Pairing saved • TV disconnected",
  "Bağlı değil": "Disconnected",
  "Kontrol ediliyor": "Checking",
  "TV’ye bağlanıyor…": "Connecting to TV…",
  "TV durumu kontrol ediliyor…": "Checking TV status…",
  "Yeniden eşleştir": "Pair again",
  "TV’yi eşleştir": "Pair TV",
  "Tekrar dene": "Try again",
  "{0}  •  OYUNUNA KENDİ DİLİNDE DEVAM ET":
      "{0}  •  KEEP PLAYING IN YOUR LANGUAGE",
  "Kayıtlı": "Saved",
  "ÇEVİRİ DİLLERİ": "TRANSLATION LANGUAGES",
  "Oyun Kütüphanesi": "Game Library",
  "Daha hızlı ve kaliteli bir çeviri deneyimi için oynadığın oyun listede varsa seç.":
      "If your game is listed, select it for a faster, higher-quality translation experience.",
  "Oyun listesi yükleniyor…": "Loading games…",
  'Güncel oyun listesi alınamadı. İnternet bağlantını kontrol edip tekrar dene.':
      'Could not update the game list. Check your internet connection and try again.',
  "seçili": "selected",
  "Oyun seçimini kaldır": "Clear game selection",
  "ÇEVİRİ MODELİ": "TRANSLATION MODEL",
  'En iyi çeviri için Oyun Kütüphanesi’ni öneriyoruz. Oyunun listede yoksa DeepL veya Gemini’yi, bunlara erişimin yoksa yerel modelleri kullanabilirsin.':
      'For the best translation, we recommend the Game Library. If your game is not listed, try DeepL or Gemini. If you cannot access them, use a local model.',
  'Model A - Yerel Kaliteli': 'Model A - Local, High Quality',
  'Model B - Yerel Hızlı': 'Model B - Local, Fast',
  "Önce yaklaşık 80 MB HPLT model paketini indir.":
      "Download the HPLT model pack first (about 80 MB).",
  "İngilizceden seçtiğin hedef dile ait paketi indir.":
      "Download the pack from English to your selected target language.",
  "Seçtiğin kaynak ve hedef dillerin paketlerini indir.":
      "Download packs for your selected source and target languages.",
  "Dilleri görüntüle ve indir": "View and download languages",
  "Bu motor için kaynak dili İngilizce, hedef dili yukarıdaki seçim olmalı.":
      "For this engine, use English as the source and the target language selected above.",
  "Model C yalnızca İngilizce → Türkçe dil çiftiyle çalışır.":
      "Model C only supports English → Turkish.",
  "Diller yükleniyor…": "Loading languages…",
  "Kaynak dil seçin": "Select source language",
  "Hedef dil seçin": "Select target language",
  "Hedef dil seçilmedi": "No target language selected",
  "Çeviriye başlamadan önce altyazıların çevrileceği dili seç.": "Choose the language to translate subtitles into before starting.",
  "durum kontrol ediliyor": "checking status",
  "ÇEVİRİYİ DURDUR": "STOP TRANSLATION",
  "ÇEVİRİYİ BAŞLAT": "START TRANSLATION",
  "Bağlantı hazırlanıyor…": "Preparing connection…",
  "Android TV’ye bağlanılıyor…": "Connecting to Android TV…",
  "Remote Play ve altyazı akışı durdurulur":
      "Stops Remote Play and subtitle streaming",
  "Önce PS5 kurulumunu tamamla": "Complete PS5 setup first",
  "Başlamak için Android TV’yi eşleştir": "Pair your Android TV to get started",
  "PS5’e bağlanır ve altyazılar TV’de başlar":
      "Connects to PS5 and starts subtitles on your TV",
  "Kurulum rehberi": "Setup guide",
  "Oyun kataloğunda \"{0}\" alanı eksik.":
      "The game catalog is missing the “{0}” field.",
  "Hesabını sil": "Delete your account",
  "Uygulamadaki hesabın kalıcı olarak silinir ve oturumun kapatılır. Tekrarlanan denemeleri önleyen bitiş kaydı saklanır. Bu işlem Google Play aboneliğini iptal etmez; aboneliğini Google Play’den yönetebilirsin.":
      "Your app account will be permanently deleted and you'll be signed out. A trial end record is kept to prevent repeated trials. This doesn't cancel your Google Play subscription; you can manage it in Google Play.",
  "Vazgeç": "Cancel",
  "Hesabımı sil": "Delete my account",
  "Hesabın silindi ve oturumun kapatıldı.":
      "Your account has been deleted and you've been signed out.",
  "Sayfa açılamadı. Biraz sonra tekrar dene.":
      "Couldn't open the page. Try again later.",
  "Haftalık": "Weekly",
  "Aylık": "Monthly",
  "Yıllık": "Yearly",
  "Süresiz": "Lifetime",
  "Premium": "Premium",
  "yıl": "year",
  "dönem": "period",
  "Kalan deneme: {0}. Süre Remote Play bağlantısı başladığında kesintisiz işler. Uygulamayı kapatsan da süre devam eder. Otomatik ücret alınmaz.":
      "Trial remaining: {0}. Time runs continuously from the Remote Play connection, even if you close the app. You won't be charged automatically.",
  "Google girişin tamamlandı. Ücretsiz denemen, Çeviriyi başlat düğmesine basıp Remote Play bağlantısı kurulduğunda başlayacak.":
      "You're signed in with Google. Your free trial starts when you press Start translation and Remote Play connects.",
  'Deneme henüz hazır değil. İnternet bağlantını kontrol edip tekrar dene.':
      'Your trial is not ready yet. Check your internet connection and try again.',
  "Ücretsiz denemenin bitmesine {0} dakika kaldı. Paketler mobil uygulamada.":
      "Your free trial ends in {0} min. See the plans in the mobile app.",
  "Ücretsiz denemen sona erdi. Devam etmek için mobil uygulamada bir paket seç.":
      "Your free trial has ended. Choose a plan in the mobile app to continue.",
  "Ücretsiz denemen sona erdi. Çeviriye devam etmek için bir paket seçebilirsin.":
      "Your free trial has ended. Choose a plan to keep translating.",
  "Ücretsiz çeviriyi dene": "Try translation for free",
  "Google ile ücretsiz dene": "Try free with Google",
  "Deneme süresi alınamadı. İnternet bağlantını kontrol edip aşağı çekerek yenile.":
      "Couldn't load the trial duration. Check your connection and pull down to refresh.",
  "Google Play denemen {0} tarihine kadar aktif. Ücret alınmasını istemiyorsan deneme bitmeden Google Play’den iptal et.":
      "Your Google Play trial is active until {0}. To avoid a charge, cancel in Google Play before the trial ends.",
  "Deneme aboneliğinin yenilenmesi iptal edildi. {0} tarihine kadar çeviriyi kullanabilirsin.":
      "Trial subscription renewal is canceled. You can keep translating until {0}.",
  "Premium aktif. Aboneliğini Google Play’den yönetebilirsin.":
      "Premium is active. You can manage your subscription in Google Play.",
  "Yenileme iptal edildi. {0} tarihine kadar Premium erişimin sürer.":
      "Renewal is canceled. Your Premium access continues until {0}.",
  "Süresiz Premium erişimin aktif.": "Your Lifetime Premium access is active.",
  "Satın alma durumu doğrulanamadı. İnternete bağlanıp durumu yenile.":
      "Couldn't verify purchase status. Connect to the internet and refresh.",
  "{0} · tek ödeme, otomatik yenilenmez.":
      "{0} · one-time payment, no automatic renewal.",
  "{0} / {1}. Aboneliğin otomatik yenilenir; Google Play’den iptal edebilirsin.":
      "{0} / {1}. Your subscription renews automatically; you can cancel in Google Play.",
  "Süresiz satın al": "Buy lifetime access",
  "Abone ol": "Subscribe",
  "Premium aktif": "Premium active",
  "Erişim durumunu yenilemek için aşağı çek.":
      "Pull down to refresh your access status.",
  "Çeviriye devam et": "Continue translating",
  "Deneme için Google ile giriş yap": "Sign in with Google for a trial",
  "Satın alınabilir paket bulunamadı. Biraz sonra tekrar dene.":
      "No plans available to purchase. Try again later.",
  "Deneme uygunluğu ve son ödeme koşulları Google Play ekranında gösterilir.":
      "Trial eligibility and final payment terms are shown in Google Play.",
  "Geri yükleme için biraz bekle": "Please wait before restoring again",
  "Satın alımları geri yükle": "Restore purchases",
  "Google hesabı": "Google account",
  "Çıkış yap": "Sign out",
  "Google Play aboneliğini yönet / iptal et":
      "Manage / cancel Google Play subscription",
  "Gizlilik politikası": "Privacy policy",
  "Kullanım şartları": "Terms of use",
  "Sık Sorulan Sorular": "Frequently asked questions",
  "Yanıtları görmek için bir soruya dokun.":
      "Tap a question to see the answer.",
  "Süresiz erişim aktif": "Lifetime access active",
  "Kalan deneme: {0}": "Trial remaining: {0}",
  "Mağaza denemesi aktif": "Store trial active",
  "Deneme süresi sona erdi": "Trial ended",
  "Erişim doğrulaması gerekiyor": "Access verification required",
  "Paketleri ve erişim durumunu görüntüle": "View plans and access status",
  "Hesabın, aboneliğin ve yardım. Yenilemek için aşağı çek.":
      "Your account, subscription and help. Pull down to refresh.",
  "Oyununa kaldığın yerden devam et": "Pick up where you left off",
  "Google hesabın": "Your Google account",
  "Deneme ve hesap işlemleri için Google hesabınla giriş yap.":
      "Sign in with your Google account for trial and account options.",
  "Google ile giriş yap": "Sign in with Google",
  "Aboneliğim": "My subscription",
  "Hediye kodunu kullan": "Redeem a gift code",
  "Google Play hediye veya promosyon kodu": "Google Play gift or promo code",
  "Tekrar denemeden önce kısa bir süre bekle.":
      "Wait a moment before trying again.",
  "Önceki satın alımlarını Google Play’den geri getir.":
      "Restore your previous Google Play purchases.",
  "PS5 kaydı başarılı.\n{0}": "PS5 registered successfully.\n{0}",
  "Kayıt sonucu alınamadı.": "No registration result received.",
  "{0}\nHata kodu: {1}": "{0}\nError code: {1}",
  "PS5 kaydı başarısız.": "PS5 registration failed.",
  "Beklenmeyen hata: {0}": "Unexpected error: {0}",
  "PS5 kayıtlı": "PS5 registered",
  "OCR bekliyor": "Waiting for OCR",
  "Arka plan dönüşü için Remote Play yeniden kuruluyor.":
      "Restoring Remote Play after returning from the background.",
  "Bağlandı": "Connected",
  "PS5 kullanıcı giriş PIN’i gerekiyor": "PS5 user login PIN required",
  "Konsol kullanıcı PIN ekranını bekliyor. Bu uygulamada PIN girişi henüz eklenmedi.":
      "The console is waiting for the user PIN. PIN entry isn't available in this app yet.",
  "Bağlantı kesildi": "Disconnected",
  "already in use": "already in use",
  "yüzey": "surface",
  "arka plan": "background",
  "Bağlantı hatası": "Connection error",
  "kopya {0} ms, kırpma {1} ms, filtre {2} ms, OCR {3} ms (güven {4}) , {5}×{6}":
      "copy {0} ms, crop {1} ms, filter {2} ms, OCR {3} ms (confidence {4}), {5}×{6}",
  "kıyas": "compare",
  "Çeviri erişimi sona erdi veya doğrulanamadı. Premium ekranını kontrol et.":
      "Translation access ended or couldn't be verified. Check the Premium screen.",
  "Altyazı ayarları kaydedilemedi: {0}": "Couldn't save subtitle settings: {0}",
  "Altyazı ayarları kaydedildi.": "Subtitle settings saved.",
  "Remote Play açık değil": "Remote Play isn't active",
  "Seçili alan tek karede taranıyor…":
      "Scanning the selected area in a single frame…",
  "Seçili alan sıfırlandı ve kaydedildi.": "Selected area reset and saved.",
  "Tam ortaya hizala · %50": "Align to center · 50%",
  "Arka plan konumu ve boyutu": "Background position and size",
  "Konum ve boyut": "Position and size",
  "Tümünü ortala": "Center all",
  "Yatay merkez": "Horizontal center",
  "Dikey merkez": "Vertical center",
  "Genişlik": "Width",
  "Yükseklik": "Height",
  "Remote Play bağlantısı korunuyor; görüntü yüzeyi yenileniyor.":
      "Remote Play remains connected; refreshing the video surface.",
  "Canlı oyun görüntüsü bağlantı kurulunca görünür.":
      "Live game video will appear once connected.",
  "Altyazı alanı": "Subtitle area",
  "Arka plan alanı": "Background area",
  "OCR alanı": "OCR area",
  "Altyazı önizlemesi": "Subtitle preview",
  "Turkuaz çerçeveler çevirinin gösterileceği yerlerdir. Her alanı seçip görüntüde taşıyabilir ve boyutlandırabilirsin.":
      "Turquoise frames show where translations appear. Select each area to move and resize it in the preview.",
  "Sarı çerçeve oyundaki yazının taranacağı OCR alanıdır.":
      "The yellow frame is the OCR area where game text is scanned.",
  "Altyazı {0}": "Subtitle {0}",
  "Altyazı alanı ekle": "Add subtitle area",
  "Seçili alanı sil": "Delete selected area",
  "OCR alanı ekle": "Add OCR area",
  "Seçili OCR alanını sil": "Delete selected OCR area",
  'OCR ipucu: Oyun ayarları izin veriyorsa İngilizce altyazının arka planını açıp opaklığını artır. Koyu zemin ve açık renk yazı, metnin daha net okunmasına ve çevirinin iyileşmesine yardımcı olabilir.':
      'OCR tip: If the game settings allow it, enable the English subtitle background and increase its opacity. Light text on a dark background can make the text easier to read and help improve translation.',
  "Altyazı kutusunu sıfırla": "Reset subtitle box",
  "Seçili OCR alanını sıfırla": "Reset selected OCR area",
  "Son OCR: {0}\n{1}": "Last OCR: {0}\n{1}",
  "Ham/filtreli OCR kıyasla": "Compare raw / filtered OCR",
  "OCR tarama sıklığı: {0}": "OCR scan frequency: {0}",
  "OCR {0} diyalog filtresi": "OCR {0} dialogue filter",
  "Arka plan oyunun renginde olsun": "Match the background to the game",
  "Çeviriyi İngilizce altyazının üstünde göster":
      "Show translation over the English subtitle",
  "Altyazı {0} İngilizce metnin üstünde":
      "Subtitle {0} is over the English text",
  "Sabit konuma dön": "Back to fixed position",
  "OCR {0} görüntü ön işlemesi": "OCR {0} image preprocessing",
  "Ham görüntü": "Raw image",
  "Gri tonlama + kontrast": "Grayscale + contrast",
  "Adaptif eşikleme": "Adaptive threshold",
  "Kenar keskinleştirme": "Edge sharpening",
  "Yerel kontrast (ışık/parlama)": "Local contrast (lighting / glare)",
  "Hassas eşik · açık yazı": "Fine threshold · light text",
  "Hassas eşik · koyu yazı": "Fine threshold · dark text",
  "Hassas eşik · otomatik yön": "Fine threshold · automatic polarity",
  "Sarı yazı · mavi/soğuk zemin": "Yellow text · blue / cool background",
  "Otomatik renk kanalı": "Automatic color channel",
  "OCR görüntü ön işlemesi": "OCR image preprocessing",
  "Yalnızca seçili OCR kırpımına uygulanır. Otomatik renk kanalı her karede kırpımdaki RGB kanallarının kontrastını ölçüp o sahnede en çok ayrım sağlayanı seçer; farklı yazı ve arka plan renklerine uyum sağlamayı dener. Sarı yazı seçeneği yalnızca sarı yazı/mavi-soğuk zemin içindir.":
      "Applies only to the selected OCR crop. Automatic color channel measures the contrast of the RGB channels in each frame and picks the one with the clearest separation, adapting to different text and background colors. The yellow text option is only for yellow text on blue or cool backgrounds.",
  "OCR alanı büyütme": "OCR area scaling",
  "1× · hızlı": "1× · fast",
  "2× · küçük yazı": "2× · small text",
  "Ölçek uygulamadan seçilir ve yalnızca OCR kırpımına uygulanır; oyun görüntüsü değişmez. 1× en hızlısı, 1,5× genelde dengeli seçim, 2× küçük karakterler içindir. 1600 piksel genişlik sınırı korunur.":
      "Scaling is selected in the app and applies only to the OCR crop; game video is unchanged. 1× is fastest, 1.5× is generally balanced, and 2× is for small characters. The 1600-pixel width limit still applies.",
  "OCR alanı boş kalırsa tut: {0} sn":
      "Keep subtitles when OCR area is empty: {0} s",
  "Metin yenilenmezse gizle: {0} sn": "Hide if text isn't updated: {0} s",
  "Yazı boyutu: {0}": "Font size: {0}",
  "Arka plan saydamlığı: {0}%": "Background transparency: {0}%",
  "Arka plan kutusu": "Background box",
  "Yalnızca yazı kadar": "Fit to text",
  "Seçili alanı doldur": "Fill selected area",
  "Arka plan alanını ayarla": "Adjust background area",
  "Arka plan rengi": "Background color",
  "Yazı rengi": "Text color",
  "Hizalama ve kalınlık": "Alignment and weight",
  "Sola hizala": "Align left",
  "Kalın": "Bold",
  "Normal": "Normal",
  "Renk seç · #{0}": "Choose color · #{0}",
  "Parlaklık": "Brightness",
  "Rengi uygula": "Apply color",
  "İpucu: Oyunda altyazı arka planını aç, OCR daha iyi okur.":
      "Tip: Turn on the in-game subtitle background so OCR reads more reliably.",
  "Altyazı arka planı kapalıyken ve açıkken OCR karşılaştırması":
      "OCR comparison with the subtitle background off and on",
  "Anladım": "Got it",
  "Görüntü alanı hazırlanıyor…": "Preparing video area…",
  "Görüntü alanı hazır değil": "Video area isn't ready",
  "Remote Play görüntüsü oluşturulamadı. Ekranı yenileyip tekrar dene.":
      "Couldn't create the Remote Play view. Refresh the screen and try again.",
  "Bağlantı başlatılamadı": "Couldn't start connection",
  "Remote Play yeniden bağlanıyor… {0} sn. Lütfen bekleyin ({1}/4)":
      "Reconnecting Remote Play… {0} s. Please wait ({1}/4)",
  "PS5 bağlantısı kapatılıyor…": "Closing PS5 connection…",
  "PS5 Remote Play": "PS5 Remote Play",
  "Görüntü gizli • Remote Play ve OCR çalışıyor":
      "Video hidden • Remote Play and OCR are running",
  "Görüntüyü göster": "Show video",
  "Mobil görüntüyü gizle": "Hide mobile video",
  "Çeviri hazırlanıyor…": "Preparing translation…",
  "Deneme bitti": "Trial ended",
  "Ana kullanıcıda oynamak için Remote Play oturumunu açık tut. PS5’e bağlı kumandada PS tuşuna basıp ana kullanıcıyı seç; Remote Play hesabından çıkma veya bağlantıyı kesme.":
      "Keep the Remote Play session open to play on your main user. Press the PS button on the controller connected to your PS5 and select your main user; don't sign out of the Remote Play account or disconnect.",
  "Altyazı alanlarını ve ayarlarını aç": "Open subtitle areas and settings",
  "Bağlantı kesiliyor…": "Disconnecting…",
  "PS5 yeniden denenecek…": "PS5 will retry…",
  "Çeviriyi durdur": "Stop translation",
  "PS5’e bağlan": "Connect to PS5",
  "PS5 kaydı siliniyor…": "Removing PS5 registration…",
  "Bağlantıyı kes, kayıtları sil ve çık": "Disconnect, delete records and exit",
  "Tarayıcı açılamadı. Lütfen tekrar dene.":
      "Couldn't open browser. Please try again.",
  "Panoda yapıştırılacak bir bağlantı yok.":
      "There's no link to paste in the clipboard.",
  "PSN hesabı doğrulanamadı. Tekrar dene.":
      "Couldn't verify PSN account. Try again.",
  "PSN doğrulaması başarısız.": "PSN verification failed.",
  "PSN hesabını bağla": "Connect your PSN account",
  "Yapıştır": "Paste",
  "Yardım": "Help",
  "Bağlantı ve çeviri hakkında yanıtlar":
      "Answers about connections and translation",
  "Tamamladığın adımları yeniden incele": "Review your completed steps",
  "Bize e-posta gönder": "Email us",
  "Uygulama hakkında": "About the app",
  "Sürüm": "Version",
  "{0} varsayılan profil seçildi.": "{0} selected as the default profile.",
  "Bu isimde bir oyun profili zaten var.":
      "A game profile with this name already exists.",
  "Altyazı ayarları": "Subtitle settings",
  "Oyun profili ekle": "Add game profile",
  "Henüz oyun profili yok. Her oyun için OCR alanlarını ve altyazı görünümünü ayrı kaydedebilirsin.":
      "No game profiles yet. Save separate OCR areas and subtitle appearances for each game.",
  "İlk profili oluştur": "Create your first profile",
  "Bir oyun profilini açıp OCR ve altyazı konumunu ayrı ayrı düzenle. Yıldızlı profil uygulama açılışında varsayılan olarak kullanılır.":
      "Open a game profile to adjust OCR and subtitle positions separately. The starred profile is used by default when the app starts.",
  "{0} → {1} · {2} OCR alanı": "{0} → {1} · {2} OCR areas",
  "Varsayılan profil": "Default profile",
  "Uygulama açılışında varsayılan yap": "Make default on app startup",
  "Oyun profili oluştur": "Create game profile",
  "Oyun adı": "Game name",
  "Oluştur": "Create",
  "Devam eden işlemin tamamlanmasını bekle.":
      "Wait for the current action to finish.",
  "Tekrar denemek için {0} saniye bekle.":
      "Wait {0} seconds before trying again.",
  "Satın alma sistemi şu anda Android için kullanılabilir.":
      "Purchases are currently available on Android.",
  "Satın alma hizmeti henüz kullanıma hazır değil.":
      "The purchase service isn't ready yet.",
  "Satın alma durumu alınamadı.": "Couldn't retrieve purchase status.",
  "Google hesabı doğrulanamadı.": "Couldn't verify Google account.",
  "Deneme başlatılamadı.": "Couldn't start trial.",
  "Hesabını silmek için önce giriş yap.":
      "Sign in before deleting your account.",
  "Uygulamadaki hesabın silindi. Oturum temizliği tamamlanamadı; uygulamayı kapatıp yeniden aç.":
      "Your app account was deleted. Sign-out cleanup couldn't finish; close and reopen the app.",
  "Oturumun değişti. Hesap silme işlemini yeniden başlat.":
      "Your session changed. Start account deletion again.",
  "Google hesabı doğrulanamadı. Hesabın silinmedi.":
      "Couldn't verify Google account. Your account hasn't been deleted.",
  "Abonelik planı yüklenemedi. Paketleri yenileyip tekrar dene.":
      "Couldn't load the subscription plan. Refresh the plans and try again.",
  "Satın alma yanıtı doğrulanamadı. Satın alımları geri yüklemeyi dene.":
      "Couldn't verify the purchase response. Try restoring purchases.",
  "Google Play satın alımın bulundu ancak Premium erişimin doğrulanamadı. Yeniden ödeme yapma. Satın alımları geri yükle veya destekle iletişime geç.":
      "Your Google Play purchase was found, but Premium access couldn't be verified. Don't pay again. Restore purchases or contact support.",
  "Aktif satın alma bulunamadı. Ödeme bekliyorsa tamamlandıktan sonra tekrar dene.":
      "No active purchase found. If payment is pending, try again once it's complete.",
  "Google girişi tamamlanmadı. İptal etmediysen tekrar dene; sorun sürerse destekle iletişime geç.":
      "Google sign-in wasn't completed. If you didn't cancel, try again; contact support if the problem continues.",
  "Google girişi bu sürümde kullanılamıyor. Destekle iletişime geç.":
      "Google sign-in isn't available in this version. Contact support.",
  "Google hesabına giriş yapılamadı. Tekrar dene.":
      "Couldn't sign in to Google. Try again.",
  "Google hesabı doğrulanamadı. İnternet bağlantını kontrol edip tekrar dene.":
      "Couldn't verify Google account. Check your internet connection and try again.",
  "Uygulamada giriş yaptığın Google hesabını seçerek tekrar dene.":
      "Try again and select the Google account you're signed into in the app.",
  "Hesabını silmek için yeniden giriş yapıp tekrar dene.":
      "Sign in again and retry deleting your account.",
  "Google hesabı doğrulanamadı. Tekrar giriş yapmayı dene.":
      "Couldn't verify Google account. Try signing in again.",
  "Erişim durumu alınamadı. Tekrar dene.":
      "Couldn't retrieve access status. Try again.",
  "Bu satın alım Google Play hesabında zaten aktif. Satın alımları geri yükle.":
      "This purchase is already active on your Google Play account. Restore purchases.",
  "Ödemen Google Play onayı bekliyor. Tamamlandığında erişim durumunu yenile.":
      "Your payment is awaiting Google Play approval. Refresh access status once it's complete.",
  "Satın alma hizmetine bağlanılamadı. İnternet bağlantını kontrol edip tekrar dene.":
      "Couldn't connect to the purchase service. Check your internet connection and try again.",
  "Satın alım başka bir hesaba bağlı görünüyor. Satın aldığın Google Play hesabını kontrol et veya destekle iletişime geç.":
      "This purchase appears to belong to another account. Check the Google Play account you used to purchase or contact support.",
  "Google Play bu hesapta satın almaya izin vermiyor. Mağaza hesabını kontrol et.":
      "Google Play doesn't allow purchases on this account. Check your store account.",
  "Satın alma hizmeti şu anda kullanılamıyor. Destekle iletişime geç.":
      "The purchase service is currently unavailable. Contact support.",
  "İşlem tamamlanamadı. Biraz sonra tekrar dene.":
      "Couldn't complete the action. Try again later.",
  "Hizmete bağlanılamadı. İnternet bağlantını kontrol edip tekrar dene.":
      "Couldn't connect to the service. Check your internet connection and try again.",
  "Sürüm bilgisi alınamadı": "Version information unavailable",
  "Bağlantı henüz hazır değil. Lütfen daha sonra tekrar dene.":
      "This link isn't ready yet. Please try again later.",
  "Bağlantı açılamadı. Lütfen tekrar dene.":
      "Couldn't open the link. Please try again.",
  "E-posta uygulaması açılamadı. Bu adresten bize ulaşabilirsin:":
      "Couldn't open an email app. You can reach us at this address:",
  "E-posta adresi kopyalandı.": "Email address copied.",
  "Adresi kopyala": "Copy address",
  "Oyun kataloğu bir liste değil.": "The game catalog isn't a list.",
  "Oyun kataloğu kaydı geçersiz.": "Invalid game catalog entry.",
  "Oyun kataloğunda yinelenen ID var.":
      "The game catalog contains duplicate IDs.",
  "user_id pozitif bir tam sayı olmalıdır.":
      "user_id must be a positive integer.",
  "user_id geçerli bir sayısal değer değil.": "user_id isn't a valid number.",
  "TV sertifikası doğrulanamadı.": "Couldn't verify the TV certificate.",
  "TV sertifika kaydı geçersiz.": "Invalid TV certificate record.",
  "TV adresi veya 6 haneli kod geçersiz.":
      "Invalid TV address or 6-digit code.",
  "TV kimliği ekrandan doğrulanmalı.": "Verify the TV identity on screen.",
  "TV bağlantı denemesi iptal edildi.": "TV connection attempt canceled.",
  "TV kimliği doğrulanmadı.": "TV identity wasn't verified.",
  "User disconnected": "User disconnected",
  "Connection cancelled": "Connection canceled",
  "TV bağlantı güvenliği değişti.": "TV connection security has changed.",
  "Pairing failed": "Pairing failed",
  "TV eşleştirme kodunu kabul etmedi.": "The TV rejected the pairing code.",
  "TV bağlantısı eşleştirme tamamlanmadan kapandı.":
      "The TV connection closed before pairing was complete.",
  "Pairing stopped": "Pairing stopped",
  "Pairing rejected": "Pairing rejected",
  "Invalid pairing data": "Invalid pairing data",
  "Pairing timed out": "Pairing timed out",
  "Süresiz Premium aktif": "Lifetime Premium active",
  "Premium aboneliğin aktif": "Your Premium subscription is active",
  "Premium durumun değişti": "Your Premium status changed",
  "Premium ayrıntıları": "Premium details",
  "Abonelik ayrıntıları": "Subscription details",
  "Güncel erişim durumunu ve satın alımlarını ayrıntılar ekranından kontrol edebilirsin.":
      "Check your current access status and purchases on the details screen.",
  "Premium çeviri özelliklerine süresiz erişimin var. Tek seferlik satın alımın için otomatik yenileme veya tekrar ödeme yok.":
      "You have lifetime access to Premium translation features. Your one-time purchase has no automatic renewal or additional payments.",
  "Google Play deneme aboneliğin aktif. {0}{1}":
      "Your Google Play trial subscription is active. {0}{1}",
  "Deneme bitişi: {0}. ": "Trial ends: {0}. ",
  "Deneme sonunda ücretli olarak yenilenir.":
      "Renews as a paid subscription after the trial.",
  "Otomatik yenileme kapalı.": "Automatic renewal is off.",
  "Premium çeviri özelliklerini kullanabilirsin.\n\n{0}{1}":
      "You can use Premium translation features.\n\n{0}{1}",
  "Otomatik yenileme açık.": "Automatic renewal is on.",
  "Otomatik yenileme kapalı; mevcut dönem sonuna kadar erişimin devam eder.":
      "Automatic renewal is off; your access continues until the current period ends.",
  "Sonraki yenileme": "Next renewal",
  "Erişim bitişi": "Access ends",
  "Önce TV uygulamasını indir": "Download the TV app first",
  "Sistem dili": "System language",
  "Dil tercihi kaydedilemedi. Tekrar dene.":
      "Couldn't save language preference. Try again.",
  "Kapat": "Close",
  "Tamam": "OK",
  "Kaydet": "Save",
  "Geri": "Back",
  "Devam": "Continue",
  "Hata": "Error",
  "Kaynak": "Source",
  "Hedef": "Target",
  "hafta": "week",
  "ay": "month",
  "PS5 gerekli": "PS5 required",
  "PS5’i kur": "Set up PS5",
  "Abonelik": "Subscription",
  "Hesap": "Account",
  "Ortala": "Center",
  "Ton": "Hue",
  "Doygunluk": "Saturation",
  "Oyun": "Game",
  "indirildi": "downloaded",
  "indirilmedi": "not downloaded",
  "{0} • indirilmedi": "{0} • not downloaded",
  "Dil paketi gerekli": "Language pack required",
  "Model B için seçili kaynak ve hedef dil paketlerini önce indir.":
      "Download the selected source and target packs for Model B first.",
  "{0} Destek": "{0} Support",
  "Deneme için Google hesabınla giriş yap.": "Sign in with Google for a trial.",
  "Hesap zamanı doğrulanamadı.": "Couldn't verify account time.",
  "Deneme kaydı geçersiz.": "Invalid trial record.",
  "JSONL satır {0} okunamadı.": "Couldn't read JSONL line {0}.",
  "JSONL satır {0}: ID eksik.": "JSONL line {0}: missing ID.",
  "JSONL satır {0}: yinelenen ID {1}.": "JSONL line {0}: duplicate ID {1}.",
  "HPLT modeli kapalı.": "HPLT model is disabled.",
  "HPLT model.bin bulunamadı.": "HPLT model.bin not found.",
  "HPLT İngilizce sözlüğü açılamadı.":
      "Couldn't open the HPLT English vocabulary.",
  "HPLT Türkçe sözlüğü açılamadı.":
      "Couldn't open the HPLT Turkish vocabulary.",
  "HPLT modeli yüklenemedi.": "Couldn't load the HPLT model.",
  "OPUS-MT SentencePiece sözlüğü açılamadı":
      "Couldn't open the OPUS-MT SentencePiece vocabulary",
  "Almanca": "German",
  "Katalanca": "Catalan",
  "Fransızca": "French",
  "İspanyolca": "Spanish",
  "İtalyanca": "Italian",
  "Felemenkçe": "Dutch",
  "Yunanca": "Greek",
  "Rusça": "Russian",
  "PSN giriş kodu kabul edilmedi. PSN ile yeniden giriş yap.":
      "The PSN sign-in code was rejected. Sign in with PSN again.",
  "Güvenlik doğrulaması tamamlanamadı. Tekrar dene.":
      "Couldn't complete security verification. Try again.",
  "Çok fazla doğrulama denemesi yapıldı. Bir dakika sonra tekrar dene.":
      "Too many verification attempts. Try again in a minute.",
  "PSN hesap doğrulama hizmeti henüz hazır değil.":
      "The PSN account verification service isn't ready yet.",
  "PSN hesap doğrulama hizmetine ulaşılamadı. Tekrar dene.":
      "Couldn't reach the PSN account verification service. Try again.",
  "PSN hesap yanıtı geçersiz.": "Invalid PSN account response.",
  "PSN hesap doğrulama sunucusu yapılandırılmamış.":
      "The PSN account verification server isn't configured.",
  "Güvenlik doğrulaması zaman aşımına uğradı. Tekrar dene.":
      "Security verification timed out. Try again.",
  "Güvenlik doğrulaması için güvenli bağlantı kurulamadı.":
      "Couldn't establish a secure connection for verification.",
  "Güvenlik doğrulama sayfası açılamadı. Tekrar dene.":
      "Couldn't open the security verification page. Try again.",
  "Güvenlik doğrulaması kesildi. Tekrar deneyebilirsin.":
      "Security verification was interrupted. You can try again.",
  "Güvenlik doğrulama adresi geçersiz.":
      "Invalid security verification address.",
  "Güvenli bağlantı": "Secure connection",
  "Güvenlik doğrulaması iptal edildi. Tekrar deneyebilirsin.":
      "Security verification was canceled. You can try again.",
  "Konsol bilgileri güvenli depoya yazılamadı.":
      "Couldn't save console details to secure storage.",
  "Güvenli kayıt silinemedi.": "Couldn't delete the secure record.",
  "PSN Account ID güvenli depodan silinemedi.":
      "Couldn't delete PSN Account ID from secure storage.",
  "PSN Account ID 8 bayt olmalı.": "PSN Account ID must be 8 bytes.",
  "PSN Account ID güvenli depoya yazılamadı.":
      "Couldn't save PSN Account ID to secure storage.",
  "Kayıtlı PSN Account ID geçersiz.": "Invalid saved PSN Account ID.",
  "Uyarı tercihi geçersiz.": "Invalid reminder preference.",
  "Uyarı tercihi kaydedilemedi.": "Couldn't save reminder preference.",
  "Kurulum işaretleri geçersiz.": "Invalid setup checklist.",
  "Çeviri motoru seçimi geçersiz.": "Invalid translation engine selection.",
  "TV eşleştirme bilgileri geçersiz.": "Invalid TV pairing details.",
  "TV eşleştirmesi kaydedilemedi.": "Couldn't save TV pairing.",
  "Kayıtlı PSN ve PS5 bilgileri silinemedi.":
      "Couldn't delete saved PSN and PS5 details.",
  "Bildirim izni isteği zaten açık.":
      "A notification permission request is already open.",
  "Çeviri bildirimi başlatılamadı.":
      "Couldn't start the translation notification.",
  "Ekran kapalıyken çeviri": "Translate with screen off",
  "Şimdi değil": "Not now",
  "Ayarları aç": "Open settings",
  "Bir PS5 kayıt işlemi zaten çalışıyor.":
      "PS5 registration is already in progress.",
  "Güvenli PSN kaydı açılamadı. PSN hesabını yeniden doğrula.":
      "Couldn't open the secure PSN record. Verify your PSN account again.",
  "Önce PSN hesabını doğrula.": "Verify your PSN account first.",
  "Chiaki kayıt işlemi başlatılamadı.": "Couldn't start Chiaki registration.",
  "Kayıt başlatılırken hata oluştu.":
      "An error occurred while starting registration.",
  "PS5 kaydı alındı ancak güvenli depoya yazılamadı.":
      "PS5 registration was received but couldn't be saved securely.",
  "Chiaki-ng PS5 kaydını tamamlayamadı. Host ve PIN bilgilerini kontrol edip yeniden dene.":
      "Chiaki-ng couldn't complete PS5 registration. Check the host and PIN, then try again.",
  "PS5 kayıt işlemi iptal edildi.": "PS5 registration was canceled.",
  "Kayıtlı PS5 bilgileri çözülemedi. Yeniden eşleştirmen gerekebilir.":
      "Couldn't decode saved PS5 details. You may need to pair again.",
  "Oyun profilleri okunamadı.": "Couldn't read game profiles.",
  "PS5 görüntü alanı hazır değil.": "The PS5 video area isn't ready.",
  "PS5 karesini alamadım. Remote Play görüntüsü açıkken yeniden dene.":
      "Couldn't capture a PS5 frame. Try again with Remote Play video visible.",
  "PS5 ekran görüntüsü uygulama alanına kaydedilemedi.":
      "Couldn't save the PS5 screenshot to app storage.",
  "Kayıtlı ekran görüntüsü bulunamadı.": "Saved screenshot not found.",
  "Altyazı ayarları okunamadı.": "Couldn't read subtitle settings.",
  "Altyazı ayarları kaydedilemedi.": "Couldn't save subtitle settings.",
  "Oyun seçimi kaydedilemedi.": "Couldn't save game selection.",
  "Oyun çeviri dosyası okunamadı.": "Couldn't read the game translation file.",
  "Model C için 64-bit ARM Android gerekiyor.":
      "Model C requires 64-bit ARM Android.",
  "Model klasörü oluşturulamadı.": "Couldn't create the model folder.",
  "{0} dosyası eksik veya boyutu doğrulanamadı.":
      "File {0} is missing or its size couldn't be verified.",
  "{0} dosyasının SHA-256 doğrulaması başarısız.":
      "SHA-256 verification failed for {0}.",
  "Eski {0} dosyası değiştirilemedi.": "Couldn't replace the old {0} file.",
  "{0} dosyası kaydedilemedi.": "Couldn't save file {0}.",
  "HPLT model paketi doğrulanamadı.": "Couldn't verify the HPLT model pack.",
  "Bu çevrimdışı dil modeli henüz desteklenmiyor.":
      "This offline language model isn't supported yet.",
  "Dil seçimi okunamadı.": "Couldn't read the language selection.",
  "Bu çevrimdışı dil henüz sunulmuyor.":
      "This offline language isn't available yet.",
  "İndirilen model doğrulanamadı.": "Couldn't verify the downloaded model.",
  "Çevrimdışı model dosyaları beklenen dil modeliyle uyuşmuyor.":
      "Offline model files don't match the expected language model.",
  "Çevrimdışı model dosyaları eksik veya sürümleri uyuşmuyor.":
      "Offline model files are missing or their versions don't match.",
  "Çevrimdışı dil modeli indirilemedi.":
      "Couldn't download the offline language model.",
  "Kaynak ve hedef dil seçimini kontrol et.":
      "Check the source and target language selections.",
  "Çeviri dil paketleri indirilemedi. İnternet bağlantını kontrol et.":
      "Couldn't download translation language packs. Check your internet connection.",
  "Bu çeviri dili desteklenmiyor.":
      "This translation language isn't supported.",
  "Dil paketi indirilemedi. İnternet bağlantını kontrol edip yeniden dene.":
      "Couldn't download the language pack. Check your internet connection and try again.",
  "PSN yönlendirme kodu geçersiz.": "Invalid PSN redirect code.",
  "PSN hesabı zaten doğrulanıyor.":
      "PSN account verification is already in progress.",
  "Doğrulama için uygulamayı yeniden aç.": "Reopen the app to verify.",
  "PSN hesabı doğrulanamadı.": "Couldn't verify the PSN account.",
  "Hesap doğrulama sunucusundan yanıt alınamadı. Tekrar dene.":
      "No response from the account verification server. Try again.",
  "Hesap doğrulama sunucusunun TLS sertifikası doğrulanamadı.":
      "Couldn't verify the account server's TLS certificate.",
  "PSN hesabı doğrulanamadı. Giriş akışını yeniden başlatıp tekrar dene.":
      "Couldn't verify the PSN account. Restart sign-in and try again.",
  "Güvenlik doğrulaması açılamadı. Android System WebView'i kontrol edip tekrar dene.":
      "Couldn't open security verification. Check Android System WebView and try again.",
  "Bir Remote Play oturumu zaten açık.":
      "A Remote Play session is already active.",
  "Kayıtlı PS5 bilgileri okunamadı. Yeniden PS5 eşleştirmen gerekebilir.":
      "Couldn't read saved PS5 details. You may need to pair your PS5 again.",
  "Önce bir PS5'i kaydet.": "Register a PS5 first.",
  "Arka plan çeviri servisi başlatılamadı.":
      "Couldn't start the background translation service.",
  "PS5 bağlantısı iptal edildi.": "PS5 connection was canceled.",
  "Chiaki oturumu başlatılamadı: {0}": "Couldn't start Chiaki session: {0}",
  "Remote Play oturumu başlatılamadı.":
      "Couldn't start the Remote Play session.",
  "Chiaki oturumu kapatılamadı: {0}": "Couldn't close Chiaki session: {0}",
  "Remote Play oturumu kapatılırken hata oluştu.":
      "An error occurred while closing Remote Play.",
  "Yerel ağ keşfi başlatılamadı: {0}":
      "Couldn't start local network discovery: {0}",
  "Bildirim izni isteği tamamlanamadı.":
      "Couldn't complete the notification permission request.",
  "Çeviri modeli hazır değil": "Translation model isn't ready",
  "OCR kapalı": "OCR is off",
  "Önceki OCR karesi hâlâ işleniyor":
      "The previous OCR frame is still processing",
  "Video karesi henüz hazır değil": "Video frame isn't ready yet",
  "OCR alanı boş": "OCR area is empty",
  "Video karesi işlenemedi": "Couldn't process video frame",
  "Seçili alanda metin bulunamadı": "No text found in the selected area",
  "OCR işlenemedi: {0}": "OCR processing failed: {0}",
  "OCR hatası": "OCR error",
  "Çeviri hazırlanıyor": "Preparing translation",
  "Çevrildi": "Translated",
  "Çeviri başarısız": "Translation failed",
  "Yerel çeviri paketi açılamadı": "Couldn't open the local translation pack",
  "HPLT modeli açılamadı": "Couldn't open the HPLT model",
  "HPLT çevirisi hazırlanıyor": "Preparing HPLT translation",
  "Çevrildi · HPLT": "Translated · HPLT",
  "HPLT çevirisi başarısız": "HPLT translation failed",
  "Çeviri için aktif deneme veya Premium gerekiyor.":
      "An active trial or Premium is required to translate.",
  "Satın alma kontrolü devam ediyor.": "Purchase verification is in progress.",
  "Hesap değişti.": "Account changed.",
  "Satın alma durumu alınamadı. İnternete bağlanıp tekrar dene.":
      "Couldn't retrieve purchase status. Connect to the internet and try again.",
  "Erişim kontrolü devam ediyor.": "Access verification is in progress.",
  "Deneme durumu alınamadı. Google girişini ve internet bağlantını kontrol et.":
      "Couldn't retrieve trial status. Check Google sign-in and your internet connection.",
  "Çeviri beklemede": "Translation waiting",
  "İlk video karesi henüz alınmadı. Bildirim açık kalıyor.":
      "Waiting for the first video frame. The notification stays active.",
  "Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek.":
      "No new video frames. Translation will resume when video returns.",
  "Çeviri çalışıyor": "Translation running",
  "Menüye dönmek için dokun.": "Tap to return to the menu.",
  "Çeviri durumu": "Translation status",
  "Remote Play altyazı çevirisi": "Remote Play subtitle translation",
  "PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun.":
      "PS5 stays connected in the background. Tap to return to the menu.",
  "Remote Play oturumu": "Remote Play session",
  "Durdur": "Stop",
  // Reviewed FAQ and setup guide messages.
  "PS5’im bulunmuyor veya bağlanmıyor. Ne yapmalıyım?":
      "My PS5 cannot be found or will not connect. What should I do?",
  "PS5 bağlı görünüyor ama telefondaki görüntü siyah. Ne yapmalıyım?":
      "My PS5 appears connected, but the phone preview is black. What should I do?",
  "Mobil görüntüyü gizlediysen Görüntüyü göster’e dokun. Ana sayfada olmak veya önizlemeyi gizlemek çeviriyi durdurmaz. Önizleme açıkken de görüntü yoksa PS5 kartından Remote Play’e dön; bağlantı veya görüntü yenileniyorsa bekle. Sorun sürerse çeviriyi durdurup yeniden başlat. PS5’te bağlantı bildirimi görünmesi tek başına video akışının hazır olduğunu göstermez.":
      "If you hid the mobile preview, tap Show picture. Returning to the home screen or hiding the preview does not stop translation. If the visible preview is still blank, return to Remote Play from the PS5 card and wait while the connection or picture recovers. If needed, stop translation and start again. A connection notification on the PS5 alone does not mean the video stream is ready.",
  "Uygulamadaki PS5 görüntüsü nereden geliyor?":
      "Where does the PS5 picture in the app come from?",
  "Telefondaki görüntü PS5’ten Remote Play ile alınan canlı akıştır. OCR, bu görüntüde seçtiğin alanlardaki metni okur. TV’de PS5’in HDMI girişini izlersin; çevrilen altyazıyı Android TV uygulaması bu görüntünün üzerinde gösterir.":
      "The phone receives a live Remote Play stream from your PS5. OCR reads the text inside the areas you select in that picture. On the TV, you watch the PS5 HDMI input; the Android TV app displays translated subtitles over that picture.",
  "Altyazıları PS5’in HDMI görüntüsünde göstermek için ne gerekli?":
      "What do I need to show subtitles over the PS5 HDMI picture?",
  "Telefon uygulaması, PS5 ve OyunÇevirmeni TV uygulamasını çalıştırabilen bir Android TV gerekir. TV uygulamasına diğer uygulamaların üzerinde gösterim izni ver, telefonu TV ile eşleştir ve telefonda çeviriyi başlat. TV’de altyazı gösterimi açık olmalı. Sonra PS5’in bağlı olduğu HDMI girişine geç. HDMI üzerinde gösterim desteği TV’nin sistemine bağlıdır.":
      "You need the phone app, a PS5, and an Android TV that can run Console Game Translator TV. Grant the TV app permission to display over other apps, pair your phone with the TV, and start translation on the phone. Subtitle display must be enabled on the TV. Then switch to the PS5 HDMI input. Overlay support over HDMI depends on the TV system.",
  "Telefon oyun görüntüsünü TV’ye gönderiyor mu?":
      "Does my phone send gameplay video to the TV?",
  "Hayır. Oyun görüntüsü PS5’in HDMI bağlantısından gelir. Telefon, Remote Play görüntüsünü metni okumak için kullanır; TV’ye çevrilmiş altyazı metnini ve görünüm ayarlarını gönderir. TV uygulaması bu metni ayrı bir katmanda gösterir.":
      "No. Gameplay comes from the PS5 HDMI connection. Your phone uses the Remote Play picture to read text and sends translated subtitle text and appearance settings to the TV. The TV app displays that text in a separate overlay.",
  "Uygulama arka plandayken veya telefonun ekranı kapalıyken çeviri devam eder mi?":
      "Does translation continue in the background or with the phone screen off?",
  "Evet. Çeviriyi Başlat’tan sonra Remote Play ve OCR arka planda çalışır; uygulama ana sayfaya döner. Başka bir uygulamaya geçebilir veya ekranı kapatabilirsin. Bildirimlere izin vererek çeviri durumunu takip edebilirsin. Kesinti olursa uygulamaya dönüp PS5 ve TV bağlantısını kontrol et; telefonun pil ayarlarında uygulamanın arka plan çalışmasını kısıtlamadığından emin ol. Zorla durdurma işlemi oturumu sonlandırır.":
      "Yes. After Start Translation, Remote Play and OCR run in the background and the app returns to its home screen. You can use another app or turn off the screen. Allow notifications to follow translation status. If translation stops updating, return to the app and check the PS5 and TV connections, and make sure the phone battery settings allow background activity. Force-stopping the app ends the session.",
  "Çeviriyi Başlat’a bastığımda neden başlamıyor?":
      "Why does translation not start when I tap Start Translation?",
  "PS5 kaydı hazır, Android TV bağlı ve seçili modelin dil paketleri indirilmiş olmalı. Ayrıca Google hesabınla giriş yapıp kullanılabilir deneme süresine veya Premium erişime sahip olmalısın. Ekrandaki hata mesajına göre eksik adımı tamamla. PS5 yeniden bağlanıyorsa bekle; başarısız olursa bağlantıları kontrol edip tekrar dene.":
      "Your PS5 registration must be ready, Android TV connected, and the selected model language packs downloaded. You also need to sign in with Google and have remaining trial time or Premium access. Complete any missing step described in the error message. If the PS5 is reconnecting, wait; if it fails, check the connections and try again.",
  "Altyazılar TV’de görünmüyor. Neleri kontrol etmeliyim?":
      "Subtitles are not appearing on the TV. What should I check?",
  "Telefondaki Android TV kartında Bağlı yazdığını ve çevirinin çalıştığını kontrol et. TV uygulamasında İzin ver ile üstte gösterim iznini ver; izin zaten açıksa Altyazıyı aç / yenile’yi kullan. Altyazılar duraklatılmışsa Altyazıları sürdür’e bas. Oyundaki metin sarı OCR alanında olmalı. TV’yi PS5’in HDMI girişine al; sorun sürerse TV uygulamasını yeniden açıp bağlantı durumuna bak.":
      "Check that the phone Android TV card says Connected and translation is running. In the TV app, use Grant permission to allow overlays; if already allowed, use Open / refresh subtitles. If paused, select Resume subtitles. The game text must be inside the yellow OCR area. Switch the TV to the PS5 HDMI input. If needed, reopen the TV app and check its connection status.",
  "OCR metni yanlış okuyor veya geç algılıyor. Ne yapabilirim?":
      "OCR reads text incorrectly or detects it slowly. What can I do?",
  "Altyazı → Altyazı görünümü bölümünde sarı OCR alanını yalnızca okunacak metni tam kapsayacak şekilde ayarla. Konuşma altyazılarında diyalog filtresini deneyebilir, görev ve menü yazılarında kapalı tutabilirsin. Ön işleme ve ölçek ayarları her OCR alanı için ayrıdır; küçük yazıda 1,5× veya 2× ölçeği dene. Oyundaki altyazı arka planını açmak ve yazıyı büyütmek de okumayı iyileştirebilir.":
      "Open Subtitles → Subtitle appearance and adjust the yellow OCR area to contain only the complete text you want to read. Try the dialogue filter for spoken subtitles; leave it off for quest and menu text. Preprocessing and scale settings are separate for each OCR area. Try 1.5× or 2× for small text. Enabling the game subtitle background and increasing its text size may also improve recognition.",
  "İstediğim dil neden kaynak veya hedef listesinde görünmüyor?":
      "Why is my language missing from the source or target list?",
  "Dil menüleri seçili modelin desteklediği tüm dilleri gösterir; indirilmemiş olanlar “indirilmedi” olarak işaretlenir. Dili seçtikten sonra altındaki İndir’e dokun veya Dilleri görüntüle ve indir’den paketi indir. Model A’da kaynak dil İngilizcedir; hedef dil paketini seçersin. Model B’de kaynak ve hedef paketleri ayrı gerekir. Bir modelin listesinde bulunmayan dil için diğer modelin desteklediği dilleri kontrol et.":
      "Language menus show every language the selected model supports; languages not downloaded yet are marked “not downloaded”. After selecting one, tap Download below it or download the pack from View and download languages. Model A uses English as its source and a selected target pack. Model B needs separate source and target packs. If a model does not list a language, check the languages supported by the other model.",
  "Model A ve Model B arasındaki fark nedir?":
      "What is the difference between Model A and Model B?",
  "Model A daha yavaş çalışır ancak daha doğru ve kaliteli çeviriler sunar. Model B daha hızlıdır; çevirileri zaman zaman daha az isabetli olabilir. Kalite önceliğinse Model A’yı, hız önceliğinse Model B’yi tercih edebilirsin.":
      "Model A is slower but provides more accurate, higher-quality translations. Model B is faster, but its translations can be less accurate. Choose Model A when quality matters most, or Model B when speed is your priority.",
  "Oyunlar sekmesindeki Oyun Kütüphanesi ne işe yarar?":
      "What is the Game Library in the Games tab for?",
  "Oyun Kütüphanesi, oyununa özel hazır çevirilerle hikâyeyi daha rahat takip etmene yardımcı olur. En iyi deneyim için oyunun listede varsa Oyunlar sekmesindeki Oyun Kütüphanesi bölümünden seç.":
      "The Game Library helps you follow the story more easily with prepared translations for your game. For the best experience, select your game from the Game Library in the Games tab if it is listed.",
  "Uygulamaya döndüğümde PS5’i yeniden kaydetmem gerekir mi?":
      "Do I need to register my PS5 again when I return to the app?",
  "Hayır. Oturum sürüyorsa mevcut Remote Play bağlantısı kullanılır. Beklenmedik kopmalarda uygulama yeniden bağlanmayı dener; PS5 kartında yeniden bağlanma veya görüntü yenileme durumunu görebilirsin. Denemeler sonuç vermezse konsolun ve ağın açık olduğunu kontrol edip çeviriyi tekrar başlat. PS5’i listeden kaldırmadığın sürece tekrar kayıt gerekmez.":
      "No. An active session reuses the existing Remote Play connection. After an unexpected disconnect, the app attempts to reconnect; the PS5 card can show reconnection or picture recovery status. If retries fail, check the console and network and start translation again. You do not need to register again unless you removed the PS5 from the list.",
  "Çeviriyi durdurunca PS5 kaydı veya TV eşleştirmesi silinir mi?":
      "Does stopping translation delete my PS5 registration or TV pairing?",
  "Hayır. Çeviriyi Durdur, Remote Play ve çeviri akışını durdurup TV’deki mevcut altyazıyı temizler. Kayıtlı PS5, TV eşleştirmesi, dil paketleri ve altyazı ayarları korunur. PS5’i listeden kaldırmak ayrı bir işlemdir; TV eşleştirmesi de TV uygulamasındaki sıfırlama işlemiyle ayrıca yenilenir.":
      "No. Stop Translation stops Remote Play and translation and clears the current TV subtitle. Your registered PS5, TV pairing, language packs, and subtitle settings are kept. Removing the PS5 from the list is a separate action. TV pairing can be reset separately in the TV app.",
  "TV eşleştirme kodu veya bağlantısı çalışmıyor. Ne yapmalıyım?":
      "The TV pairing code or connection is not working. What should I do?",
  "İlk eşleştirmede TV uygulamasını aç; TV ve telefonu aynı yerel ağa bağla. TV’yi ağda bul ile TV’yi seç veya ekrandaki adresi elle gir, ardından güncel 6 haneli kodu kullan. Kimlik doğrulama ekranı açılırsa değeri TV’deki Güvenli bağlantı kimliği ile karşılaştır. Daha önce eşleşmiş TV bağlanmıyorsa TV uygulamasını yeniden açıp tekrar dene; eşleştirme sıfırlandıysa yeniden eşleştir.":
      "For initial pairing, open the TV app and connect both devices to the same local network. Use Find TV on network or enter the displayed address manually, then use the current 6-digit code. If identity verification appears, compare it with the Secure connection identity shown on the TV. If a previously paired TV will not connect, reopen the TV app and retry. Pair again if pairing was reset.",
  "Çeviri için internet gerekli mi?":
      "Does translation require an internet connection?",
  "OCR ve indirilmiş modellerle metin çevirisi telefonda yapılır; metin çevirisi için buluta gönderilmez. Ancak ilk kurulum, Google/PSN girişi, dil veya Oyun Kütüphanesi üzerinden çeviri indirme, erişim ve satın alma doğrulamaları için internet gerekir. Kullanım sırasında telefon, PS5 ve TV’nin aynı yerel ağdaki bağlantısı sürmelidir; uygulamanın bütünü için tamamen çevrimdışı çalışma garantisi yoktur.":
      "OCR and translation with downloaded models run on your phone; text is not sent to the cloud for translation. Internet is needed for initial setup, Google/PSN sign-in, language downloads or translation downloads from the Game Library, and access and purchase verification. During use, your phone, PS5, and TV must stay connected on the same local network. Fully offline operation of the entire app is not guaranteed.",
  'TV’de Play Store’dan **Oyun Çevirmeni TV**’yi kur. TV İngilizceyse **Console Game Translator TV** ara. En güncel sürüm her zaman sitede.':
      'Install **Console Game Translator TV** from the Play Store on your TV. The latest version is always on our website.',
  'TV ve telefon aynı Wi-Fi ağında olsun; TV uygulamasını aç.':
      'Keep the TV and phone on the same Wi-Fi network and open the TV app.',
  'TV’yi ağda bul’a dokun ya da TV ekranındaki adresi yaz.':
      'Tap Find TV on network or enter the address shown on the TV.',
  'TV ekranındaki 6 haneli kodu girip eşleştir.':
      'Enter the 6-digit code shown on the TV and pair.',
  'Google Play’de aç': 'Open in Google Play',
  'Siteden indir': 'Download from website',
  'Seçili oyunun çeviri paketi {0}, çeviri dili ise {1}. Oyunun kendi çevirileri kullanılmayacak; oyunu {1} paketiyle yeniden seç ya da çeviri dilini değiştir.':
      'The selected game\'s translation pack is {0}, but the translation language is {1}. The game\'s own translations will not be used; select the game again with its {1} pack or change the translation language.',
  'Oyun paketinin dili farklı':
      'The game pack\'s language is different',
  "Oyunda renksiz yazılan adlar için sabit renk":
      "Fixed color for names the game writes without a color",
  "Özel ad rengi seç":
      "Choose custom name color",
  "Sabit renk yok":
      "No fixed color",
  "Türkçe seslendirme":
      "Turkish voice-over",
  "Seslendirme yalnız çeviri dili Türkçeyken çalışır.":
      "Voice-over works only when the translation language is Turkish.",
  "Telefonda Türkçe ses bulunamadı. Metin okuma ayarlarından Türkçe ses paketini indir.":
      "No Turkish voice was found on the phone. Download the Turkish voice pack in text-to-speech settings.",
  "Türkçe ses paketini aç":
      "Open Turkish voice pack",
  "Adı tanınmayan karakterlerin sesi":
      "Voice for characters with unrecognized names",
  "Erkek":
      "Male",
  "Kadın":
      "Female",
  "Dinle":
      "Listen",
  "GTA 6 telefonunu çevir":
      "Translate the GTA 6 phone",
  "Telefon çevirisi nerede gösterilsin?":
      "Where should the phone translation appear?",
  "Telefonun üzerinde":
      "On the phone",
  "Telefonun yanında":
      "Beside the phone",
  "Çalışması için TV uygulaması en az {0} sürümü olmalı.":
      "Requires TV app version {0} or later.",
  "Siteden indir / güncelle":
      "Download / update from website",
  "TV adresini kontrol et.":
      "Check the TV address.",
  "TV’de izin bekleniyor: “USB hata ayıklamaya izin verilsin mi?” penceresinde “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.":
      "Waiting for the TV: in the “Allow USB debugging?” window, tick “Always allow from this computer” and press Allow.",
  "Yeni TV uygulaması indiriliyor…":
      "Downloading the new TV app…",
  "TV’ye gönderiliyor…":
      "Sending to the TV…",
  "TV’ye kuruluyor…":
      "Installing on the TV…",
  "TV uygulaması açılıyor…":
      "Opening the TV app…",
  "TV uygulaması güncellendi. Telefon birkaç saniye içinde TV’ye yeniden bağlanır.":
      "The TV app was updated. The phone reconnects to the TV in a few seconds.",
  "TV’ye ulaşılamadı. TV’de Geliştirici seçenekleri → USB hata ayıklama açık mı, TV adresi doğru mu ve telefonla TV aynı ağda mı kontrol et.":
      "Could not reach the TV. Check that Developer options → USB debugging is on, the TV address is right and the phone and TV are on the same network.",
  "TV izin vermedi. Tekrar dene ve TV’de çıkan pencerede İzin ver’e bas.":
      "The TV did not allow it. Try again and press Allow in the window on the TV.",
  "TV’deki izin penceresine yanıt verilmedi. Tekrar dene; pencere çıkınca İzin ver’e bas.":
      "No answer in the TV’s permission window. Try again and press Allow when the window appears.",
  "Bu TV yalnız kablosuz hata ayıklama eşleştirmesiyle bağlanıyor; bu yöntem henüz desteklenmiyor. TV uygulamasını siteden indirip kurabilirsin.":
      "This TV connects only through wireless debugging pairing, which is not supported yet. You can download and install the TV app from the website.",
  "Yeni TV uygulaması indirilemedi. İnternet bağlantını kontrol edip tekrar dene.":
      "Could not download the new TV app. Check your internet connection and try again.",
  "İndirilen dosya doğrulanamadı. Tekrar dene.":
      "The downloaded file could not be verified. Try again.",
  "Dosya TV’ye gönderilemedi. TV’de yeterli boş yer olduğundan emin olup tekrar dene.":
      "Could not send the file to the TV. Make sure the TV has enough free space and try again.",
  "TV’deki uygulama başka bir imzayla kurulmuş (eski bir site sürümü olabilir). TV’den Oyun Çevirmeni TV’yi bir kez kaldırıp tekrar dene.":
      "The app on the TV was installed with a different signature (maybe an old website build). Uninstall Console Game Translator TV from the TV once and try again.",
  "TV’de bu sürümden daha yeni bir TV uygulaması kurulu.":
      "A newer TV app than this version is installed on the TV.",
  "TV’de yeterli boş yer yok.":
      "The TV does not have enough free space.",
  "TV uygulaması kurulamadı ({0}).":
      "The TV app could not be installed ({0}).",
  "Bu TV’nin işlemcisine uygun TV uygulaması yok ({0}).":
      "There is no TV app for this TV’s processor ({0}).",
  "Güncelleme iptal edildi.":
      "Update cancelled.",
  "TV ile bağlantı koptu. Tekrar dene.":
      "The connection to the TV was lost. Try again.",
  "TV uygulamasını güncelle":
      "Update TV app",
  "Yeni sürüm: {0}. TV’deki sürüm 1.0.7 veya daha eski.":
      "New version: {0}. The TV has 1.0.7 or older.",
  "Yeni sürüm: {0}. TV’deki sürüm: {1}.":
      "New version: {0}. TV version: {1}.",
  "TV’de bir kez yapılacaklar":
      "One-time steps on the TV",
  "TV’de Ayarlar → Sistem → Hakkında’ya gir (bazı TV’lerde Ayarlar → Cihaz Tercihleri → Hakkında).":
      "On the TV, go to Settings → System → About (on some TVs Settings → Device Preferences → About).",
  "“Android TV OS derlemesi” (ya da “Derleme”) satırına art arda 7 kez bas. “Artık geliştiricisiniz” yazısı çıkar.":
      "Press the “Android TV OS build” (or “Build”) row 7 times in a row. “You are now a developer” appears.",
  "Geri dön, Sistem (ya da Cihaz Tercihleri) → Geliştirici seçenekleri’ni aç ve “USB hata ayıklama”yı aç. Listede “Ağ üzerinden hata ayıklama” varsa onu da aç.":
      "Go back, open System (or Device Preferences) → Developer options and turn on “USB debugging”. If the list has “Network debugging”, turn that on too.",
  "Aşağıdaki Güncelle’ye bas. TV’de “USB hata ayıklamaya izin verilsin mi?” penceresi çıkınca “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.":
      "Press Update below. When “Allow USB debugging?” appears on the TV, tick “Always allow from this computer” and press Allow.",
  "Ayarların, eşleştirmen ve dil seçimin korunur. USB hata ayıklamayı açık bırakırsan sonraki güncellemeler tek dokunuşla olur.":
      "Your settings, pairing and language choice are kept. If you leave USB debugging on, future updates take one tap.",
  "TV adresi":
      "TV address",
  "Eşleşmiş TV’nin adresi otomatik yazılır. Gerekirse TV’de Ayarlar → Ağ’daki IP adresini gir.":
      "The paired TV’s address is filled in automatically. If needed, enter the IP address from Settings → Network on the TV.",
  "Güncelle":
      "Update",
  "Olmazsa: siteden indirip kendin kur":
      "If it does not work: download it from the website and install it yourself",
  "TV uygulaması güncellendi":
      "TV app updated",
  "TV uygulamasının yeni sürümü ({0}) çıktı. Yeni özelliklerin TV’de çalışması için güncelle. Telefondan güncelleyebilirsin; ayarların ve eşleştirmen korunur.":
      "A new version of the TV app ({0}) is out. Update it so new features work on the TV. You can update it from the phone; your settings and pairing are kept.",
  "Sonra":
      "Later",
  "TV uygulamasının yeni sürümü var ({0}).":
      "A new version of the TV app is available ({0}).",
  "TV uygulaması kuruldu ve TV’de açıldı. Şimdi TV’deki eşleştirme kodunu gir.":
      "The TV app is installed and open on the TV. Now enter the pairing code shown on the TV.",
  "Kur":
      "Install",
  "TV’nin IP adresini öğren: TV’de Ayarlar → Ağ ve İnternet → bağlı olduğun Wi-Fi ağına gir, IP adresi orada yazar.":
      "Find the TV’s IP address: on the TV, go to Settings → Network & Internet → the Wi-Fi network you are on; the IP address is shown there.",
  "Aşağıya TV’nin IP adresini yazıp Kur’a bas. TV’de “USB hata ayıklamaya izin verilsin mi?” penceresi çıkınca “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.":
      "Type the TV’s IP address below and press Install. When “Allow USB debugging?” appears on the TV, tick “Always allow from this computer” and press Allow.",
  "TV uygulamasını uzaktan kur":
      "Install TV app remotely",
  "Kurulumdan sonra TV uygulaması açılır ve eşleştirme kodunu gösterir. USB hata ayıklamayı açık bırakırsan güncellemeler de telefondan tek dokunuşla olur.":
      "After installing, the TV app opens and shows the pairing code. If you leave USB debugging on, updates also take one tap from the phone.",
  "TV’de Ayarlar → Ağ ve İnternet’te yazan IP adresini gir. Telefon ile TV aynı Wi-Fi ağında olmalı.":
      "Enter the IP address shown in Settings → Network & Internet on the TV. The phone and TV must be on the same Wi-Fi network.",
  "Önce TV uygulamasını kur":
      "First install the TV app",
  "**Oyun Çevirmeni TV**’yi telefondan uzaktan kurabilirsin. TV’de bir kez **USB hata ayıklama**yı açman yeterli, gerisini telefon yapar.":
      "You can install **Console Game Translator TV** remotely from your phone. Just turn on **USB debugging** on the TV once; the phone does the rest.",
  "Uzaktan kur":
      "Install remotely",
  "TV ile telefon aynı Wi-Fi ağında olsun.":
      "The TV and phone should be on the same Wi-Fi network.",
  "Aşağıda TV’yi ağda bul’a bas ve TV’ni seç (bulunamazsa IP adresini elle yaz), sonra Kur’a bas. TV’de “USB hata ayıklamaya izin verilsin mi?” penceresi çıkınca “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.":
      "Press Find TV on network below and choose your TV (if it is not found, type its IP address), then press Install. When “Allow USB debugging?” appears on the TV, tick “Always allow from this computer” and press Allow.",
  "TV bulunamazsa TV’de Ayarlar → Ağ ve İnternet → bağlı olduğun Wi-Fi ağında yazan IP adresini gir.":
      "If the TV is not found, enter the IP address shown on the TV in Settings → Network & Internet → the Wi-Fi network you are on.",
  "Ağ taranıyor…":
      "Scanning the network…",
  "TV bulunamadı. USB hata ayıklamanın açık olduğundan emin olup tekrar dene ya da TV’nin IP adresini aşağıya elle yaz.":
      "No TV found. Make sure USB debugging is on and try again, or type the TV’s IP address below.",
  "Bulunan cihazlar, seçmek için dokun:":
      "Devices found, tap to choose:",
  "Ekran yazılarını otomatik çevir":
      "Translate screen text automatically",
  "Neler çevrilsin?":
      "What should be translated?",
  "Görev ve hedef yazısı":
      "Objective and mission text",
  "Yardım kutuları ve tuş ipuçları":
      "Help boxes and button hints",
  "Diğer ekran yazıları":
      "Other screen text",
  "En fazla 9 OCR alanıyla çalışır; fazlası olunca ekran yazıları okunmaz.":
      "Works with up to 9 OCR areas; with more, screen text is not read.",
  "Menüler (duraklatma, harita, ayarlar)":
      "Menus (pause, map, settings)",
  "Menülerde Türkçeyi yanına yaz":
      "Write the translation beside menu text",
  "Oyunlar": "Games",
  "Yazı tipi, renk, boyut ve yeri": "Font, colour, size and position",
  "OCR alanları": "OCR areas",
  "OCR {0} ile birlikte taşı": "Move with OCR {0}",
  "OCR {0} tarama sıklığı": "OCR {0} scan rate",
  "Oyundaki yazıların okunduğu yerler": "Where the game's text is read",
  "Bu oyun için OCR alanları hazır.": "OCR areas are ready for this game.",
  "Göster": "Show",
  "Oyunun hazır yerleşimine dön": "Game's ready layout",
  "Oyunun hazır OCR alanları yerleştirildi.":
      "The game's ready OCR areas are in place.",
  "Geri al": "Undo",
  "Konuşmacı adını göster": "Show speaker name",
  "Altyazının başında, örneğin Joel:": "Before the subtitle, e.g. Joel:",
  "Oyundaki renkler": "Game colours",
  "Adlar ve renkli kelimeler oyundaki gibi": "Names and coloured words as in the game",
  "Ekran": "Screen",
  "Ekran yazıları": "Screen text",
  "Menüler, harita, görev ve yardım yazıları": "Menus, map, objectives and help text",
  "Çeviriler telefonun sesiyle okunur": "Translations are read aloud by the phone",
  "Altyazı, ekran yazıları ve oyuna özel ayarlar.": "Subtitle, screen text and game-specific settings.",
  "Oyuna özel": "Game-specific",
  "GTA 6 telefonu": "GTA 6 phone",
  "Yalnız GTA 6 seçiliyken çalışır": "Works only while GTA 6 is selected",
  "Altyazı alanları": "Subtitle areas",
  "OCR ipucu": "OCR tip",
  "Okuma": "Reading",
  "Yazı": "Text",
  "Arka plan": "Background",
  // iPhone (App Store, Sign in with Apple)
  "Satın alma sistemi bu cihazda kullanılamıyor.": "Purchases aren't available on this device.",
  "Apple hesabı doğrulanamadı. Hesabın silinmedi.": "Couldn't verify your Apple account. Your account wasn't deleted.",
  "App Store satın alımın bulundu ancak Premium erişimin doğrulanamadı. Yeniden ödeme yapma. Satın alımları geri yükle veya destekle iletişime geç.": "Your App Store purchase was found, but Premium access couldn't be verified. Don't pay again. Restore purchases or contact support.",
  "Uygulamada giriş yaptığın hesabı seçerek tekrar dene.": "Choose the account you signed in with in the app and try again.",
  "Hesabın doğrulanamadı. Tekrar giriş yapmayı dene.": "Couldn't verify your account. Try signing in again.",
  "Bu satın alım App Store hesabında zaten aktif. Satın alımları geri yükle.": "This purchase is already active on your App Store account. Restore purchases.",
  "Ödemen App Store onayı bekliyor. Tamamlandığında erişim durumunu yenile.": "Your payment is waiting for App Store approval. Refresh your access status once it's complete.",
  "Satın alım başka bir hesaba bağlı görünüyor. Satın aldığın Apple hesabını kontrol et veya destekle iletişime geç.": "This purchase seems to belong to another account. Check the Apple Account you bought it with or contact support.",
  "App Store bu hesapta satın almaya izin vermiyor. Ekran Süresi kısıtlamalarını ve mağaza hesabını kontrol et.": "The App Store doesn't allow purchases on this account. Check Screen Time restrictions and your store account.",
  "Uygulamadaki hesabın kalıcı olarak silinir ve oturumun kapatılır. Tekrarlanan denemeleri önleyen bitiş kaydı saklanır. Bu işlem App Store aboneliğini iptal etmez; aboneliğini iPhone Ayarlar › Apple Hesabı › Abonelikler’den yönetebilirsin.": "Your account in the app is permanently deleted and you're signed out. The end record that prevents repeated trials is kept. This doesn't cancel your App Store subscription; manage it in iPhone Settings › Apple Account › Subscriptions.",
  "Hesabın": "Your account",
  "Deneme ve hesap işlemleri için Apple veya Google hesabınla giriş yap.": "Sign in with your Apple or Google account for the trial and account actions.",
  "Apple ile giriş yap": "Sign in with Apple",
  "Giriş yöntemini seç": "Choose how to sign in",
  "App Store teklif kodu": "App Store offer code",
  "Önceki satın alımlarını App Store’dan geri getir.": "Restore your previous purchases from the App Store.",
  "Girişin tamamlandı. Ücretsiz denemen, Çeviriyi başlat düğmesine basıp Remote Play bağlantısı kurulduğunda başlayacak.": "You're signed in. Your free trial starts when you tap Start translation and the Remote Play connection is established.",
  "App Store denemen {0} tarihine kadar aktif. Ücret alınmasını istemiyorsan deneme bitmeden App Store’dan iptal et.": "Your App Store trial is active until {0}. If you don't want to be charged, cancel in the App Store before the trial ends.",
  "Premium aktif. Aboneliğini App Store’dan yönetebilirsin.": "Premium is active. You can manage your subscription in the App Store.",
  "App Store ile güvenli ödeme": "Secure payment with the App Store",
  "Son ödeme koşulları App Store ekranında gösterilir.": "Final payment terms are shown on the App Store screen.",
  "App Store aboneliğini yönet / iptal et": "Manage / cancel App Store subscription",
  "Deneme için giriş yap": "Sign in for the trial",
  "Apple veya Google hesabınızla {0} dakika ücretsiz deneyebilirsiniz.": "Try it free for {0} minutes with your Apple or Google account.",
  "{0} / {1}. Aboneliğin otomatik yenilenir; App Store’dan iptal edebilirsin.": "{0} / {1}. Your subscription renews automatically; you can cancel in the App Store.",
  "App Store deneme aboneliğin aktif. {0}{1}": "Your App Store trial subscription is active. {0}{1}",
  "Bu özellik iPhone sürümünde henüz yok.": "This feature isn't available on iPhone yet.",
  "Model C iPhone'da kullanılamıyor.": "Model C isn't available on iPhone.",
  "Deneme için Google veya Apple hesabınla giriş yap.": "Sign in with your Google or Apple account for the trial.",
  "Deneme durumu alınamadı. Hesap girişini ve internet bağlantını kontrol et.": "Couldn't get the trial status. Check your account sign-in and internet connection.",
  "Güvenlik doğrulaması açılamadı. Uygulamayı yeniden açıp tekrar dene.": "Couldn't open the security check. Reopen the app and try again.",
  "Remote Play karesi bekleniyor": "Waiting for the Remote Play picture",
  "Ekranı açmak için dokun": "Tap to turn the screen back on",
  "Arka planda sürdür (Resim içinde resim)": "Keep translating in the background (Picture in Picture)",
  "Bu cihaz Resim içinde resmi desteklemiyor. Oyun oynarken uygulamayı ekranda açık tut.": "This device does not support Picture in Picture. Keep the app open on the screen while you play.",
  "Uygulamadan çıkınca bu görüntü ve canlı altyazı küçük bir pencerede sürer, çeviri ve TV’ye gönderim devam eder. Küçük pencereyi kapatırsan iOS uygulamayı duraklatır.": "When you leave the app, this picture and the live subtitle continue in a small window, and translation and sending to the TV keep going. If you close the small window, iOS pauses the app.",
  "Oyun oynarken uygulamayı ekranda açık tut ya da bu ayarı aç. iOS, uygulama arka plana geçince bağlantıyı durdurur.": "Keep the app open on the screen while you play, or turn this setting on. iOS stops the connection when the app goes to the background.",
  "Küçük pencereyi aç": "Open small window",
  "Ekranı karart": "Dim screen",
  "En hızlı çeviri için ekranı karart. Telefon biraz daha ısınır, pil daha çabuk azalır. Kilitlersen çeviri sürer ama yavaşlayabilir.": "For the fastest translation, dim the screen. The phone gets a little warmer and the battery drains faster. If you lock it, translation keeps going but may slow down.",
  "Ekran kilitlenirse iOS çeviriyi durdurur. Ekranı karartınca çeviri sürer; dokununca ekran açılır.": "If the screen locks, iOS stops translation. With the screen dimmed, translation keeps going; tap to turn it back on.",
  "Uygulama arka plandayken ya da ekran kilitliyken iOS çeviriyi durdurdu. Remote Play yeniden bağlanıyor.": "iOS stopped translation while the app was in the background or the screen was locked. Remote Play is reconnecting.",
  // iPhone: no Model A, so the local model is "Yerel - Hızlı" (2026-12-06).
  "Yerel - Hızlı":
      "Local - Fast",
  "Yerel çeviri dilleri":
      "Local translation languages",
  "Yerel çeviri için seçili kaynak ve hedef dil paketlerini önce indir.":
      "Download the selected source and target packs for local translation first.",
  "Yerel - Hızlı ile yerel çeviri kullanılıyor.":
      "Using Local - Fast for local translation.",
  "Bu dil çifti için yerel paket yüklü değil. Yerel - Hızlı dil paketini indir. Önbellekteki çeviriler kullanılabilir.":
      "No local pack is installed for this language pair. Download a Local - Fast language pack. Cached translations remain available.",
  "Yerel paket açılamadı. Yerel - Hızlı dil paketini yeniden indir. Önbellekteki çeviriler kullanılabilir.":
      "The local pack could not be opened. Download the Local - Fast language pack again. Cached translations remain available.",
  "Gemini beklerken önce önbellek, ardından bu dil çifti için yüklü Yerel - Hızlı paketi kullanılır. Yerel paketleri Yerel - Hızlı’nın dil paketleri bölümünden indirebilirsin.":
      "While Gemini waits, cached translations are used first, then an installed Local - Fast pack for this language pair. Download local packs from Local - Fast’s language packs section.",
  "En fazla 5 anahtar ekleyebilirsin. Bir anahtar sınıra ulaşırsa hazır diğer anahtara geçilir; hepsi bekliyorsa önbellek ve yüklü yerel paketler kullanılır.":
      "You can add up to 5 keys. If one reaches its limit, another available key is used. When all keys are waiting, cached translations and installed local packs take over.",
  "Uygulama dili Yerel - Hızlı’nın hedef dilini otomatik ayarlar.":
      "The app language automatically sets Local - Fast’s target language.",
  "Dosya altyazı metinlerini içerir; API anahtarlarını ve hesap bilgilerini içermez. İçeri aktarma mevcut kayıtları birleştirir; ayarlarını değiştirmez. Yerel çeviri oturum önbelleği yedeğe dahil değildir.":
      "The file contains subtitle text, but no API keys or account details. Import merges saved entries without changing your settings. Local translation session caches are not included.",
  "Dil menüleri seçili modelin desteklediği tüm dilleri gösterir; indirilmemiş olanlar “indirilmedi” olarak işaretlenir. Dili seçtikten sonra altındaki İndir’e dokun veya Dilleri görüntüle ve indir’den paketi indir. Kaynak ve hedef dil paketleri ayrı gerekir. Bir modelin listesinde bulunmayan dil için diğer modellerin desteklediği dilleri kontrol et.":
      "Language menus show every language the selected model supports; languages not downloaded yet are marked “not downloaded”. After selecting one, tap Download below it or download the pack from View and download languages. Source and target language packs are needed separately. If a model does not list a language, check the languages supported by the other models.",
  "DeepL {0} dilini desteklemiyor. Bu dile DeepL ile çeviri yapılmaz; başka bir model seç ya da hedef dili değiştir.":
      "DeepL does not support {0}. DeepL will not translate into this language; choose another model or change the target language.",
  "DeepL seçilen hedef dile çeviri yapmıyor. Çeviri yapılmadı; başka bir model ya da hedef dil seç.":
      "DeepL does not translate into the selected target language. Nothing was translated; choose another model or target language.",
  "LG TV'de gösterilmez.":
      "Not shown on LG TVs.",
  "Samsung TV'de çalışması için TV uygulaması en az {0} sürümü olmalı.":
      "Needs Samsung TV app {0} or later.",
  // Dublaj (voice packs).
  "Dublaj":
      "Dubbing",
  "Altyazı + Dublaj":
      "Subtitles + dubbing",
  "Dublaj indiriliyor: %{0}. Bitene kadar altyazı çalışır, sonra ses kendiliğinden başlar.":
      "Downloading dubbing: {0}%. Subtitles work until it finishes, then the voices start on their own.",
  "Dublajı güncelle ({0} MB)":
      "Update dubbing ({0} MB)",
  "Dublajı indir ({0} MB)":
      "Download dubbing ({0} MB)",
  "Karakterlere özel seslendirme; aylık, yıllık ve süresiz Premium’a dahil.":
      "A voice for each character, included with monthly, yearly and lifetime Premium.",
  "Aylık plana geç":
      "Switch to a monthly plan",
  "Dublaj aylık, yıllık ve süresiz planlarda. Haftalık planda altyazı çevirisi aynen devam eder.":
      "Dubbing comes with the monthly, yearly and lifetime plans. On the weekly plan, subtitle translation works as before.",
  "Dublaj için planını yükselt":
      "Upgrade your plan for dubbing",
  "Süresiz planı alırsan haftalık aboneliğini mağazadan iptal etmeyi unutma.":
      "If you buy the lifetime plan, remember to cancel your weekly subscription in the store.",
  "Dublaj hariç":
      "Dubbing not included",
  "Dublaj dahil":
      "Dubbing included",
  "Dublaj dili":
      "Dubbing language",
  "Arapça":
      "Arabic",
  "{0} dublaj":
      "{0} dubbing",
  "Bu dil için henüz dublaj yok.":
      "No dubbing for this language yet.",
  "{0} dk":
      "{0} min",
  "{0} sa {1} dk":
      "{0} h {1} min",
  "Premium ile aç":
      "Unlock with Premium",
  "Hazırlanıyor %{0}":
      "Preparing {0}%",
  "İndiriliyor %{0}":
      "Downloading {0}%",
  "Dublajı indirmek için hesabınla giriş yap.":
      "Sign in to your account to download dubbing.",
  "Çok fazla deneme oldu. Biraz sonra tekrar dene.":
      "Too many attempts. Try again in a little while.",
  "Dublaj indirilemedi. Bağlantını kontrol edip tekrar dene.":
      "Dubbing could not be downloaded. Check your connection and try again.",
  "Premium’un doğrulanamadı. Biraz sonra tekrar dene; sürerse bize yaz.":
      "Your Premium could not be verified. Try again in a little while; if it keeps happening, contact us.",
  "Parlak kenarlı arka plan":
      "Background with a glossy edge",
  "Seslendirilen satırları boş kutuyla kapat":
      "Cover voiced lines with an empty box",
  "Dublaj sesi TV'den gelsin":
      "Play dubbing on the TV",
  "Android TV uygulamasıyla; kapalıysa ses bu cihazdan gelir":
      "With the Android TV app; when off, the voice plays on this device",
  "Dublaj ses seviyesi: %{0}":
      "Dubbing volume: {0}%",
  "Oyunun sesi değişmez; dublaj öne çıkıyorsa kıs.":
      "The game's own sound is unchanged; turn this down if the dubbing is too loud.",
  "Çeviri":
      "Translation",
  "Dublaj + Çeviri":
      "Dubbing + Translation",
  "Çeviriyi gösterme":
      "Hide translation",
  "Seslendirilen satırın yalnız sesi gelir.":
      "Voiced lines are only heard.",
  "Varsayılana döndür (%{0})":
      "Reset to default ({0}%)",
  "Arka plan stili":
      "Background style",
  "Düz":
      "Flat",
  "Parlak kenarlı":
      "Glossy edge",
  "Kutup ışığı":
      "Northern lights",
  "Düz stil İngilizcenin üstünü hep tam kapatır; saydamlık için başka bir stil seç.":
      "The flat style always covers the English completely; for transparency choose another style.",
  "İpucu: oyunun ses ayarlarından yalnız diyalog (konuşma) sesini kıs. Müzik ve efektler aynı kalır, Türkçe dublaj öne çıkar.":
      "Tip: in the game's audio settings, turn down only the dialogue (voice) volume. Music and effects stay the same and the Turkish dubbing stands out.",
  "%100 kaydın kendi sesi, üstü sesi yükseltir. Oyunun sesi değişmez.":
      "100% is the recording as it is; above that makes it louder. The game's own sound is unchanged.",
  "Dublaj için hesabınla giriş yap. Satın aldığın plan hesabına aktarılır, yeniden ödemezsin.":
      "Sign in to your account for dubbing. The plan you bought moves to your account; you won't pay again.",
  "Giriş yap":
      "Sign in",
  "Uygulama":
      "App",
  // Xbox (Beta) and problem reports.
  "BETA":
      "BETA",
  "Xbox (Beta)":
      "Xbox (Beta)",
  "Xbox bağlantısı (Beta)":
      "Xbox connection (Beta)",
  "Xbox desteği yeni. Sorun yaşarsan bize bildir.":
      "Xbox support is new. If something goes wrong, let us know.",
  "Kendi Microsoft hesabınla, evdeki Xbox’ından":
      "From your Xbox at home, with your own Microsoft account",
  "Xbox bağlı":
      "Xbox connected",
  "Xbox hazır":
      "Xbox ready",
  "Xbox’a bağlanılıyor":
      "Connecting to Xbox",
  "Xbox’a bağlanılıyor…":
      "Connecting to Xbox…",
  "Xbox’a bağlan":
      "Connect to Xbox",
  "Xbox bağlantısı kapatılıyor…":
      "Closing the Xbox connection…",
  "Xbox bağlantısı kesildi.":
      "Xbox disconnected.",
  "Xbox’ı kur":
      "Set up Xbox",
  "Görüntüye dön":
      "Back to the picture",
  "Görüntüyü aç":
      "Open the picture",
  "Xbox ayarları":
      "Xbox settings",
  "Yeniden bağlanılıyor…":
      "Reconnecting…",
  "Önce Xbox kurulumunu tamamla":
      "Finish the Xbox setup first",
  "Xbox’a bağlanır ve altyazılar TV’de başlar":
      "Connects to Xbox and starts subtitles on the TV",
  "Bağlantı açık":
      "Connection is open",
  "Konsolu değiştirmek için önce çeviriyi ve bağlantıyı durdur.":
      "To switch consoles, stop the translation and the connection first.",
  "Xbox bağlantısı ve devam eden çeviri durur. İstediğin zaman yeniden bağlanabilirsin.":
      "The Xbox connection and the running translation will stop. You can reconnect at any time.",
  "Xbox, uzaktan oynatma açıkken TV’nin sesini kesip oyun sesini telefona gönderir. Oyunu Xbox’ta kendi kumandanla oynamaya devam et.":
      "While remote play is on, the Xbox mutes the TV and sends the game sound to the phone. Keep playing on the Xbox with your own controller.",
  "Microsoft hesabınla giriş yap":
      "Sign in with your Microsoft account",
  "Xbox’ta oyun oynadığın hesabı kullan; ikinci bir hesap gerekmez. Giriş, Microsoft’un kendi sayfasında yapılır, şifreni uygulama görmez.":
      "Use the account you play with on the Xbox; no second account is needed. You sign in on Microsoft’s own page, so the app never sees your password.",
  "Microsoft ile giriş yap":
      "Sign in with Microsoft",
  "Microsoft sayfasına bu kodu yaz":
      "Enter this code on Microsoft’s page",
  "Kodu kopyala":
      "Copy code",
  "Kod kopyalandı":
      "Code copied",
  "Sayfa: {0}\nGirişi bitirince buraya dön, gerisi kendiliğinden tamamlanır.":
      "Page: {0}\nCome back here when you have signed in; the rest completes by itself.",
  "Microsoft sayfasını aç":
      "Open Microsoft’s page",
  "Girişin tamamlanması bekleniyor…":
      "Waiting for the sign-in to finish…",
  "Xbox’ını seç":
      "Choose your Xbox",
  "Xbox’ta Ayarlar › Cihazlar ve bağlantılar › Uzak özellikler’i aç ve uzaktan oynatmayı etkinleştir. Xbox ile telefon aynı ağda olsun.":
      "On the Xbox, open Settings › Devices & connections › Remote features and turn on remote play. Keep the Xbox and the phone on the same network.",
  "Xbox’lar aranıyor…":
      "Looking for your Xbox consoles…",
  "Bu hesapta Xbox bulunamadı. Xbox’ta aynı hesapla oturum açıp yeniden ara.":
      "No Xbox was found on this account. Sign in on the Xbox with the same account and search again.",
  "Yeniden ara":
      "Search again",
  "Oyun sesini telefonda çal":
      "Play the game sound on the phone",
  "Xbox, uzaktan oynatma açıkken TV’nin sesini kesip oyun sesini telefona gönderir. Sesi daha iyi duymak için telefona kulaklık ya da hoparlör bağlayabilirsin.":
      "While remote play is on, the Xbox mutes the TV and sends the game sound to the phone. Connect headphones or a speaker to the phone to hear it better.",
  "Microsoft hesabından çık":
      "Sign out of Microsoft",
  "Uzaktan oynatma açık":
      "Remote play is on",
  "Uzaktan oynatma kapalı":
      "Remote play is off",
  "Microsoft girişinin süresi doldu. Xbox ayarlarından yeniden giriş yap.":
      "Your Microsoft sign-in has expired. Sign in again in the Xbox settings.",
  "Kodun süresi doldu. Yeni kod al.":
      "The code has expired. Get a new one.",
  "Microsoft sayfasında izin verilmedi. Tekrar dene.":
      "Permission was not given on Microsoft’s page. Try again.",
  "Bu Microsoft hesabının Xbox profili yok. Xbox’ta kullandığın hesapla giriş yap.":
      "This Microsoft account has no Xbox profile. Sign in with the account you use on the Xbox.",
  "Xbox’a ulaşılamadı. Xbox’ta Ayarlar › Cihazlar ve bağlantılar › Uzak özellikler’i aç ve uzaktan oynatmayı etkinleştir.":
      "The Xbox could not be reached. On the Xbox, open Settings › Devices & connections › Remote features and turn on remote play.",
  "Xbox şu an başka bir cihaza yayın yapıyor. Oradaki uzaktan oynatmayı kapatıp yeniden dene.":
      "The Xbox is streaming to another device right now. Close remote play there and try again.",
  "Xbox yanıt vermedi.":
      "The Xbox did not respond.",
  "İnternet bağlantısı kurulamadı ya da koptu.":
      "There is no internet connection, or it was lost.",
  "Xbox’tan gelen görüntü kesildi.":
      "The picture from the Xbox stopped.",
  "Xbox’tan görüntü gelmedi. Oyunu tamamen kapatıp yeniden aç. Düzelmezse Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, sonra tekrar aç.":
      "No picture came from the Xbox. Quit the game completely and open it again. If that does not help, hold the Xbox’s power button for 10 seconds to turn it off, then turn it on again.",
  "Xbox ses gönderdi ama görüntü göndermedi. Oyunu tamamen kapatıp yeniden aç. Düzelmezse Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, sonra tekrar aç.":
      "The Xbox sent sound but no picture. Quit the game completely and open it again. If that does not help, hold the Xbox’s power button for 10 seconds to turn it off, then turn it on again.",
  "Xbox uzaktan oynatmayı başlatamadı. Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, tekrar açıp yeniden dene.":
      "The Xbox could not start remote play. Hold its power button for 10 seconds to turn it off, turn it on again and retry.",
  "Xbox bağlantısı koptu. Sık oluyorsa Xbox’ı modeme kabloyla bağla.":
      "The Xbox connection was lost. If this happens often, connect the Xbox to the router with a cable.",
  "Telefonun Wi-Fi bağlantısı koptu. Bağlantı dönünce kendiliğinden yeniden bağlanılacak.":
      "The phone lost its Wi-Fi connection. It will reconnect on its own when the connection is back.",
  "Telefonun Wi-Fi bağlantısı sık sık kopuyor ya da geri gelmiyor. Telefonu modeme yaklaştır. Düzelmezse modemi ve telefonu yeniden başlatıp tekrar bağlan.":
      "The phone's Wi-Fi connection keeps dropping or isn't coming back. Move the phone closer to the router. If that doesn't help, restart the router and the phone, then connect again.",
  "Xbox hizmeti beklenmedik bir yanıt verdi. Biraz sonra yeniden dene.":
      "The Xbox service gave an unexpected answer. Try again a little later.",
  "Sorun bildir":
      "Report a problem",
  "Sorunu bize bildir":
      "Report the problem to us",
  "E-posta uygulaman açılır; hazırlanan e-postayı göndermen yeterli. İçinde bağlantı adımları, telefon modeli ve uygulama sürümü bulunur. Şifren, hesap adın ve oyundaki yazılar bulunmaz.":
      "Your e-mail app opens; just send the e-mail that is ready. It holds the connection steps, phone model and app version. It does not hold your password, account name or any text from the game.",
  "E-postayı aç":
      "Open the e-mail",
  "Sorun bildirimi":
      "Problem report",
  "Ne oldu?":
      "What happened?",
  "Örneğin: görüntü donuyor, çeviri gecikiyor":
      "For example: the picture freezes, translations are late",
  "Ne olduğunu yaz, teknik kayıtla birlikte bize ulaşsın":
      "Tell us what happened; the technical record goes with it",
  "Premium’un bu telefonda doğrulanamadı. Satın alımlarını geri yükle ya da Premium’un hesabındaysa giriş yap.":
      "Your Premium could not be verified on this phone. Restore your purchases, or sign in if Premium is on your account.",
  "Geri yükle":
      "Restore",
  "Satın alımların geri yüklendi. Oyunu yeniden seç.":
      "Your purchases were restored. Choose the game again.",
  "Satın alımlar geri yüklenemedi":
      "Purchases could not be restored",
  "Yeni oyun bildirimleri":
      "New game notifications",
  "Telefonda bildirim izni kapalı, açmak için dokun":
      "Notifications are blocked on this phone, tap to allow them",
  "Dilinde yeni oyunlar eklenince sessizce haber verir":
      "Quietly tells you when games are added in your language",
  "TV’ye bağlanılamadı. TV’deki uygulama açık mı ve kod doğru mu bak, sonra tekrar dene.":
      "Couldn’t connect to the TV. Check that the app is open on the TV and the code is right, then try again.",
  "Sony’nin sayfası açılmıyorsa internetini kontrol et ya da tarayıcıda giriş yap.":
      "If Sony’s page doesn’t open, check your internet or sign in with your browser.",
  "Google hesabınla giriş yapıyorsan giriş tarayıcıda açılır.":
      "If you sign in with Google, the sign-in opens in your browser.",
  "Hesap PS5’te zaten varsa yeniden ekleme, yalnız o kullanıcıya geç.":
      "If the account is already on your PS5, don’t add it again; just switch to that user.",
  "PS5’te ikinci hesabın açık olmalı. Ana hesabın açıksa eşleştirme olmaz.":
      "Your second account must be active on the PS5. Pairing fails while your main account is active.",
  "Kod birkaç dakika geçerlidir. Süresi dolduysa “Cihazı Eşleştir”i yeniden aç.":
      "The code is valid for a few minutes. If it has expired, open “Link Device” again.",
  "PS5 bulunmadıysa adresini elle yaz. Adres, PS5’te Ayarlar › Ağ › Bağlantı Durumu’nda yazar.":
      "If your PS5 isn’t found, type its address. It is on the PS5 under Settings › Network › Connection Status.",
  "TV’deki uygulamamız açık olmalı. İzin isterse ver; altyazı bu izinle oyunun üstünde görünür.":
      "Our app must be open on the TV. Allow the permission if it asks: it lets subtitles appear over the game.",
  "TV bulunmadıysa TV ekranındaki adresi elle yaz.":
      "If your TV isn’t found, type the address shown on the TV screen.",
  "Dil paketi inmediyse Wi-Fi bağlantını kontrol edip tekrar dene.":
      "If the language pack didn’t download, check your Wi-Fi and try again.",
  "Telefon, {0} ve TV evde aynı ağa bağlı olsun. Misafir ağı kullanma.":
      "Keep the phone, {0} and TV on the same home network. Don’t use a guest network.",
  "Tarayıcıda giriş yap":
      "Sign in with the browser",
  "Konsolu veya TV’yi değiştir":
      "Change the console or TV",
  "Sık sorulan sorular":
      "Frequently asked questions",
  "İkinci hesap aç":
      "Create a second account",
  "Sony’nin sayfasında yeni hesap oluşturmayı seç.":
      "On Sony’s page, choose to create a new account.",
  "Ana hesabındakinden farklı bir e-posta adresi yaz.":
      "Use a different e-mail address from your main account’s.",
  "Hesap açılınca aynı sayfada giriş yap.":
      "When the account is ready, sign in on the same page.",
  "Hesap ücretsizdir, PS Plus gerekmez.":
      "The account is free and doesn’t need PS Plus.",
  "Sony sayfasını aç":
      "Open Sony’s page",
  "Cihazlarını seç":
      "Choose your devices",
  "Yalnız sana gereken adımları göstereceğiz. Birkaç dakika sürer, yarıda bırakırsan kaldığın yerden devam edersin.":
      "We’ll show only the steps you need. It takes a few minutes, and you can stop and pick up where you left off.",
  "Oyun konsolun":
      "Your console",
  "Sony, Philips, TCL, Xiaomi ve benzerleri":
      "Sony, Philips, TCL, Xiaomi and others",
  "Televizyonun":
      "Your TV",
  "Telefon, konsol ve TV açık ve evde aynı ağa bağlı olsun.":
      "Keep the phone, console and TV on and on the same home network.",
  "Başla":
      "Start",
  "Bu hesabı PS5’e ekle":
      "Add this account to your PS5",
  "Telefonda girdiğin hesap PS5’te de kullanıcı olmalı.":
      "The account you signed in with on the phone must also be a user on your PS5.",
  "PS5’in ana ekranında sağ üstteki profil resmini seç.":
      "On the PS5 home screen, select the profile picture at the top right.",
  "Kullanıcı Değiştir › Kullanıcı Ekle’yi seç.":
      "Select Switch User › Add User.",
  "Telefonda girdiğin ikinci hesapla oturum aç.":
      "Sign in with the second account you used on the phone.",
  "Hesap PS5’te zaten varsa yalnız o kullanıcıya geç.":
      "If the account is already on your PS5, just switch to that user.",
  "Xbox’ını bağla":
      "Connect your Xbox",
  "Xbox’ta kullandığın Microsoft hesabıyla giriş yap ve evdeki Xbox’ını seç.":
      "Sign in with the Microsoft account you use on your Xbox and choose your Xbox at home.",
  "Xbox bağlandı":
      "Xbox connected",
  "İkinci PSN hesabınla giriş yap":
      "Sign in with your second PSN account",
  "Telefon oyunu bu hesapla görür. Sen ana hesabınla oynamaya devam edersin.":
      "The phone sees the game through this account. You keep playing with your main account.",
  "Ana hesabını bağlama. Bağlarsan oyun sırasında bağlantı kopar.":
      "Don’t link your main account. If you do, the connection drops while you play.",
  "Hesap bağlandı":
      "Account linked",
  "Başka hesap bağla":
      "Link another account",
  "Şifreni yalnız Sony görür.":
      "Only Sony sees your password.",
  "İkinci hesabım yok":
      "I don’t have a second account",
  "PS5’teki kodu yaz":
      "Enter the code from your PS5",
  "PS5 eşleştirildi":
      "PS5 paired",
  "PS5’te ikinci hesabın açık olsun.":
      "Use your second account on the PS5.",
  "Ayarlar › Sistem › Uzaktan Oynama’ya gir ve Uzaktan Oynama’yı Etkinleştir’i aç.":
      "Go to Settings › System › Remote Play and turn on Enable Remote Play.",
  "Cihazı Eşleştir’i seç. Ekranda 8 haneli bir kod çıkar.":
      "Select Link Device. An 8-digit code appears on the screen.",
  "PS5 aranıyor…":
      "Looking for your PS5…",
  "PS5 henüz bulunamadı. PS5 açık mı ve telefonla aynı ağda mı bak.":
      "Your PS5 hasn’t been found yet. Check that it is on and on the same network as the phone.",
  "Uyku modunda, PS5’i aç":
      "In rest mode, turn on your PS5",
  "PS5 adresini elle yaz":
      "Type the PS5 address",
  "PS5 ekranındaki 8 haneli kod":
      "8-digit code on the PS5 screen",
  "TV’ni bağla":
      "Connect your TV",
  "TV bağlandı":
      "TV connected",
  "Başka TV bağla":
      "Connect another TV",
  "LG TV’ye uygulama kurman gerekmez. TV’nin adresini yazarsın, TV’de çıkan isteği kumandayla onaylarsın.":
      "You don’t need an app on an LG TV. You type the TV’s address and accept the request on the TV with the remote.",
  "Uygulamamızı TV’ye kur. Kuruluysa bu adımı geç.":
      "Install our app on the TV. Skip this if it is already installed.",
  "TV’ye telefondan kur":
      "Install on the TV from the phone",
  "TV’de uygulamamızı aç.":
      "Open our app on the TV.",
  "TV’de çıkan 6 haneli kodu buraya yaz.":
      "Enter the 6-digit code from the TV here.",
  "TV henüz bulunamadı. TV’de uygulamamız açık mı bak.":
      "Your TV hasn’t been found yet. Check that our app is open on the TV.",
  "TV adresini elle yaz":
      "Type the TV address",
  "Xbox’ta oyununu aç.":
      "Open your game on the Xbox.",
  "PS5’te ana hesabına geç ve oyununu aç.":
      "On the PS5, switch to your main account and open your game.",
  "Aşağıdan oyununu seç, çeviriler daha hızlı ve doğru olur.":
      "Choose your game below for faster, more accurate translations.",
  "Kolu açınca PS5’te ana hesabını seç. İkinci hesapla oynarsan bağlantı kopar.":
      "When you turn on the controller, choose your main account on the PS5. The connection drops if you play with the second account.",
  "Oyununu seç":
      "Choose your game",
  "Henüz seçilmedi":
      "Not chosen yet",
  "Dil paketi indiriliyor…":
      "Downloading the language pack…",
  "Dil paketi indirilemedi. Tekrar denemek için dokun.":
      "The language pack didn’t download. Tap to try again.",
  "Devam et":
      "Continue",
  "Hesap doğrulanıyor…":
      "Checking the account…",
  "Sony ile giriş yap":
      "Sign in with Sony",
  "Ekledim":
      "I added it",
  "Eşleştir":
      "Pair",
  "Xbox’ı bağla":
      "Connect the Xbox",
  "TV’yi bağla":
      "Connect the TV",
  "Çeviriyi başlat":
      "Start translating",
  "Adım {0} / {1}":
      "Step {0} of {1}",
  "Bu, girişten sonraki sayfanın adresi değil. Beyaz sayfa açıkken adres çubuğundaki bağlantının tamamını kopyala.":
      "This isn’t the address of the page after signing in. While the white page is open, copy the whole link from the address bar.",
  "Google ile giriş yalnız tarayıcıda çalışır.":
      "Signing in with Google works only in the browser.",
  "Sony’nin sayfasını aç ve ikinci hesabınla giriş yap.":
      "Open Sony’s page and sign in with your second account.",
  "Giriş bitince beyaz bir sayfa açılır. Adres çubuğundaki bağlantının tamamını kopyala.":
      "A white page opens when you have signed in. Copy the whole link from the address bar.",
  "Uygulamaya dön ve bağlantıyı yapıştır.":
      "Return to the app and paste the link.",
  "Kopyaladığın bağlantı":
      "The link you copied",
  "Yapıştır ve devam et":
      "Paste and continue",
  "Sony girişi tamamlanmadı. Tekrar dene.":
      "Signing in to Sony didn’t finish. Try again.",
  "PS5 bağlantıyı kapatıyor. Büyük olasılıkla telefona bağladığın hesapla oynuyorsun. PS5’te ana hesabına geç; bağladığın zaten ana hesabınsa ikinci bir hesap bağla.":
      "Your PS5 keeps closing the connection. You are most likely playing with the account linked to the phone. Switch to your main account on the PS5; if you linked your main account, link a second one instead.",
  "PS5 bağlantıyı kapattı. Oyunu PS5’te ana hesabınla oyna.":
      "The PS5 closed the connection. Play with your main account on the PS5.",
  "İkinci bir PSN hesabıyla bağlanır":
      "Connects with a second PSN account",
  "Hangi PSN hesabını bağlamalıyım? Bağlantı oynarken neden kopuyor?":
      "Which PSN account should I link? Why does the connection drop while I play?",
  "Telefona ana hesabını değil, ikinci bir PSN hesabı bağla. Hesap ücretsizdir, PS Plus gerekmez. Bu hesabı PS5’e kullanıcı olarak ekle, oyunu ise ana hesabınla oyna. Telefona bağladığın hesapla oynarsan PS5 bağlantıyı kapatır. Yanlış hesabı bağladıysan kurulum rehberinin ilk adımında “Başka hesap bağla”ya dokun.":
      "Link a second PSN account to the phone, not your main one. The account is free and doesn’t need PS Plus. Add it to your PS5 as a user, but play with your main account. The PS5 closes the connection if you play with the account linked to the phone. If you linked the wrong account, tap “Link another account” in the first step of the setup guide.",
  "Telefon ve PS5 evde aynı ağda olmalı; PS5 kabloyla, telefon Wi-Fi ile bağlanabilir. PS5’i aç ve bağladığın ikinci hesaba geç. Ayarlar › Sistem › Uzaktan Oynama’da Uzaktan Oynama’yı Etkinleştir açık olsun. PS5 bulunmazsa adresini elle yaz: Ayarlar › Ağ › Bağlantı Durumu. Sonra Cihazı Eşleştir’deki yeni 8 haneli kodla tekrar dene.":
      "The phone and PS5 must be on the same home network; the PS5 can use a cable and the phone Wi-Fi. Turn on the PS5 and switch to the second account you linked. In Settings › System › Remote Play, Enable Remote Play must be on. If the PS5 isn’t found, type its address: Settings › Network › Connection Status. Then try again with a new 8-digit code from Link Device.",
  "TV eşleştirme ekranında LG webOS veya Samsung Tizen seç. LG’de iki yol var: bildirim modu TV’ye uygulama kurmadan, TV’de verdiğin izinle çalışır, altyazının yerini TV belirler. TV uygulamamız (Beta) Android telefondan TV’ye kurulur; altyazının yerini sen seçersin, menüler de çevrilir. İkisi arasında ana sayfadaki TV kartından geçebilirsin. Samsung’da uygulamamız TV’ye Android telefondan ya da bilgisayardan kurulur; sonra TV telefonu kendisi bulur ve telefon uygulamayı TV’de açabilir. Sorun yaşarsan TV modelini ve ekran görüntüsünü destek ekibimize gönder. Philips ve Sony Android TV / Google TV cihazlarında mevcut Android TV seçeneğini kullan.":
      "Choose LG webOS or Samsung Tizen on the TV pairing screen. LG has two ways: notification mode needs no app on the TV, only your permission there, and the TV decides where subtitles go. Our TV app (Beta) is installed from an Android phone; you choose where subtitles go and menus are translated too. Switch between them on the TV card on the home page. On Samsung, our app is installed on the TV from an Android phone or a computer; then the TV finds the phone by itself, and the phone can open the app on the TV. If you have trouble, send your TV model and a screenshot to our support team. Use the existing Android TV option for Philips and Sony Android TV / Google TV devices.",
  "Oyununu seç ve başla": "Choose your game and start",
  "Hesabınla giriş yap": "Sign in with your account",
  "Giriş yapıldı": "Signed in",
  "Oyun çevirileri ve ücretsiz deneme için gerekli.": "Needed for game translations and the free trial.",
  "Örnek dinle": "Hear samples",
  "{0} dublajdan kısa sahneler": "Short scenes from the {0} dubbing",
  "{0} sn": "{0} s",
  "Örnek çalınamadı. İnternet bağlantını kontrol edip yeniden dene.": "The sample could not be played. Check your internet connection and try again.",
  "Bildirim modu":
      "Notification mode",
  "Kurulum yok, altyazı TV bildirimi olarak çıkar":
      "Nothing to install, subtitles appear as TV notifications",
  "TV uygulaması • Beta":
      "TV app • Beta",
  "Altyazı yeri, menü ve ekran yazıları":
      "Subtitle position, menus and on-screen text",
  "Uygulamamızı bu telefondan LG TV’ne kurarız. Bir kez ücretsiz LG geliştirici hesabı gerekir; yaklaşık 10 dakika sürer.":
      "We install our app on your LG TV from this phone. You need a free LG developer account once; it takes about 10 minutes.",
  "Uygulamamızı TV’de telefondan aç; kendisi bağlanır.":
      "Open our app on the TV from this phone; it connects by itself.",
  "TV’de aç ve bağlan":
      "Open on TV and connect",
  "Kendisi bağlanmazsa TV’ye bu adresi ve kodu yaz: {0} • {1}":
      "If it does not connect by itself, enter this address and code on the TV: {0} • {1}",
  "Yeniden kur ya da başka TV seç":
      "Reinstall or choose another TV",
  "Oyun uygulamamızın içinde görünür; oynarken TV uygulaması açık kalsın. TV başka girişe geçerse buradan yeniden aç. Yazılar ev ağında şifresiz gider.":
      "The game is shown inside our app; keep the TV app open while you play. If the TV switches to another input, open it again from here. Text travels unencrypted on your home network.",
  "Bu mod yeni. Olmazsa Bildirim modunu kullan ve “Sorun bildir” ile bize yaz.":
      "This mode is new. If it does not work, use Notification mode and write to us with “Report a problem”.",
  "TV bulunamadı. TV açık ve aynı Wi-Fi’da mı? Adresini aşağıya elle de yazabilirsin.":
      "No TV found. Is the TV on and on the same Wi-Fi? You can also type its address below.",
  "TV olabilecek birden çok cihaz bulundu. TV’nin adresini seç; TV’de Ayarlar > Ağ bölümünde yazar.":
      "Several devices that could be the TV were found. Choose your TV’s address; the TV shows it under Settings > Network.",
  "TV uygulamamız ({0}) TV’de hazır. Şimdi telefonla bağlayalım.":
      "Our TV app ({0}) is ready on the TV. Now let’s connect it to the phone.",
  "LG TV kurulumu":
      "LG TV setup",
  "Bilgisayar gerekmez. webOS 4 (2018) ve sonrası LG TV’ler için.":
      "No computer needed. For LG TVs with webOS 4 (2018) or later.",
  "Passphrase":
      "Passphrase",
  "TV ekranında yazan 6 karakter":
      "The 6 characters on the TV screen",
  "LG geliştirici modunu 1000 saatle sınırlar; süre dolarsa uygulama TV’den silinir. TV’ye her bağlandığında bu süreyi kendimiz uzatırız.":
      "LG limits developer mode to 1000 hours; when the time is up, the app is removed from the TV. We extend it whenever you connect to the TV.",
  "webostv.developer.lge.com adresinde ücretsiz LG geliştirici hesabı aç.":
      "Create a free LG developer account at webostv.developer.lge.com.",
  "TV’de LG Content Store’dan “Developer Mode” uygulamasını kur. Aç, bu hesapla giriş yap ve Dev Mode Status’u aç. TV yeniden başlar.":
      "On the TV, install the “Developer Mode” app from the LG Content Store. Open it, sign in with this account and turn on Dev Mode Status. The TV restarts.",
  "Developer Mode uygulamasını yeniden aç, Key Server’ı aç ve uygulamayı ekranda bırak.":
      "Open the Developer Mode app again, turn on Key Server and leave the app on the screen.",
  "Sol altta yazan 6 karakterli Passphrase’i aşağıya yaz ve Kur’a bas.":
      "Type the 6-character Passphrase shown at the bottom left below and tap Install.",
  "TV’deki 6 karakterli Passphrase’i yaz.":
      "Type the 6-character Passphrase shown on the TV.",
  "Passphrase doğru değil. TV ekranındakiyle karşılaştır.":
      "The Passphrase is not correct. Compare it with the one on the TV screen.",
  "TV kayıtlı anahtarı artık kabul etmiyor. TV’de Developer Mode uygulamasını aç, Key Server’ı aç ve Passphrase’i yeniden yazarak kur.":
      "The TV no longer accepts the saved key. On the TV, open the Developer Mode app, turn on Key Server and install again with the Passphrase.",
  "TV’den anahtar alınamadı. Developer Mode uygulamasında Key Server açık olsun ve uygulama ekranda kalsın.":
      "Could not get the key from the TV. Turn on Key Server in the Developer Mode app and keep the app on the screen.",
  "TV açık ama geliştirici modu kapalı ya da süresi dolmuş. Developer Mode uygulamasında Dev Mode Status’u aç; TV yeniden başladıktan sonra Key Server’ı açıp tekrar dene.":
      "The TV is on but developer mode is off or has expired. Turn on Dev Mode Status in the Developer Mode app; after the TV restarts, turn on Key Server and try again.",
  "Geliştirici modu açık ama TV kurulum bağlantısını kabul etmiyor. TV’nin fişini 30 saniye çek, Developer Mode uygulamasını ve Key Server’ı yeniden açıp tekrar dene.":
      "Developer mode is on but the TV refuses the install connection. Unplug the TV for 30 seconds, open the Developer Mode app and Key Server again, then retry.",
  "TV bu adreste yanıt vermiyor. TV açık ve telefonla aynı Wi-Fi’da mı? TV’yi ağda yeniden ara.":
      "The TV does not answer at this address. Is it on and on the same Wi-Fi as the phone? Search for the TV again.",
  "TV’nin tarihi ve saati yanlış olduğu için paketi kabul etmedi. TV’nin tarih ve saatini düzelt, TV’yi yeniden başlat ve tekrar dene.":
      "The TV refused the package because its date and time are wrong. Correct them, restart the TV and try again.",
  "TV ile önceki işlem hâlâ sürüyor. Birkaç saniye bekleyip tekrar dene.":
      "The previous step with the TV is still running. Wait a few seconds and try again.",
  "LG’de iki yol var. Birini seç; sonra ikisini de kurup istediğin zaman geçiş yapabilirsin.":
      "There are two ways on LG. Pick one; later you can set up both and switch whenever you want.",
  "En kolayı. TV’ye uygulama kurulmaz; altyazı TV bildirimi olarak çıkar, yerini TV belirler.":
      "The easiest. No app on the TV; subtitles appear as TV notifications and the TV decides where.",
  "Altyazının yerini sen seçersin, menü ve ekran yazıları da çevrilir. Uygulamamızı bu telefondan TV’ye kurarız, yaklaşık 10 dakika.":
      "You choose where subtitles go, and menus and on-screen text are translated too. We install our app on the TV from this phone, in about 10 minutes.",
  "Bu iki mod arasında istediğin zaman geçebilirsin; ana sayfadaki TV kartında da durur.":
      "You can switch between these two modes at any time; the switch is also on the TV card on the home page.",
  "TV uygulaması açıldı ama telefona bağlanmadı. Telefon ve TV aynı Wi-Fi’da mı? Tekrar dene.":
      "The TV app opened but did not connect to the phone. Are the phone and TV on the same Wi-Fi? Try again.",
  "TV uygulaması": "TV app",
  "“Bağlantıyı kullan”a basınca TV bir izin sorar. Kabul edersen, oyunda PS tuşuna bastığında altyazı ekranı kendiliğinden geri gelir.":
      "When you press “Use connection”, the TV asks for a permission. If you accept, the subtitle screen comes back by itself after you press the PS button in a game.",
};
