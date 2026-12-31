// Ukrainian interface messages, keyed by their Turkish source text.
const ukrainianMessages = <String, String>{
  "Uygulamayı geliştirmemize yardım eder misin?":
      "Допоможете нам покращити застосунок?",
  "Kullanım istatistiği ve çökme raporu gönderilsin mi? Böylece kurulumun veya çevirinin nerede takıldığını görüp düzeltiriz.":
      "Надсилати статистику використання та звіти про збої? Так ми побачимо, де зупиняється налаштування чи переклад, і виправимо це.",
  "Gönderilir: telefon modeli, kurulum adımları, bağlantının ve çevirinin çalışıp çalışmadığı, seçtiğin oyun ve dil, deneme ve satın alma adımları, hata kayıtları.":
      "Надсилається: модель телефона, кроки налаштування, чи працюють з’єднання та переклад, вибрані гра й мова, кроки пробного періоду та покупки, записи про помилки.",
  "Gönderilmez: oyundaki yazılar, çeviriler, adın, e-postan ve konsol hesabın. Reklam için kullanılmaz.":
      "Не надсилається: тексти з гри, переклади, ваше ім’я, e-mail та обліковий запис консолі. Не використовується для реклами.",
  "İstediğin zaman Ayarlar’dan değiştirebilirsin.":
      "Це можна будь-коли змінити в налаштуваннях.",
  "İzin ver":
      "Дозволити",
  "İzin verme":
      "Не дозволяти",
  "Kullanım istatistiği ve çökme raporu":
      "Статистика використання та звіти про збої",
  "Adın ve oyundaki yazılar olmadan gönderilir":
      "Надсилається без вашого імені та текстів із гри",
  'Kişiselleştir': 'Персоналізація',
  'Uygulama dili Model B’nin hedef dilini otomatik ayarlar.':
      'Мова застосунку автоматично задає цільову мову для Model B.',
  'Temizle': 'Очистити',
  'Yenile': 'Оновити',
  '1,5× · dengeli': '1,5× · збалансовано',
  'Bu oyunun çeviri paketi telefonun belleğine sığmadı. Diğer uygulamaları kapatıp tekrar dene.':
      'Пакет перекладу цієї гри не вмістився в пам’ять телефона. Закрийте інші застосунки та спробуйте ще раз.',
  'Ücretsiz denemen hazır. Remote Play bağlantısıyla başlar.':
      'Безплатний пробний період готовий. Відлік почнеться після підключення Remote Play.',
  'Geliştirmeye katkıda bulun': 'Допоможіть покращити застосунок',
  'Geliştiriciye gönder': 'Надіслати розробнику',
  'İstersen son çevirilerinden bir dosyayı geliştiriciyle paylaşabilirsin. E-posta için en fazla 5.000 kayıt ve 5 MiB hazırlanır.':
      'За бажанням ви можете поділитися з розробником файлом із недавніми перекладами. Для листа готується не більше 5 000 записів і 5 МіБ.',
  'Dosyada yalnızca çeviri kayıtları bulunur; API anahtarların ve uygulama hesabı bilgilerin eklenmez. Paylaştığın kayıtlar uygulamayı geliştirmek için kullanılır.':
      'Файл містить лише записи перекладів, без ключів API та даних облікового запису застосунку. Надіслані записи використовуються для покращення застосунку.',
  '{0} kayıt • {1} MiB\nAlıcı: {2}': 'Записів: {0} • {1} МіБ\nОдержувач: {2}',
  'Dosyayı açılan e-postanın ekinden inceleyebilirsin. Gönderimi e-posta uygulamasında sen tamamlarsın.':
      'Ви можете переглянути вкладення в чернетці листа. Надсилання ви завершуєте самі в поштовому застосунку.',
  'E-posta taslağını aç': 'Відкрити чернетку листа',
  'E-posta uygulaması seç': 'Виберіть поштовий застосунок',
  '{0} - Çeviri kaydı katkısı': '{0} - Внесок у переклади',
  'Çeviri kayıtlarını uygulamanın geliştirilmesi amacıyla isteğe bağlı olarak paylaşıyorum.\n\nÇeviri dosyası ektedir.':
      'Я добровільно ділюся записами перекладів, щоб допомогти покращити застосунок.\n\nФайл із перекладами у вкладенні.',
  'Paylaşılacak çeviri kaydı yok.': 'Немає записів перекладів, якими можна поділитися.',
  'Gönderimi e-posta uygulamasından tamamlayabilirsin.':
      'Надсилання можна завершити в поштовому застосунку.',
  'E-posta taslağı açılamadı. Önbelleği dışarı aktararak bize gönderebilirsin.':
      'Не вдалося відкрити чернетку листа. Ви можете експортувати кеш і поділитися ним.',
  'E-posta uygulaması bulunamadı. Önbelleği dışarı aktararak abrebostudio@gmail.com adresine gönderebilirsin.':
      'Поштовий застосунок не знайдено. Ви можете експортувати кеш і надіслати його на abrebostudio@gmail.com.',
  'Gelişmiş': 'Додатково',
  'Çeviri önbelleği': 'Кеш перекладів',
  'Saklama sınırları, yedekleme ve temizleme':
      'Обмеження зберігання, резервне копіювання та очищення',
  'Gemini ve DeepL çevirilerini cihazında sakla; tekrar eden altyazılarda API isteğini azalt.':
      'Зберігайте переклади Gemini і DeepL на пристрої, щоб повторні субтитри не потребували нових запитів до API.',
  'Kayıtlı çeviriler': 'Збережені переклади',
  '{0} çeviri • {1} MiB': 'Перекладів: {0} • {1} МіБ',
  'Her sağlayıcı için saklama sınırları': 'Обмеження зберігання для кожного сервісу',
  'Saklama süresi': 'Термін зберігання',
  'En fazla çeviri': 'Максимальна кількість перекладів',
  'En fazla alan': 'Максимальний розмір',
  '{0} gün': 'Днів: {0}',
  '{0} çeviri': 'Перекладів: {0}',
  '{0} MiB': '{0} МіБ',
  'Gün sınırı kayıt tarihinden hesaplanır. Sınırları azaltmak eski kayıtları kaldırabilir; okumak saklama süresini uzatmaz.':
      'Вік рахується від моменту збереження перекладу. Зменшення обмежень може видалити старі записи; читання запису не продовжує термін зберігання.',
  'Sınırları kaydet': 'Зберегти обмеження',
  'Varsayılana dön': 'Відновити типові',
  'Yedekle ve geri yükle': 'Резервне копіювання та відновлення',
  'Dosya altyazı metinlerini içerir; API anahtarlarını ve hesap bilgilerini içermez. İçeri aktarma mevcut kayıtları birleştirir; ayarlarını değiştirmez. Model A/B oturum önbelleği yedeğe dahil değildir.':
      'Файл містить текст субтитрів, але не містить ключів API чи даних облікового запису. Імпорт об’єднує збережені записи й не змінює ваших налаштувань. Кеш сеансу Model A/B не включено.',
  'Dışarı aktar': 'Експортувати',
  'İçeri aktar': 'Імпортувати',
  'Önbelleği içeri aktar': 'Імпорт кешу перекладів',
  'Geçerli kayıt: {0}\nSüresi dolmuş veya ileri tarihli: {1}\nDosya içindeki tekrarlar: {2}\n\nMevcut kayıtlarla birleştirilir; aynı çevirinin en yenisi korunur. Seçtiğin saklama sınırları uygulanır.':
      'Дійсних записів: {0}\nПрострочених або з майбутньою датою: {1}\nПовторів у файлі: {2}\n\nЗаписи буде об’єднано з вашим кешем, і для кожного перекладу залишиться найновіша версія. Ваші обмеження зберігання й далі діють.',
  '{0} önbelleği temizlensin mi?': 'Очистити кеш {0}?',
  'Kaydedilmiş çeviriler kaldırılır. Aynı metinler için yeniden çeviri isteği gerekebilir.':
      'Збережені переклади буде видалено. Для повторного перекладу того самого тексту може знадобитися новий запит до API.',
  'Önbelleği temizle': 'Очистити кеш',
  'Önbellek sınırları kaydedildi.': 'Обмеження кешу збережено.',
  'Seçilen önbellek temizlendi.': 'Вибраний кеш очищено.',
  'Önbellek dosyası kaydedildi.': 'Резервну копію кешу збережено.',
  'Önbellek içeri alındı.': 'Кеш імпортовано.',
  'Önbellek yönetimi bu platformda kullanılamıyor.': 'Керування кешем недоступне на цій платформі.',
  'Önbellek bilgileri alınamadı. Tekrar dene.':
      'Не вдалося завантажити дані про кеш. Спробуйте ще раз.',
  'Önbelleği değiştirmeden önce çeviriyi durdur.': 'Зупиніть переклад, перш ніж змінювати кеш.',
  'Önbellek işleminin tamamlanmasını bekle.': 'Зачекайте, доки завершиться операція з кешем.',
  'Önbellek işlemi tamamlanamadı. Dosyayı ve kullanılabilir alanı kontrol et.':
      'Не вдалося завершити операцію з кешем. Перевірте файл і вільне місце.',
  'Önce açık dosya seçimini tamamla.':
      'Спершу завершіть роботу з уже відкритим вікном вибору файлу.',
  'Dosya seçimi için uygulamayı aç.': 'Відкрийте застосунок, щоб вибрати файл.',
  'Bu cihazda dosya seçici açılamadı.': 'Не вдалося відкрити вибір файлу на цьому пристрої.',
  'En fazla 5 anahtar ekleyebilirsin. Bir anahtar sınıra ulaşırsa hazır diğer anahtara geçilir; hepsi bekliyorsa önbellek ve yüklü Model A/B kullanılır.':
      'Можна додати до 5 ключів. Коли один досягне обмеження, використовується інший доступний. Якщо всі ключі очікують, працюють переклади з кешу та встановлена Model A/B.',
  'Aynı Google projesindeki anahtarlar ortak kotayı kullanır. Anahtar eklemek proje kotasını artırmaz; diğer anahtarın da kullanılabilir kotası olmalıdır.':
      'Ключі одного проєкту Google мають спільну квоту. Новий ключ не збільшує квоту проєкту; другий ключ теж повинен мати вільну квоту.',
  'Anahtar {0}': 'Ключ {0}',
  'Kullanılıyor': 'Використовується',
  'Bu anahtarı sil': 'Видалити цей ключ',
  'Tüm anahtarları sil': 'Видалити всі ключі',
  'Test et ve ekle': 'Перевірити й додати',
  'Bu Gemini anahtarı zaten kayıtlı.': 'Цей ключ Gemini вже збережено.',
  'En fazla 5 Gemini anahtarı kaydedebilirsin.': 'Можна зберегти до 5 ключів Gemini.',
  'Gemini beklerken önce önbellek, ardından bu dil çifti için yüklü Model A veya Model B kullanılır. İkisi de hazırsa Model A seçilir. Yerel paketleri ilgili modelin dil paketleri bölümünden indirebilirsin.':
      'Коли Gemini очікує, спершу використовуються переклади з кешу, а потім встановлена Model A або Model B для цієї мовної пари. Якщо готові обидві, перевагу має Model A. Завантажте локальні пакети в розділі мовних пакетів відповідної моделі.',
  'Model A ile yerel çeviri kullanılıyor.': 'Для локального перекладу використовується Model A.',
  'Model B ile yerel çeviri kullanılıyor.': 'Для локального перекладу використовується Model B.',
  'Bu dil çifti için yerel paket yüklü değil. Model A veya B dil paketini indir. Önbellekteki çeviriler kullanılabilir.':
      'Для цієї мовної пари немає встановленого локального пакета. Завантажте мовний пакет Model A або Model B. Переклади з кешу залишаються доступними.',
  'Yerel paket açılamadı. Model A veya B dil paketini yeniden indir. Önbellekteki çeviriler kullanılabilir.':
      'Не вдалося відкрити локальний пакет. Завантажте мовний пакет Model A або Model B ще раз. Переклади з кешу залишаються доступними.',
  'Yerel paketler kontrol ediliyor.': 'Перевірка локальних мовних пакетів.',
  'Gemini bekliyor. Model A ile yerel çeviri kullanılıyor.':
      'Gemini очікує. Для локального перекладу використовується Model A.',
  'Gemini bekliyor. Model B ile yerel çeviri kullanılıyor.':
      'Gemini очікує. Для локального перекладу використовується Model B.',
  'Gemini bekliyor. Bu dil çifti için yerel paket yüklü değil. Model A veya B dil paketini indir. Önbellekteki çeviriler kullanılabilir.':
      'Gemini очікує. Для цієї мовної пари немає встановленого локального пакета. Завантажте мовний пакет Model A або Model B. Переклади з кешу залишаються доступними.',
  'Gemini bekliyor. Yerel paket açılamadı. Model A veya B dil paketini yeniden indir. Önbellekteki çeviriler kullanılabilir.':
      'Gemini очікує. Не вдалося відкрити локальний пакет. Завантажте мовний пакет Model A або Model B ще раз. Переклади з кешу залишаються доступними.',
  'Gemini günlük kotası doldu. Yerel paketler kontrol ediliyor.':
      'Денну квоту Gemini вичерпано. Перевірка локальних мовних пакетів.',
  'Hemen abone olun': 'Оформити підписку',
  'İsterseniz abone olmadan {0} dakika ücretsiz deneyebilirsiniz.':
      'Також можна спробувати безплатно без підписки. Хвилин: {0}.',
  'Paketleri ve fiyatları görün': 'Переглянути тарифи й ціни',
  'Premium paketlerini ve fiyatlarını inceleyebilirsiniz.': 'Перегляньте тарифи Premium і ціни.',
  'Ücretsiz denemeniz devam ediyor. Kalan süre: {0}.':
      'Безплатний пробний період триває. Залишилося: {0}.',
  'Ücretsiz deneme hakkınız bitti. Devam etmek için Premium’a geçin.':
      'Ваш безплатний пробний період вичерпано. Щоб продовжити, перейдіть на Premium.',
  'Ücretsiz deneme hakkın bitti. Çeviriye devam etmek için aşağıdan bir Premium paketi seç.':
      'Ваш безплатний пробний період вичерпано. Щоб перекладати далі, виберіть тариф Premium нижче.',
  'Abone olmadan deneyin': 'Спробувати без підписки',
  'Google hesabınızla {0} dakika ücretsiz deneyebilirsiniz.':
      'Спробуйте {0} хв безплатно зі своїм обліковим записом Google.',
  'Ücretsiz deneme süresi kontrol ediliyor.': 'Отримання тривалості безплатного пробного періоду.',
  'Gemini hazır. Güncel altyazı bekleniyor.': 'Gemini готовий. Очікування актуального субтитру.',
  'Gemini bekliyor. {0} sn sonra güncel altyazıyla yeniden denenecek.':
      'Gemini очікує. Повторна спроба з актуальним субтитром через {0} с.',
  'Gemini (ücretsiz katman)': 'Gemini (безплатний рівень)',
  'Apple Çeviri': 'Apple Translate',
  'Apple Çeviri dilleri': 'Мови Apple Translate',
  'Apple Çeviri için seçili kaynak ve hedef dil paketlerini önce indir.':
      'Спершу завантажте мовні пакети вибраних вихідної та цільової мов для Apple Translate.',
  'Gemini 3.5 Flash-Lite': 'Gemini 3.5 Flash-Lite',
  'Ücretsiz Gemini API anahtarı al': 'Отримати безплатний ключ API Gemini',
  'Google AI Studio kullanım ve limitleri': 'Використання та обмеження в Google AI Studio',
  'Gemini API anahtarı': 'Ключ API Gemini',
  'Gemini API anahtarı gerekli': 'Потрібен ключ API Gemini',
  'Gemini bölümüne anahtarını girip test et ve kaydet.':
      'Введіть ключ у розділі Gemini, перевірте його та збережіть.',
  'Gemini internet ve kendi API anahtarını gerektirir. Altyazı metinleri Google’a gönderilir. Ücretsiz katmanda bu içerikler Google ürünlerini geliştirmek için kullanılabilir.':
      'Gemini потребує інтернету й вашого власного ключа API. Текст субтитрів надсилається до Google. На безплатному рівні цей вміст може використовуватися для покращення продуктів Google.',
  'Google AI Studio’da Google hesabınla giriş yap, bir proje ve API anahtarı oluştur. Ücretsiz kullanım için projen Free Tier olmalı; faturalandırmayı etkinleştirme. Anahtarı aşağıya yapıştır.':
      'Увійдіть у Google AI Studio з обліковим записом Google, створіть проєкт і ключ API. Для безплатного використання проєкт має бути на рівні Free Tier; не вмикайте оплату. Вставте ключ нижче.',
  'Ücretsiz kullanım sınırlıdır; istek ve token kotaları projene göre değişir. Ücretli bir proje anahtarı kullanırsan Google ücretlendirebilir. Bağlantı testi kısa bir çeviri isteği gönderir.':
      'Безплатне використання обмежене; квоти запитів і токенів залежать від проєкту. Якщо ви використовуєте ключ платного проєкту, Google може стягувати плату. Перевірка з’єднання надсилає один короткий запит на переклад.',
  'Anahtar yalnızca cihazda şifreli saklanır.':
      'Ключ зберігається зашифрованим лише на цьому пристрої.',
  'Geçerli bir Gemini API anahtarı gir.': 'Введіть дійсний ключ API Gemini.',
  'Gemini anahtarı silindi.': 'Ключ Gemini видалено.',
  'Gemini bağlantısı başarılı. Çeviri için hazır.':
      'З’єднання з Gemini працює. Усе готово до перекладу.',
  'Gemini işlemi tamamlanamadı. Tekrar dene.':
      'Не вдалося завершити операцію Gemini. Спробуйте ще раз.',
  'Gemini bu platformda kullanılamıyor.': 'Gemini недоступний на цій платформі.',
  'Gemini için metin ve dil seçimini kontrol et.': 'Перевірте текст і вибір мов для Gemini.',
  'Gemini bu altyazı için çeviri döndürmedi.': 'Gemini не повернув перекладу для цього субтитру.',
  'Gemini bu altyazı için tam bir çeviri döndürmedi.':
      'Gemini не повернув повного перекладу для цього субтитру.',
  'Gemini çeviri yanıtı geçersiz.': 'Недійсна відповідь перекладу Gemini.',
  'Gemini bağlantısı kurulamadı. İnternet bağlantını kontrol et.':
      'Не вдалося підключитися до Gemini. Перевірте з’єднання з інтернетом.',
  'Gemini günlük kotası doldu. Google AI Studio kullanım ekranını kontrol et.':
      'Денну квоту Gemini вичерпано. Перевірте використання в Google AI Studio.',
  'Gemini istek sınırına ulaşıldı. Biraz bekle veya Google AI Studio limitlerini kontrol et.':
      'Досягнуто обмеження запитів Gemini. Трохи зачекайте або перевірте обмеження в Google AI Studio.',
  'Gemini API anahtarı kabul edilmedi. Anahtarı ve proje erişimini kontrol et.':
      'Gemini відхилив ключ API. Перевірте ключ і доступ до проєкту.',
  'Gemini isteği kabul edilmedi. API anahtarını, bölge uygunluğunu ve proje ayarlarını kontrol et.':
      'Gemini відхилив запит. Перевірте ключ API, доступність у вашому регіоні та налаштування проєкту.',
  'Gemini modeli bu projede kullanılamıyor. Google AI Studio erişimini kontrol et.':
      'Модель Gemini недоступна в цьому проєкті. Перевірте доступ у Google AI Studio.',
  'Gemini şu anda yanıt veremiyor. Biraz sonra tekrar dene.':
      'Gemini зараз недоступний. Спробуйте трохи пізніше.',
  'Gemini anahtarı okunamadı. Anahtarı yeniden gir.':
      'Не вдалося прочитати ключ Gemini. Введіть його ще раз.',
  'Gemini anahtarı kaydedilemedi. Tekrar dene.':
      'Не вдалося зберегти ключ Gemini. Спробуйте ще раз.',
  'Ücretsiz dene': 'Спробувати безплатно',
  'ÜCRETSİZ DENEME': 'БЕЗПЛАТНИЙ ПРОБНИЙ ПЕРІОД',
  '{0} dakika ücretsiz çeviri': '{0} хв безплатного перекладу',
  'Google ile {0} dk ücretsiz dene': 'Спробувати {0} хв безплатно з Google',
  'Ödeme bilgisi gerekmez. Otomatik abonelik başlamaz.':
      'Без платіжних даних. Без автоматичної підписки.',
  'Premium paketleri': 'Тарифи Premium',
  'Planını seç': 'Виберіть тариф',
  'Önce ücretsiz dene': 'Спершу спробуйте безплатно',
  '{0} dakika ücretsiz dene': 'Спробувати {0} хв безплатно',
  'tek ödeme': 'одноразово',
  'Google Play ile güvenli ödeme': 'Безпечна оплата через Google Play',
  'İstediğin zaman iptal': 'Скасувати можна будь-коли',
  'Diyaloglar, görevler ve menüler oynarken çevrilir':
      'Діалоги, завдання та меню перекладаються під час гри',
  'Altyazılar TV’de oyunun üstünde görünür':
      'Субтитри з’являються на телевізорі поверх зображення гри',
  'Desteklenen oyunlarda hazır, özenli çeviriler':
      'Ретельно підготовлені переклади підтримуваних ігор',
  'Oyun iste': 'Запропонувати гру',
  '{0} - Oyun isteği': '{0} - Пропозиція гри',
  'Oyun adı: {0}\nİstenen dil:\n\nEk not:': 'Назва гри: {0}\nПотрібна мова:\n\nДодаткові примітки:',
  'İsteği kopyala': 'Скопіювати запит',
  'İstek metni kopyalandı.': 'Текст запиту скопійовано.',
  'Altyazı dili': 'Мова субтитрів',
  'Bu dilde henüz oyun paketi yok.': 'Цією мовою ще немає пакетів ігор.',
  'Bu seçim arayüz dilini ve oyun kütüphanesindeki dil filtresini belirler.':
      'Задає мову інтерфейсу та мовний фільтр бібліотеки ігор.',
  'Dil değiştirilemez': 'Мову не можна змінити',
  'Dili veya oyunu değiştirmek için çeviriyi durdur.':
      'Щоб змінити мову або гру, зупиніть переклад.',
  'Seçili: {0} · {1}': 'Вибрано: {0} · {1}',
  'Seçili model bu dili desteklemiyor. Yalnızca oyun paketindeki metinler gösterilir.':
      'Вибрана модель не підтримує цю мову. Показуватиметься лише текст із пакета гри.',
  'Kullanımı göster': 'Переглянути використання',
  'DeepL (önerilen)': 'DeepL (рекомендовано)',
  'Kalan: {0} karakter (%{1})': 'Залишилося символів: {0} ({1}%)',
  'Kalan: Limitsiz': 'Залишилося: Без обмежень',
  'Ücretsiz DeepL API anahtarı al': 'Отримати безплатний ключ API DeepL',
  'DeepL’nin sitesinde ücretsiz bir API hesabı oluştur, API anahtarını buraya yapıştır.':
      'Створіть безплатний обліковий запис API на сайті DeepL і вставте ключ API сюди.',
  'DeepL hesabı: {0} / {1} karakter': 'Обліковий запис DeepL: {0} / {1} символів',
  'Limitsiz': 'Без обмежень',
  'DeepL sayacı birkaç dakika gecikmeli güncellenebilir.':
      'Дані про використання DeepL можуть оновлюватися кілька хвилин.',
  'DeepL kullanım bilgisi alınamadı. Tekrar dene.':
      'Не вдалося завантажити дані про використання DeepL. Спробуйте ще раз.',
  'DeepL API anahtarı': 'Ключ API DeepL',
  'DeepL API anahtarı gerekli': 'Потрібен ключ API DeepL',
  'DeepL bölümüne anahtarını girip test et ve kaydet.':
      'Введіть ключ у розділі DeepL, перевірте його та збережіть.',
  'DeepL internet bağlantısı ve kendi API anahtarını gerektirir. Altyazı metinleri çeviri için DeepL’ye gönderilir; kullanım DeepL hesabının kotasından düşer.':
      'DeepL потребує з’єднання з інтернетом і вашого власного ключа API. Текст субтитрів надсилається на переклад до DeepL і зараховується до квоти вашого облікового запису DeepL.',
  'Anahtar kayıtlı • değiştirmek için yaz': 'Ключ збережено • введіть новий, щоб замінити',
  'Free / Pro otomatik seçilir. Anahtar cihazda şifreli saklanır.':
      'Free / Pro визначається автоматично. Ключ зберігається на цьому пристрої зашифрованим.',
  'Anahtarı göster': 'Показати ключ',
  'Anahtarı gizle': 'Приховати ключ',
  'Test et ve kaydet': 'Перевірити й зберегти',
  'Anahtarı sil': 'Видалити ключ',
  'DeepL anahtarı silindi.': 'Ключ DeepL видалено.',
  'DeepL bağlantısı başarılı. Çeviri için hazır.':
      'З’єднання з DeepL працює. Усе готово до перекладу.',
  'Geçerli bir DeepL API anahtarı gir.': 'Введіть дійсний ключ API DeepL.',
  'DeepL API anahtarı kabul edilmedi. Anahtarını kontrol et.':
      'DeepL відхилив ключ API. Перевірте його.',
  'DeepL karakter kotası doldu. DeepL hesabını kontrol et.':
      'Квоту символів DeepL вичерпано. Перевірте свій обліковий запис DeepL.',
  'DeepL istek sınırına ulaşıldı. Biraz sonra tekrar dene.':
      'Досягнуто обмеження запитів DeepL. Спробуйте трохи пізніше.',
  'DeepL dil seçimini kontrol et.': 'Перевірте вибір мов для DeepL.',
  'DeepL şu anda yanıt veremiyor. Biraz sonra tekrar dene.':
      'DeepL зараз недоступний. Спробуйте трохи пізніше.',
  'DeepL bağlantısı kurulamadı. İnternet bağlantını kontrol et.':
      'Не вдалося підключитися до DeepL. Перевірте з’єднання з інтернетом.',
  'DeepL çeviri yanıtı geçersiz.': 'Недійсна відповідь перекладу DeepL.',
  'DeepL anahtarı okunamadı. Anahtarı yeniden gir.':
      'Не вдалося прочитати ключ DeepL. Введіть його ще раз.',
  'DeepL anahtarı kaydedilemedi. Tekrar dene.': 'Не вдалося зберегти ключ DeepL. Спробуйте ще раз.',
  'DeepL işlemi tamamlanamadı. Tekrar dene.':
      'Не вдалося завершити операцію DeepL. Спробуйте ще раз.',
  'DeepL bu platformda kullanılamıyor.': 'DeepL недоступний на цій платформі.',
  'Altyazı istediğin yerde': 'Субтитри будь-де',
  'Menü ve harita': 'Меню й карта',
  'Renk ve tuş simgesi': 'Кольори, значки кнопок',
  'Altyazı: TV bildirimi': 'Субтитри: сповіщення ТВ',
  'Altyazı yeri ve boyutu': 'Розташування й розмір',
  'Dublaj TV\'den': 'Дубляж із телевізора',
  'Dublaj telefondan': 'Дубляж із телефона',
  'Destekleniyor': 'Підтримується',
  'Desteklenmiyor': 'Не підтримується',
  'TV kurulum rehberini aç': 'Відкрити посібник із налаштування телевізора',
  'TV bağlantısı için destek al': 'Допомога з підключенням телевізора',
  '{0} TV bağlantı desteği': 'Допомога з підключенням телевізора – {0}',
  'TV türü: {0}\nTV modeli:\nTV yazılım sürümü:\nUygulama sürümü: {1}\nSorun yaşadığın adım:\nSorunun açıklaması:\n\nSorunun ekran görüntüsünü bu e-postaya ekleyebilirsin.':
      'Тип телевізора: {0}\nМодель телевізора:\nВерсія ПЗ телевізора:\nВерсія застосунку: {1}\nКрок, на якому виникає проблема:\nОпис:\n\nДо цього листа можна додати знімок екрана з проблемою.',
  'Android TV / Google TV • Philips, Sony ve uyumlu cihazlar':
      'Android TV / Google TV • Philips, Sony та сумісні пристрої',
  'TV gerekli': 'Потрібен телевізор',
  'Önce TV türünü seçip bağlantı testini tamamla.':
      'Спершу виберіть тип телевізора й завершіть перевірку з’єднання.',
  'TV’ye bağlanılıyor': 'Підключення до телевізора',
  'TV’ye bağlanılıyor…': 'Підключення до телевізора…',
  'Başlamak için TV’yi eşleştir': 'Почніть зі створення пари з телевізором',
  'Oyun Çevirmeni • TV bağlantı testi': 'Console Game Translator • перевірка з’єднання з ТВ',
  'Önce TV bağlantısını kontrol edelim.': 'Спершу перевіримо з’єднання з телевізором.',
  'Telefon ve TV aynı yerel ağda olsun. TV ayarlarındaki ağ bölümünden yerel IPv4 adresini bul. Bağlanırken TV’de çıkan izin isteğini kumandayla onayla. TV’ye uygulama yüklemek gerekmez.':
      'Тримайте телефон і телевізор в одній локальній мережі. Локальну адресу IPv4 можна знайти в мережевих налаштуваннях телевізора. Підтвердьте запит дозволу пультом. На телевізор нічого встановлювати не потрібно.',
  'LG TV’nin yerel IPv4 adresi': 'Локальна адреса IPv4 телевізора LG',
  'Şifreli bağlantı (3001)': 'Зашифроване з’єднання (3001)',
  'İlk bağlantıda TV sertifikası kaydedilir; sonraki bağlantılarda aynı sertifika aranır. Kimlik ilk kullanımda TV’deki izin onayına dayanır.':
      'Сертифікат телевізора зберігається під час першого підключення й порівнюється під час наступних. Початкова довіра залежить від підтвердження запиту дозволу на телевізорі.',
  'Eski TV modu (3000): altyazı ve eşleştirme bilgileri yerel ağda şifresiz taşınır. Yalnızca güvendiğin ev ağında kullan.':
      'Режим для старіших телевізорів (3000): субтитри й дані пари передаються локальною мережею незашифрованими. Використовуйте лише в надійній домашній мережі.',
  'LG bildirim modu: altyazılar TV bildirimi olarak görünür. Konum, yazı tipi ve süreyi TV belirler; çoklu alan metinleri birleştirilir. Durdurduğunda bekleyen metinler iptal edilir, görünen bildirim TV’nin süresi dolunca kapanır.':
      'Режим сповіщень LG: субтитри показуються як сповіщення телевізора. Місце, шрифт і тривалість визначає телевізор; кілька областей об’єднуються. Зупинка скасовує текст у черзі; видиме сповіщення зникне, коли його закриє телевізор.',
  'TV’deki izin isteğini onayla…': 'Підтвердьте запит дозволу на телевізорі…',
  'Bağlan ve örnek yazı gönder': 'Підключити й надіслати зразок тексту',
  'PS5’in HDMI görüntüsü açıkken örnek bildirimi gördüysen aşağıdan onayla. Göremediysen bu modu kullanma.':
      'Якщо ви бачили зразок сповіщення поверх зображення PS5 через HDMI, підтвердьте це нижче. Інакше не використовуйте цей режим.',
  'Bağlantıyı kopyala': 'Скопіювати посилання',
  'Bağlantı kopyalandı': 'Посилання скопійовано',
  'Yeni eşleştirme kodu oluştur': 'Створити новий код пари',
  'Telefonun adresi': 'Адреса телефона',
  'Eşleştirme kodu': 'Код пари',
  'Kod kullanıldı': 'Код використано',
  'HDMI ve örnek altyazı TV’de onaylandı.': 'HDMI і зразок субтитру підтверджено на телевізорі.',
  'TV bağlandı. TV’de HDMI girişini seçip oyun + örnek altyazı testini onayla.':
      'Пару з телевізором створено. Виберіть на телевізорі вхід HDMI і підтвердьте перевірку зображення гри зі зразком субтитру.',
  'TV uygulamasının bağlanması bekleniyor…': 'Очікування застосунку на телевізорі…',
  'Sorun mu yaşıyorsun? TV modelini, sorunun kısa açıklamasını ve ekran görüntüsünü bize gönder; birlikte çözelim.':
      'Виникли труднощі? Надішліть нам модель телевізора, короткий опис і знімок екрана з проблемою, щоб ми могли допомогти.',
  'TV’de örnek yazıyı gördüm': 'Я бачу зразок тексту на телевізорі',
  'Bağlantıyı kullan': 'Використати з’єднання',
  'LG bağlantısı kurulamadı. IP adresini, TV iznini ve bağlantı türünü kontrol et.':
      'Не вдалося підключитися до LG. Перевірте IP-адресу, дозвіл на телевізорі й тип з’єднання.',
  'Geçerli bir yerel IP adresi gir (ör. 192.168.1.20). TV’de Ayarlar > Ağ bölümünde görünür.':
      'Введіть дійсну локальну IP-адресу (наприклад, 192.168.1.20). На телевізорі її можна знайти в Налаштування > Мережа.',
  'LG bildirimi gösterilemedi. TV bağlantısını yeniden test et.':
      'Не вдалося показати сповіщення LG. Перевірте з’єднання з телевізором ще раз.',
  'TV bağlantı isteğini reddetti. Testi yeniden çalıştır ve TV’de izin ver.':
      'Телевізор відхилив запит на підключення. Запустіть перевірку ще раз і дозвольте його на телевізорі.',
  'TV’deki izin isteği zamanında onaylanmadı. Testi yeniden çalıştır ve kumandayla izin ver.':
      'Запит дозволу на телевізорі не підтверджено вчасно. Запустіть перевірку ще раз і дозвольте його пультом.',
  'TV eşleştirme isteğini kabul etmedi. TV ayarlarında mobil cihaz bağlantısı (LG Connect Apps / Mobile TV On) iznini açıp TV’yi yeniden başlat.':
      'Телевізор не прийняв запит на створення пари. Увімкніть у налаштуваннях телевізора підключення мобільних пристроїв (LG Connect Apps / Mobile TV On) і перезапустіть телевізор.',
  'TV şifreli bağlantıya yanıt vermiyor. “Şifreli bağlantı” seçeneğini kapatıp yeniden dene.':
      'Телевізор не відповідає на зашифроване з’єднання. Вимкніть «Зашифроване з’єднання» і спробуйте ще раз.',
  'TV şifresiz bağlantıya yanıt vermiyor. “Şifreli bağlantı” seçeneğini açıp yeniden dene.':
      'Телевізор не відповідає на незашифроване з’єднання. Увімкніть «Зашифроване з’єднання» і спробуйте ще раз.',
  'TV bu IP adresinde bulunamadı. TV’nin açık olduğunu, IP adresini ve telefonla aynı Wi-Fi ağında olduğunu kontrol et.':
      'За цією IP-адресою телевізор не знайдено. Перевірте, чи телевізор увімкнено, чи правильна IP-адреса та чи він у тій самій мережі Wi-Fi, що й телефон.',
  'TV ile şifreli bağlantı kurulamadı. “Şifreli bağlantı” seçeneğini kapatıp yeniden dene.':
      'Не вдалося встановити зашифроване з’єднання з телевізором. Вимкніть «Зашифроване з’єднання» і спробуйте ще раз.',
  'TV’nin güvenlik sertifikası değişmiş. TV bağlantısını kaldırıp yeniden eşleştir.':
      'Сертифікат безпеки телевізора змінився. Видаліть підключення телевізора й створіть пару ще раз.',
  'TV bağlantıyı kabul etmedi. TV’yi yeniden başlatıp diğer bağlantı türünü dene.':
      'Телевізор не прийняв з’єднання. Перезапустіть його та спробуйте інший тип з’єднання.',
  'Yerel TV oturumu açılamadı. Telefonun Wi-Fi bağlantısını kontrol et.':
      'Не вдалося відкрити локальний сеанс телевізора. Перевірте підключення телефона до Wi-Fi.',
  'TV bağlantısı doğrulanamadı. Testi yeniden çalıştır.':
      'Не вдалося підтвердити з’єднання з телевізором. Запустіть перевірку ще раз.',
  'LG webOS veya Samsung Tizen TV kullanabilir miyim?':
      'Чи можна використовувати телевізор LG webOS або Samsung Tizen?',
  'Telefonun adresi bulunamadı; Wi-Fi’a bağlı mı?':
      'Адресу телефона не знайдено. Чи підключено телефон до Wi-Fi?',
  'TV bulunamazsa TV’de Ayarlar → Genel → Ağ → Ağ Durumu’nda yazan IP adresini gir.':
      'Якщо телевізор не знаходиться, введіть IP-адресу, показану на ньому в Налаштування → Загальні → Мережа → Стан мережі.',
  'Samsung TV bulunamadı. TV açık ve aynı Wi-Fi’da mı? IP adresini aşağıya elle de yazabilirsin.':
      'Телевізор Samsung не знайдено. Чи він увімкнений і в тій самій мережі Wi-Fi? Також можна ввести його IP-адресу нижче.',
  'Geliştirici modu açık': 'Режим розробника ввімкнено',
  'Geliştirici modu kapalı': 'Режим розробника вимкнено',
  'Host PC IP başka bir cihazın: {0}': 'Host PC IP належить іншому пристрою: {0}',
  'Bu adres bu telefonun; TV’nin adresini yaz.':
      'Це адреса цього телефона; введіть адресу телевізора.',
  'TV okunuyor…': 'Зчитування даних телевізора…',
  'Samsung girişi bekleniyor…': 'Очікування входу в Samsung…',
  'Samsung’dan TV’ne özel sertifika alınıyor…': 'Отримання сертифіката телевізора від Samsung…',
  'Uygulama imzalanıyor…': 'Підписування застосунку…',
  'TV’ye kuruluyor… Bir dakika sürebilir, telefonun ekranı kapanmasın.':
      'Встановлення на телевізор… Це може тривати хвилину; не вимикайте екран телефона.',
  'TV’deki eski kopya kaldırılıyor…': 'Видалення старої копії з телевізора…',
  'TV ({0}) ile bu telefon ({1}) farklı ağlarda. İkisini aynı Wi-Fi’a bağla (misafir ağı değil), sonra adımları yeniden yap.':
      'Телевізор ({0}) і цей телефон ({1}) у різних мережах. Підключіть обидва до однієї мережі Wi-Fi (не гостьової) і повторіть кроки.',
  'TV’de geliştirici modu kapalı. Yukarıdaki adımlarla aç, Host PC IP’ye {0} yaz ve TV’yi tam yeniden başlat.':
      'Режим розробника на телевізорі вимкнено. Увімкніть його за кроками вище, введіть {0} як Host PC IP і повністю перезапустіть телевізор.',
  'TV’deki Host PC IP {0}, bu telefonun adresi ise {1}. Host PC IP’yi {1} yap ve TV’yi tam yeniden başlat.':
      'Host PC IP на телевізорі — {0}, а адреса цього телефона — {1}. Задайте Host PC IP {1} і повністю перезапустіть телевізор.',
  'TV’deki ayar doğru ama TV henüz tam yeniden başlamadı. Güç tuşunu Samsung logosu görünene kadar (yaklaşık 5 saniye) basılı tut ya da TV’nin fişini 30 saniye çek, sonra tekrar dene.':
      'Налаштування телевізора правильні, але він ще не перезапустився повністю. Утримуйте кнопку живлення, доки не з’явиться логотип Samsung (близько 5 секунд), або від’єднайте телевізор від розетки на 30 секунд і спробуйте ще раз.',
  'Bu Samsung TV, uygulamamız için çok eski (2016 ve sonraki modeller destekleniyor).':
      'Цей телевізор Samsung застарий для нашого застосунку (підтримуються моделі від 2016 року).',
  'Samsung girişi tamamlanmadı. Tekrar dene ve açılan sayfada girişi bitir.':
      'Вхід у Samsung не завершено. Спробуйте ще раз і завершіть вхід на сторінці, що відкриється.',
  'Samsung sertifikayı vermedi. İnternetini kontrol et, birkaç dakika sonra tekrar dene.':
      'Samsung не видав сертифікат. Перевірте інтернет і спробуйте ще раз за кілька хвилин.',
  'TV’deki eski kopya kaldırılamadı. TV’de Uygulamalar’dan “Console Game Translator TV”yi sil ve tekrar dene.':
      'Не вдалося видалити стару копію з телевізора. Видаліть «Console Game Translator TV» у розділі «Програми» на телевізорі та спробуйте ще раз.',
  'TV sertifikayı kabul etmedi. TV’nin internete bağlı, tarih ve saatinin doğru olduğundan emin ol ve tekrar dene; Samsung hesabınla bir kez daha giriş yaparsın.':
      'Телевізор не прийняв сертифікат. Перевірте, чи телевізор підключено до інтернету та чи правильні дата й час, і спробуйте ще раз; у Samsung потрібно буде ввійти ще раз.',
  'TV’nin saati geride olduğu için sertifika henüz geçerli değil. TV’nin tarih ve saatini düzelt ya da birkaç dakika bekleyip tekrar dene.':
      'Годинник телевізора відстає, тому сертифікат ще не діє. Виправте дату й час на телевізорі або зачекайте кілька хвилин і спробуйте ще раз.',
  'TV, uygulamamızın eski bir kaydı yüzünden yenisini kabul etmiyor. TV’de Uygulamalar’da “Console Game Translator TV” varsa sil. Yoksa bilgisayardan kurulumu dene ya da bize “Sorun bildir” ile yaz.':
      'Телевізор відхиляє новий застосунок через наш старий запис. Якщо «Console Game Translator TV» є серед програм телевізора, видаліть його. Якщо ні, спробуйте встановити з комп’ютера або напишіть нам через «Повідомити про проблему».',
  'TV yeni uygulamayı kabul etmedi. TV’de uygulamamızın bilgisayardan kurulmuş bir kopyası varsa sebebi budur. Eski kopya kaldırılıp yenisi kurulabilir; bunu yaparsan TV’yi yeniden eşleştirirsin.':
      'Телевізор не прийняв новий застосунок. Причина в тому, що наш застосунок було встановлено на нього з комп’ютера. Стару копію можна видалити й установити нову; після цього потрібно буде знову створити пару з телевізором.',
  'TV’de uygulamamızın kimliğini kullanan başka bir uygulama var. Kaldırılıp bizimki kurulabilir.':
      'Інший застосунок на телевізорі використовує ID нашого застосунку. Його можна видалити й установити наш.',
  'TV uygulaması kurulamadı. Tekrar dene; yine olmazsa “Sorun bildir” ile bize gönder.':
      'Не вдалося встановити застосунок для ТВ. Спробуйте ще раз; якщо не допоможе, напишіть нам через «Повідомити про проблему».',
  'Ayrıntı: {0}': 'Подробиці: {0}',
  'Eskisini kaldır ve kur': 'Видалити стару й установити',
  'Olmazsa: bilgisayardan kur': 'Якщо не працює: установлення з комп’ютера',
  'Samsung TV kurulumu': 'Налаштування телевізора Samsung',
  'TV bu telefonu kabul etmedi. Host PC IP’nin {0} olduğunu kontrol et ve TV’yi tam yeniden başlat (3. adım).':
      'Телевізор не прийняв цей телефон. Перевірте, що Host PC IP — {0}, і повністю перезапустіть телевізор (крок 3).',
  'TV’nde uygulamamız kurulu mu?': 'Чи є наш застосунок на телевізорі?',
  'Kurulu': 'Встановлено',
  'İlk kurulum veya güncelleme': 'Перше встановлення або оновлення',
  'TV’yi telefonla eşleştir': 'Створити пару телевізора з телефоном',
  'Bu telefondan kur • Beta': 'Установити з цього телефона • Beta',
  'Bilgisayar gerekmez. TV’de üç kısa adım var, gerisini telefon yapar.':
      'Комп’ютер не потрібен. На телевізорі три короткі кроки, решту зробить телефон.',
  'Windows bilgisayar gerekir, ilk kurulum 30–45 dakika sürer. Bütün adımlar rehberde; bağlantıyı bilgisayarına gönder.':
      'Потрібен комп’ютер із Windows; перше встановлення триває 30–45 хвилин. Усі кроки є в посібнику; надішліть посилання на свій комп’ютер.',
  'Rehberi aç': 'Відкрити посібник',
  'TV ile aynı ağdaki adresi kullan.': 'Використовуйте адресу в тій самій мережі, що й телевізор.',
  'TV’de konsolunun HDMI girişini seç ve örnek altyazıyı onayla.':
      'Виберіть на телевізорі вхід HDMI консолі та підтвердьте зразок субтитру.',
  'Bilgisayar gerekmez. 2016 ve sonrası Samsung TV’ler için.':
      'Комп’ютер не потрібен. Для телевізорів Samsung від 2016 року.',
  'TV’m listede yok': 'Мого телевізора немає у списку',
  'İlk kurulumda Samsung’un kendi sayfasında bir kez giriş yaparsın (ücretsiz hesap). Şifren bize gelmez.':
      'Першого разу ви один раз увійдете на сторінці самого Samsung (безплатний обліковий запис). Ваш пароль ніколи не потрапляє до нас.',
  'TV’de Uygulamalar (Apps) ekranını aç, kumandada 1 2 3 4 5 tuşlarına bas.':
      'Відкрийте на телевізорі екран «Програми» і натисніть на пульті 1 2 3 4 5.',
  'Developer Mode’u On yap, Host PC IP’ye şunu yaz ve OK’e bas:':
      'Установіть Developer Mode на On, введіть це як Host PC IP і натисніть OK:',
  'Kumandada güç tuşunu Samsung logosu çıkana kadar basılı tut (yaklaşık 5 saniye).':
      'Утримуйте кнопку живлення на пульті, доки не з’явиться логотип Samsung (близько 5 секунд).',
  'Takıldın mı?': 'Не виходить?',
  'Kumandada rakam yoksa ekran klavyesiyle 12345 yaz. Bazı yeni modellerde pencere Uygulamalar → Uygulama Ayarları’nda açılır.':
      'На пульті немає цифрових кнопок? Наберіть 12345 на екранній клавіатурі. На деяких нових моделях вікно відкривається в Програми → Налаштування програм.',
  'Samsung logosu çıkmazsa TV’nin fişini 30 saniye çek.':
      'Якщо логотип Samsung не з’являється, від’єднайте телевізор від розетки на 30 секунд.',
  'Henüz kurulu değil': 'Ще не встановлено',
  'Bu TV’de uygulamamız bulunamadı. Önce TV’ye kur.':
      'Наш застосунок на цьому телевізорі не знайдено. Спершу встановіть його на телевізор.',
  'Kendisi bağlanmazsa TV’de “Console Game Translator TV” uygulamasını aç, bu adresi ve kodu yaz:':
      'Якщо не підключиться сам, відкрийте на телевізорі застосунок «Console Game Translator TV» і введіть цю адресу та код:',
  'Kod 10 dakika geçerli.': 'Код діє 10 хвилин.',
  'Kuruldu: TV uygulamamız ({0}) TV’de açılıyor. Tamam’a bas; telefon ile TV kendileri bağlanır.':
      'Встановлено: наш застосунок для ТВ ({0}) відкривається на телевізорі. Натисніть OK; телефон і телевізор з’єднаються самі.',
  'TV uygulamamız ({0}) TV’de zaten güncel; açılıyor. Tamam’a bas; telefon ile TV kendileri bağlanır.':
      'Наш застосунок для ТВ ({0}) на телевізорі актуальний і відкривається. Натисніть OK; телефон і телевізор з’єднаються самі.',
  'Olmazsa: adres ve kodla bağla': 'Якщо не працює: підключити за адресою та кодом',
  'TV ({0}) ile bu telefon ({1}) farklı ağlarda. İkisini aynı Wi-Fi’a bağla (misafir ağı değil), sonra tekrar dene.':
      'Телевізор ({0}) і цей телефон ({1}) у різних мережах. Підключіть обидва до однієї мережі Wi-Fi (не гостьової) і спробуйте ще раз.',
  'TV izin soruyor. Kumandayla “İzin ver”i seç; bir kez sorulur.':
      'Телевізор просить дозволу. Виберіть «Дозволити» пультом; він запитає лише раз.',
  'TV uygulaması telefona bağlanmadı. Uygulamamızı TV’de aç; telefonu kendisi bulur. Olmazsa “TV’yi eşleştir”den adres ve kodla bağla.':
      'Застосунок на телевізорі не підключився до телефона. Відкрийте наш застосунок на телевізорі; він сам знайде телефон. Якщо ні, підключіть його за адресою та кодом у «Створити пару з ТВ».',
  'TV uygulaması telefondan açılamadı. Uygulamamızı TV’de kumandayla aç; telefonu kendisi bulur.':
      'Не вдалося відкрити застосунок на телевізорі з телефона. Відкрийте його на телевізорі пультом; він сам знайде телефон.',
  'TV’deki izin sorusu onaylanmadı. Tekrar dene ve TV’de izin ver ya da uygulamamızı TV’de kendin aç.':
      'Запит дозволу на телевізорі не підтверджено. Спробуйте ще раз і дозвольте його на телевізорі або відкрийте там наш застосунок самостійно.',
  'TV’deki uygulamamız eski. “Henüz kurulu değil”e basıp güncelle; TV telefonu kendisi bulur ve kod sormaz.':
      'Наш застосунок на телевізорі застарів. Натисніть «Ще не встановлено», щоб оновити його; тоді телевізор сам знайде телефон і не проситиме коду.',
  'Uygulamamızı bu telefondan Samsung TV’ne kurarız; bilgisayar gerekmez. Sonra TV telefonu kendisi bulur ve bağlanır.':
      'Ми встановимо наш застосунок на телевізор Samsung із цього телефона; комп’ютер не потрібен. Потім телевізор сам знайде телефон і підключиться.',
  'Uygulamamız Samsung TV’ne bir kez bilgisayardan kurulur. Sonra TV telefonu kendisi bulur ve bağlanır.':
      'Наш застосунок встановлюється на телевізор Samsung один раз із комп’ютера. Потім телевізор сам знайде телефон і підключиться.',
  'TV, uygulamamız açılınca kendisi konsolun girişine geçiyor. TV ayarlarında Harici Cihaz Yöneticisi’ndeki Anynet+ (HDMI-CEC) seçeneğini kapat, sonra “Tekrar dene”ye bas.':
      'Коли відкривається наш застосунок, телевізор сам перемикається на вхід консолі. Вимкніть Anynet+ (HDMI-CEC) у диспетчері зовнішніх пристроїв у налаштуваннях телевізора й натисніть «Спробувати ще раз».',
  'TV’deki uygulamamızın yeni sürümü var: TV telefonu kendisi bulur, oyundan çıkınca altyazı geri gelir.':
      'Доступна нова версія нашого застосунку для ТВ: телевізор сам знаходить телефон, а субтитри повертаються після виходу з гри.',
  'Yenilikler': 'Що нового',
  'Samsung TV’de artık kod yok': 'Телевізорам Samsung більше не потрібен код',
  'TV telefonu kendisi bulur, oyundan çıkınca altyazı geri gelir. Bunun için TV’deki uygulamamızı bir kez güncelle.':
      'Телевізор сам знаходить телефон, а субтитри повертаються після виходу з гри. Для цього один раз оновіть наш застосунок на телевізорі.',
  'Samsung TV’yi güncelle veya kur': 'Оновити або встановити на телевізор Samsung',
  'LG TV için yeni uygulama • Beta': 'Новий застосунок для телевізорів LG • Beta',
  'Altyazının yerini sen seçersin, menüler ve ekran yazıları da çevrilir. Bildirim modu da aynen çalışmaya devam eder.':
      'Ви самі вибираєте місце субтитрів, а меню й тексти на екрані теж перекладаються. Наявний режим сповіщень працює, як і раніше.',
  'LG TV uygulamasını kur': 'Установити застосунок для LG TV',
  'Yazı tipi': 'Шрифт',
  'Oyun fontu': 'Шрифт гри',
  'Sistem fontu': 'Системний шрифт',
  'İndirilen çevirileri sil?': 'Видалити завантажені переклади?',
  '{0} oyununun telefondaki çevirileri silinir. Seçiliyse seçim kaldırılır. Oyunu tekrar seçerek çevirileri yeniden indirebilirsin.':
      'Переклади для {0} буде видалено з цього телефона. Якщо цю гру вибрано, вибір теж буде скинуто. Щоб завантажити переклади знову, виберіть гру ще раз.',
  'Sil': 'Видалити',
  'İndirilen çeviriler silindi.': 'Завантажені переклади видалено.',
  'İndirildi': 'Завантажено',
  'Çeviriler silinemedi. Tekrar dene.': 'Не вдалося видалити переклади. Спробуйте ще раз.',
  'En avantajlı': 'Найвигідніше',
  'Uzun vadeli kullanım için tek ödeme.': 'Один платіж, тривале користування.',
  'Haftalık plana göre %{0} tasarruf': 'Економія {0}% порівняно з тижневим тарифом',
  '12 aylık ödemeye göre %{0} tasarruf': 'Економія {0}% порівняно з 12 щомісячними платежами',
  'Çeviri dosyası indiriliyor…': 'Завантаження файлу перекладу…',
  'Çeviri belleğe yükleniyor…': 'Завантаження перекладів у пам’ять…',
  'Oyun listesini yenile': 'Оновити бібліотеку ігор',
  'Henüz oyun eklenmedi.': 'Ігор ще не додано.',
  'Oyun adıyla ara': 'Пошук за назвою гри',
  'Aramayı temizle': 'Очистити пошук',
  'Aramana uygun oyun bulunamadı.': 'За запитом ігор не знайдено.',
  'Oyun seçilmedi': 'Гру не вибрано',
  'Daha hızlı ve doğru çeviri için oyun kütüphanesinde oyunun varsa seç. Listede yoksa oyun seçmeden devam edebilirsin.':
      'Якщо ваша гра є в бібліотеці, виберіть її для швидшого й точнішого перекладу. Якщо її немає, можна продовжити без вибору гри.',
  'Seçmeden devam et': 'Продовжити без гри',
  'Oyun kütüphanesini aç': 'Відкрити бібліотеку ігор',
  'Oyun çevirileri hazırlanıyor…': 'Підготовка перекладів гри…',
  'Oyun çevirileri yüklenemedi': 'Не вдалося завантажити переклади гри',
  'Oyun listesi yenilenemedi. Kayıtlı oyunlarını kullanabilirsin.':
      'Не вдалося оновити бібліотеку ігор. Збережені ігри залишаються доступними.',
  'Oyun erişimi doğrulanamadı.': 'Не вдалося перевірити доступ до бібліотеки ігор.',
  'Oyun çeviri dosyası doğrulanamadı.': 'Не вдалося перевірити файл перекладу гри.',
  'Oyun dosyası indirilemedi.': 'Не вдалося завантажити файл гри.',
  'Oyun dosyası çok büyük.': 'Файл гри завеликий.',
  'Konsol: {0}\n': 'Консоль: {0}\n',
  'Çevrildi · {0} Yerel': 'Перекладено · {0} локально',
  'Console Game Translator': 'Console Game Translator',
  'Oyun Çevirmeni': 'Console Game Translator',
  'Oyununu kendi dilinde yaşa': 'Насолоджуйтеся грою рідною мовою',
  'Ayar kaydedilemedi': 'Не вдалося зберегти налаштування',
  'Uygulama dili': 'Мова застосунку',
  'Uygulamanın arayüzü şu anda Türkçe. Çeviri kaynak ve hedef dilleri ana ekrandaki dil bölümünden seçebilirsin.':
      'Виберіть мову інтерфейсу застосунку. Мови перекладу ігор вибираються окремо на головному екрані.',
  'Model C hazır': 'Model C готова',
  'HPLT İngilizce → Türkçe paketi çevrimdışı kullanıma hazır.':
      'Пакет HPLT англійська → турецька готовий до роботи офлайн.',
  'Model C indirilemedi': 'Не вдалося завантажити Model C',
  'İnternet bağlantını kontrol edip tekrar dene.':
      'Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'Dil paketi hazır': 'Мовний пакет готовий',
  'Seçilen hedef dil çevrimdışı kullanıma hazır.': 'Вибрана цільова мова готова до роботи офлайн.',
  'Model indirilemedi': 'Не вдалося завантажити модель',
  'İnternet bağlantını kontrol et.': 'Перевірте з’єднання з інтернетом.',
  'Dil seçilemedi': 'Не вдалося вибрати мову',
  'Tekrar dene.': 'Спробуйте ще раз.',
  'Model değiştirilemez': 'Модель не можна змінити',
  'Çeviri devam ederken model değiştirilemez. Önce çeviriyi durdurup tekrar dene.':
      'Модель не можна змінити під час перекладу. Зупиніть переклад і спробуйте ще раз.',
  'Motor seçilemedi': 'Не вдалося вибрати перекладач',
  'Dil çiftine uygun paketi seçip indir.': 'Виберіть і завантажте пакет для своєї мовної пари.',
  '{0} / {1} adım tamamlandı': 'Виконано кроків: {0} / {1}',
  'Bir daha gösterme': 'Більше не показувати',
  'Yine de başlat': 'Усе одно почати',
  'Android TV’yi eşleştir': 'Створіть пару з Android TV',
  'TV açık ve telefonla aynı Wi-Fi ağına bağlı olsun. İlk eşleştirme için TV uygulamasını açıp ekrandaki 6 haneli kodu gir. Eşleştirmeden sonra TV uygulamasını açmadan bağlanabilirsin.':
      'Тримайте телевізор увімкненим і в тій самій мережі Wi-Fi, що й телефон. Для першої пари відкрийте застосунок на телевізорі та введіть 6-значний код з екрана. Потім можна підключатися без відкривання застосунку на телевізорі.',
  'TV bulunamadı. TV’nin açık ve iki cihazın aynı Wi-Fi ağında olduğundan emin ol.':
      'Телевізор не знайдено. Перевірте, чи його ввімкнено та чи обидва пристрої в одній мережі Wi-Fi.',
  'Bir TV bulundu.': 'Знайдено один телевізор.',
  '{0} TV bulundu. Kendi TV ekranındaki adresle eşleşeni seç.':
      'Знайдено телевізорів: {0}. Виберіть адресу, показану на вашому телевізорі.',
  'Ağ taraması yapılamadı. Aynı Wi-Fi ağını kontrol et.':
      'Не вдалося виконати пошук у мережі. Перевірте, чи обидва пристрої в одній мережі Wi-Fi.',
  'TV aranıyor…': 'Пошук телевізорів…',
  'TV’yi ağda bul': 'Знайти телевізор у мережі',
  'TV ekranındaki adresle eşleşeni seç': 'Виберіть адресу, показану на телевізорі',
  'TV ekranındaki adres': 'Адреса, показана на телевізорі',
  'TV ekranındaki 6 haneli kod': '6-значний код, показаний на телевізорі',
  'Bağlantıyı iptal et': 'Скасувати підключення',
  'İptal': 'Скасувати',
  'TV kimliğini doğrula': 'Перевірте ідентифікатор телевізора',
  'Bu değer TV ekranındaki “Güvenli bağlantı kimliği” ile aynı mı? Yalnızca tamamı eşleşiyorsa onayla.':
      'Чи збігається це з «Secure connection identity» на екрані телевізора? Підтверджуйте, лише якщо збігається все значення.',
  'Eşleşmiyor / İptal': 'Не збігається / Скасувати',
  'Tamamı eşleşiyor': 'Усе збігається',
  'Android TV eşleştirildi. Altyazılar bağlantı açılınca TV’ye gönderilir.':
      'Пару з Android TV створено. Субтитри надсилатимуться на нього після підключення.',
  'TV’ye bağlanılamadı. Adres, kod ve aynı Wi-Fi ağını kontrol et.':
      'Не вдалося підключитися до телевізора. Перевірте адресу, код і мережу Wi-Fi.',
  'Bağlanıyor…': 'Підключення…',
  'Eşleştir ve bağlan': 'Створити пару й підключити',
  'Türkçe': 'Турецька',
  'Oyun seçilmedi · canlı çeviri kullanılıyor': 'Гру не вибрано · перекладається наживо',
  'Oyun çeviri dosyası yükleniyor…': 'Завантаження файлу перекладу гри…',
  'Seçili oyun katalogda bulunamadı.': 'Вибрану гру не знайдено в каталозі.',
  'Oyun kataloğu okunamadı.': 'Не вдалося прочитати каталог ігор.',
  'Oyun çeviri verisi belleğe alınamadı.': 'Не вдалося завантажити дані перекладу гри в пам’ять.',
  '{0} seçili': 'Вибрано: {0}',
  'Unable to load asset': 'Не вдалося завантажити джерело',
  'Oyun çeviri dosyası bulunamadı.': 'Файл перекладу гри не знайдено.',
  'Oyun çevirileri Premium ya da ücretsiz deneme ile indirilir. Denemeyi başlatmak için hesabınla giriş yap.':
      'Переклади ігор завантажуються з Premium або під час безплатного пробного періоду. Щоб почати його, увійдіть в обліковий запис.',
  'Ücretsiz denemen bitti. Oyun çevirilerini indirmek için Premium al.':
      'Безплатний пробний період закінчився. Щоб завантажувати переклади ігор, придбайте Premium.',
  'Oyun çeviri verisi okunamadı.': 'Не вдалося прочитати дані перекладу гри.',
  'Seçili modelin dil paketleri okunamadı.': 'Не вдалося прочитати мовні пакети вибраної моделі.',
  'Dil paketi indirilemedi.': 'Не вдалося завантажити мовний пакет.',
  'Dil paketi indirilemedi': 'Не вдалося завантажити мовний пакет',
  'Bağlantını kontrol edip tekrar dene.': 'Перевірте з’єднання та спробуйте ще раз.',
  'Model C • HPLT v2.0': 'Model C • HPLT v2.0',
  'İngilizce → Türkçe • çevrimdışı • yaklaşık 80 MB • 64-bit ARM Android. HPLT v2.0 tabanlı INT8 CTranslate2 paketi.':
      'Англійська → турецька • офлайн • близько 80 МБ • 64-бітний ARM Android. Пакет INT8 CTranslate2 на основі HPLT v2.0.',
  'HPLT İngilizce → Türkçe': 'HPLT англійська → турецька',
  'İndirildi • cihazda hazır': 'Завантажено • готово на пристрої',
  'İndirilmedi': 'Не завантажено',
  'Hazır': 'Готово',
  'İndir': 'Завантажити',
  'Atıf: HPLT, translate-en-tr-v2.0-hplt_opus; WindyTranslate INT8 dönüşümü. CC BY 4.0.':
      'Авторство: HPLT, translate-en-tr-v2.0-hplt_opus; перетворення WindyTranslate INT8. CC BY 4.0.',
  'Model A hedef dilleri': 'Цільові мови Model A',
  'Model B dilleri': 'Мови Model B',
  'İngilizceden seçtiğin dile çevrimdışı paket indir.':
      'Завантажте офлайн-пакет для перекладу з англійської вибраною мовою.',
  'İndirilen diller seçili çeviri motorunda kullanılabilir.':
      'Завантажені мови можна використовувати з вибраним перекладачем.',
  'Durumu yenile': 'Оновити стан',
  'Dil seçenekleri yüklenemedi.': 'Не вдалося завантажити параметри мов.',
  'Yeniden dene': 'Спробувати ще раз',
  'İndirildi • İngilizceden kullanılabilir': 'Завантажено • доступно з англійської',
  'İndirilmedi • yaklaşık 20 MB': 'Не завантажено • близько 20 МБ',
  'Seçili': 'Вибрано',
  'Seç': 'Вибрати',
  'İndirildi • çeviri seçiminde kullanılabilir': 'Завантажено • доступно для перекладу',
  'Android TV’ye bağlanılıyor': 'Підключення до Android TV',
  'Bağlantı tamamlanınca çeviriyi başlatabilirsin.':
      'Переклад можна почати, коли з’єднання буде готове.',
  'Hedef dil paketi gerekli': 'Потрібен пакет цільової мови',
  'Model A için seçili hedef dil paketini önce indir.':
      'Спершу завантажте пакет вибраної цільової мови для Model A.',
  'Model C paketi gerekli': 'Потрібен пакет Model C',
  'HPLT İngilizce → Türkçe paketini önce indir.':
      'Спершу завантажте пакет HPLT англійська → турецька.',
  'Çeviri durdurulamadı': 'Не вдалося зупинити переклад',
  'Önce PlayStation 5’i kurup kaydet.': 'Спершу налаштуйте й зареєструйте PlayStation 5.',
  'Android TV gerekli': 'Потрібен Android TV',
  'Önce Android TV’yi eşleştirip bağla.':
      'Спершу створіть пару з Android TV і підключіться до нього.',
  'Dil paketleri hazırlanamadı': 'Не вдалося підготувати мовні пакети',
  'Çeviri başlatılamadı': 'Не вдалося почати переклад',
  'PS5 durumu okunamadı': 'Не вдалося отримати стан PS5',
  'Lütfen birkaç saniye sonra tekrar dene.': 'Спробуйте ще раз за кілька секунд.',
  'PS5’e bağlanılıyor': 'Підключення до PS5',
  'Bağlantı tamamlanana kadar PS5 kaydını kaldıramazsın. Biraz bekleyip tekrar dene.':
      'Реєстрацію PS5 не можна видалити під час підключення. Трохи зачекайте й спробуйте ще раз.',
  'PS5 görüntüsü yenileniyor': 'Відновлення відео PS5',
  'Remote Play bağlantısı açık. Görüntü yüzeyi hazırlanıyor.':
      'Remote Play підключено. Готується поверхня відео.',
  'Remote Play bağlantısı kesilsin mi?': 'Відключити Remote Play?',
  'PS5’teki Remote Play oturumu ve devam eden çeviri durur. PS5 kaydın korunur; daha sonra yeniden bağlanabilirsin.':
      'Сеанс PS5 Remote Play і поточний переклад буде зупинено. Реєстрація PS5 залишиться збереженою, тож ви зможете підключитися пізніше.',
  'Bağlantıyı kes': 'Відключити',
  'Remote Play kesildi. PS5 kaydı korundu.': 'Remote Play відключено. Реєстрацію PS5 збережено.',
  'Bağlantı kesilemedi': 'Не вдалося відключити',
  'Kayıtlı PS5 kaldırılsın mı?': 'Видалити зареєстровану PS5?',
  'Bu işlem telefondaki kayıtlı PS5 ve PSN eşleştirme bilgilerini siler. Tekrar eklemek için Sony hesabını doğrulayıp PS5’i yeniden kaydetmen gerekir. Kurulum genellikle yaklaşık 2–5 dakika sürer; Sony hesabı doğrulaması veya ağ bağlantısı yavaşsa daha uzun sürebilir.\n\nDevam etmek istiyor musun?':
      'Збережені дані пари PS5 та PSN буде видалено з телефона. Щоб додати її знову, потрібно підтвердити обліковий запис Sony і заново зареєструвати PS5. Зазвичай це займає 2–5 хвилин; перевірка облікового запису Sony або повільна мережа можуть забрати більше часу.\n\nПродовжити?',
  'PS5’i kaldır': 'Видалити PS5',
  'Remote Play açık': 'Remote Play активний',
  'Önce Remote Play bağlantısını kes. PS5 kaydı bağlantı kapandıktan sonra kaldırılabilir.':
      'Спершу відключіть Remote Play. Потім можна видалити реєстрацію PS5.',
  'PS5 kayıtlı cihazlardan kaldırıldı.': 'PS5 видалено зі збережених пристроїв.',
  'PS5 kaldırılamadı': 'Не вдалося видалити PS5',
  'Çeviri başladı': 'Переклад розпочато',
  'Daha doğru sonuç için oyundaki yazıların bulunduğu OCR alanlarını ve çevrilen altyazının ekranda gösterileceği alanı ayarla. Bu ayarlar her oyun görüntüsüne göre değişebilir.':
      'Для точніших результатів налаштуйте області OCR навколо тексту гри та місце показу перекладених субтитрів. Налаштування можуть відрізнятися залежно від гри.',
  'Daha sonra': 'Пізніше',
  'Alanları ayarla': 'Налаштувати області',
  'Altyazı': 'Субтитри',
  'Ana sayfa': 'Головна',
  'Profil': 'Профіль',
  'Ayarlar': 'Параметри',
  'Altyazı görünümü': 'Вигляд субтитрів',
  'Remote Play bağlı': 'Remote Play підключено',
  'Çeviri açık • görüntü yenileniyor': 'Переклад триває • відновлюється зображення',
  'Çeviri açık • PS5 yeniden bağlanıyor, lütfen bekleyin':
      'Переклад триває • повторне підключення PS5, зачекайте',
  'PS5 kaydı hazır': 'Реєстрація PS5 готова',
  'Kurulu değil': 'Не налаштовано',
  'Bağlı': 'Підключено',
  'Yeniden bağlanıyor': 'Повторне підключення',
  'Bağlanıyor': 'Підключення',
  'Görüntü yenileniyor': 'Відновлення відео',
  'Lütfen bekleyin': 'Зачекайте',
  'PS5 kaydı kontrol ediliyor…': 'Перевірка реєстрації PS5…',
  'PS5 açılıyor…': 'Відкриття PS5…',
  'Görüntü yenileniyor…': 'Відновлення зображення…',
  'PS5 yeniden bağlanıyor…': 'Повторне підключення до PS5…',
  'PS5’e bağlanıyor…': 'Підключення до PS5…',
  'Remote Play’e dön': 'До Remote Play',
  'Remote Play’i aç': 'До Remote Play',
  'Android TV': 'Android TV',
  'TV’ye bağlantı kuruluyor': 'Підключення до телевізора',
  'TV’deki uygulamamız kapalı görünüyor. TV’de bir kez aç, kendiliğinden bağlanır.':
      'Наш застосунок на телевізорі, схоже, закритий. Відкрийте його там один раз, і він підключиться сам.',
  'TV’ye ulaşılamıyor. TV açık ve telefonla aynı ağda mı bak, sonra TV’deki uygulamamızı bir kez aç.':
      'Телевізор недоступний. Перевірте, чи він увімкнений і в тій самій мережі, що й телефон, і відкрийте на ньому наш застосунок один раз.',
  'TV bu telefonu artık tanımıyor. “TV’yi eşleştir”e dokunup yeniden eşleştir.':
      'Телевізор більше не розпізнає цей телефон. Торкніться «Створити пару з ТВ» і створіть пару знову.',
  'Bağlı • {0}': 'Підключено • {0}',
  'Şifreli': 'Зашифровано',
  'Şifresiz': 'Не зашифровано',
  'Altyazıları TV ekranında göster': 'Показуйте субтитри на екрані телевізора',
  'Eşleştirme kayıtlı • TV bağlı değil': 'Пару збережено • телевізор відключено',
  'Bağlı değil': 'Відключено',
  'Kontrol ediliyor': 'Перевірка',
  'TV’ye bağlanıyor…': 'Підключення до телевізора…',
  'TV durumu kontrol ediliyor…': 'Перевірка стану телевізора…',
  'Yeniden eşleştir': 'Нова пара',
  'TV’yi eşleştir': 'Створити пару з ТВ',
  'Tekrar dene': 'Спробувати ще раз',
  '{0}  •  OYUNUNA KENDİ DİLİNDE DEVAM ET': '{0}  •  ГРАЙТЕ ДАЛІ РІДНОЮ МОВОЮ',
  'Kayıtlı': 'Збережено',
  'ÇEVİRİ DİLLERİ': 'МОВИ ПЕРЕКЛАДУ',
  'Oyun Kütüphanesi': 'Бібліотека ігор',
  'Daha hızlı ve kaliteli bir çeviri deneyimi için oynadığın oyun listede varsa seç.':
      'Якщо ваша гра є у списку, виберіть її. Переклад буде швидшим і якіснішим.',
  'Oyun listesi yükleniyor…': 'Завантаження ігор…',
  'Güncel oyun listesi alınamadı. İnternet bağlantını kontrol edip tekrar dene.':
      'Не вдалося оновити список ігор. Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'seçili': 'вибрано',
  'Oyun seçimini kaldır': 'Скасувати вибір гри',
  'ÇEVİRİ MODELİ': 'МОДЕЛЬ ПЕРЕКЛАДУ',
  'En iyi çeviri için Oyun Kütüphanesi’ni öneriyoruz. Oyunun listede yoksa DeepL veya Gemini’yi, bunlara erişimin yoksa yerel modelleri kullanabilirsin.':
      'Для найкращого перекладу радимо бібліотеку ігор. Якщо вашої гри там немає, спробуйте DeepL або Gemini. Якщо не можете ними скористатися, виберіть локальну модель.',
  'Model A - Yerel Kaliteli': 'Model A - локальна, висока якість',
  'Model B - Yerel Hızlı': 'Model B - локальна, швидка',
  'Önce yaklaşık 80 MB HPLT model paketini indir.':
      'Спершу завантажте пакет моделі HPLT (близько 80 МБ).',
  'İngilizceden seçtiğin hedef dile ait paketi indir.':
      'Завантажте пакет з англійської вибраною цільовою мовою.',
  'Seçtiğin kaynak ve hedef dillerin paketlerini indir.':
      'Завантажте пакети вибраних вихідної та цільової мов.',
  'Dilleri görüntüle ve indir': 'Переглянути й завантажити мови',
  'Bu motor için kaynak dili İngilizce, hedef dili yukarıdaki seçim olmalı.':
      'Для цього перекладача використовуйте англійську як вихідну мову й цільову мову, вибрану вище.',
  'Model C yalnızca İngilizce → Türkçe dil çiftiyle çalışır.':
      'Model C підтримує лише англійська → турецька.',
  'Diller yükleniyor…': 'Завантаження мов…',
  'Kaynak dil seçin': 'Виберіть вихідну мову',
  'Hedef dil seçin': 'Виберіть цільову мову',
  'Hedef dil seçilmedi': 'Цільову мову не вибрано',
  'Çeviriye başlamadan önce altyazıların çevrileceği dili seç.':
      'Перед початком виберіть мову, якою перекладати субтитри.',
  'durum kontrol ediliyor': 'перевірка стану',
  'ÇEVİRİYİ DURDUR': 'ЗУПИНИТИ ПЕРЕКЛАД',
  'ÇEVİRİYİ BAŞLAT': 'ПОЧАТИ ПЕРЕКЛАД',
  'Bağlantı hazırlanıyor…': 'Підготовка з’єднання…',
  'Android TV’ye bağlanılıyor…': 'Підключення до Android TV…',
  'Remote Play ve altyazı akışı durdurulur': 'Зупиняє Remote Play і надсилання субтитрів',
  'Önce PS5 kurulumunu tamamla': 'Спершу завершіть налаштування PS5',
  'Başlamak için Android TV’yi eşleştir': 'Почніть зі створення пари з Android TV',
  'PS5’e bağlanır ve altyazılar TV’de başlar': 'Підключає PS5 і вмикає субтитри на ТВ',
  'Kurulum rehberi': 'Посібник із налаштування',
  'Oyun kataloğunda "{0}" alanı eksik.': 'У каталозі ігор бракує поля «{0}».',
  'Hesabını sil': 'Видалити обліковий запис',
  'Uygulamadaki hesabın kalıcı olarak silinir ve oturumun kapatılır. Tekrarlanan denemeleri önleyen bitiş kaydı saklanır. Bu işlem Google Play aboneliğini iptal etmez; aboneliğini Google Play’den yönetebilirsin.':
      'Ваш обліковий запис застосунку буде остаточно видалено, і ви вийдете з нього. Запис про завершення пробного періоду зберігається, щоб його не можна було повторити. Підписка Google Play при цьому не скасовується; керуйте нею в Google Play.',
  'Vazgeç': 'Скасувати',
  'Hesabımı sil': 'Видалити мій обліковий запис',
  'Hesabın silindi ve oturumun kapatıldı.': 'Ваш обліковий запис видалено, і ви вийшли з нього.',
  'Sayfa açılamadı. Biraz sonra tekrar dene.': 'Не вдалося відкрити сторінку. Спробуйте пізніше.',
  'Haftalık': 'Тижневий',
  'Aylık': 'Місячний',
  'Yıllık': 'Річний',
  'Süresiz': 'Довічний',
  'Premium': 'Premium',
  'yıl': 'рік',
  'dönem': 'період',
  'Kalan deneme: {0}. Süre Remote Play bağlantısı başladığında kesintisiz işler. Uygulamayı kapatsan da süre devam eder. Otomatik ücret alınmaz.':
      'Залишилося пробного часу: {0}. Відлік іде безперервно від підключення Remote Play, навіть якщо закрити застосунок. Кошти автоматично не списуються.',
  'Google girişin tamamlandı. Ücretsiz denemen, Çeviriyi başlat düğmesine basıp Remote Play bağlantısı kurulduğunda başlayacak.':
      'Ви ввійшли через Google. Безплатний пробний період почнеться, коли ви натиснете «Почати переклад» і підключиться Remote Play.',
  'Deneme henüz hazır değil. İnternet bağlantını kontrol edip tekrar dene.':
      'Пробний період ще не готовий. Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'Ücretsiz denemenin bitmesine {0} dakika kaldı. Paketler mobil uygulamada.':
      'Безплатний пробний період закінчиться через {0} хв. Тарифи є в мобільному застосунку.',
  'Ücretsiz denemen sona erdi. Devam etmek için mobil uygulamada bir paket seç.':
      'Безплатний пробний період закінчився. Щоб продовжити, виберіть тариф у мобільному застосунку.',
  'Ücretsiz denemen sona erdi. Çeviriye devam etmek için bir paket seçebilirsin.':
      'Безплатний пробний період закінчився. Щоб перекладати далі, виберіть тариф.',
  'Ücretsiz çeviriyi dene': 'Спробуйте переклад безплатно',
  'Google ile ücretsiz dene': 'Спробувати безплатно з Google',
  'Deneme süresi alınamadı. İnternet bağlantını kontrol edip aşağı çekerek yenile.':
      'Не вдалося завантажити тривалість пробного періоду. Перевірте з’єднання та потягніть униз, щоб оновити.',
  'Google Play denemen {0} tarihine kadar aktif. Ücret alınmasını istemiyorsan deneme bitmeden Google Play’den iptal et.':
      'Пробний період Google Play діє до {0}. Щоб уникнути оплати, скасуйте його в Google Play до завершення.',
  'Deneme aboneliğinin yenilenmesi iptal edildi. {0} tarihine kadar çeviriyi kullanabilirsin.':
      'Поновлення пробної підписки скасовано. Перекладати можна до {0}.',
  'Premium aktif. Aboneliğini Google Play’den yönetebilirsin.':
      'Premium активний. Підпискою можна керувати в Google Play.',
  'Yenileme iptal edildi. {0} tarihine kadar Premium erişimin sürer.':
      'Поновлення скасовано. Доступ до Premium триває до {0}.',
  'Süresiz Premium erişimin aktif.': 'Довічний доступ до Premium активний.',
  'Satın alma durumu doğrulanamadı. İnternete bağlanıp durumu yenile.':
      'Не вдалося перевірити стан покупки. Підключіться до інтернету й оновіть його.',
  '{0} · tek ödeme, otomatik yenilenmez.':
      '{0} · одноразовий платіж, без автоматичного поновлення.',
  '{0} / {1}. Aboneliğin otomatik yenilenir; Google Play’den iptal edebilirsin.':
      '{0} / {1}. Підписка поновлюється автоматично; скасувати її можна в Google Play.',
  'Süresiz satın al': 'Купити довічний доступ',
  'Abone ol': 'Оформити підписку',
  'Premium aktif': 'Premium активний',
  'Erişim durumunu yenilemek için aşağı çek.': 'Потягніть униз, щоб оновити стан доступу.',
  'Çeviriye devam et': 'Продовжити переклад',
  'Deneme için Google ile giriş yap': 'Увійти через Google і спробувати',
  'Satın alınabilir paket bulunamadı. Biraz sonra tekrar dene.':
      'Немає доступних тарифів. Спробуйте пізніше.',
  'Deneme uygunluğu ve son ödeme koşulları Google Play ekranında gösterilir.':
      'Право на пробний період і остаточні умови оплати показуються в Google Play.',
  'Geri yükleme için biraz bekle': 'Зачекайте перед повторним відновленням',
  'Satın alımları geri yükle': 'Відновити покупки',
  'Google hesabı': 'Обліковий запис Google',
  'Çıkış yap': 'Вийти',
  'Google Play aboneliğini yönet / iptal et': 'Керувати підпискою Google Play / скасувати її',
  'Gizlilik politikası': 'Політика конфіденційності',
  'Kullanım şartları': 'Умови використання',
  'Sık Sorulan Sorular': 'Поширені запитання',
  'Yanıtları görmek için bir soruya dokun.': 'Торкніться запитання, щоб побачити відповідь.',
  'Süresiz erişim aktif': 'Довічний доступ активний',
  'Kalan deneme: {0}': 'Залишилося пробного часу: {0}',
  'Mağaza denemesi aktif': 'Пробний період магазину активний',
  'Deneme süresi sona erdi': 'Пробний період закінчився',
  'Erişim doğrulaması gerekiyor': 'Потрібно перевірити доступ',
  'Paketleri ve erişim durumunu görüntüle': 'Переглянути тарифи та стан доступу',
  'Hesabın, aboneliğin ve yardım. Yenilemek için aşağı çek.':
      'Обліковий запис, підписка й допомога. Потягніть униз, щоб оновити.',
  'Oyununa kaldığın yerden devam et': 'Продовжуйте з того місця, де зупинилися',
  'Google hesabın': 'Ваш обліковий запис Google',
  'Deneme ve hesap işlemleri için Google hesabınla giriş yap.':
      'Увійдіть з обліковим записом Google, щоб отримати пробний період і параметри облікового запису.',
  'Google ile giriş yap': 'Увійти через Google',
  'Aboneliğim': 'Моя підписка',
  'Hediye kodunu kullan': 'Використати подарунковий код',
  'Google Play hediye veya promosyon kodu': 'Подарунковий або промокод Google Play',
  'Tekrar denemeden önce kısa bir süre bekle.': 'Трохи зачекайте перед наступною спробою.',
  'Önceki satın alımlarını Google Play’den geri getir.':
      'Відновіть попередні покупки з Google Play.',
  'PS5 kaydı başarılı.\n{0}': 'PS5 успішно зареєстровано.\n{0}',
  'Kayıt sonucu alınamadı.': 'Результат реєстрації не отримано.',
  '{0}\nHata kodu: {1}': '{0}\nКод помилки: {1}',
  'PS5 kaydı başarısız.': 'Не вдалося зареєструвати PS5.',
  'Beklenmeyen hata: {0}': 'Неочікувана помилка: {0}',
  'PS5 kayıtlı': 'PS5 зареєстровано',
  'OCR bekliyor': 'Очікування OCR',
  'Arka plan dönüşü için Remote Play yeniden kuruluyor.':
      'Відновлення Remote Play після повернення з фону.',
  'Bağlandı': 'Підключено',
  'PS5 kullanıcı giriş PIN’i gerekiyor': 'Потрібен PIN-код входу користувача PS5',
  'Konsol kullanıcı PIN ekranını bekliyor. Bu uygulamada PIN girişi henüz eklenmedi.':
      'Консоль очікує PIN-код користувача. Цей застосунок ще не підтримує введення PIN-коду.',
  'Bağlantı kesildi': 'Відключено',
  'already in use': 'уже використовується',
  'yüzey': 'поверхня',
  'arka plan': 'фон',
  'Bağlantı hatası': 'Помилка з’єднання',
  'kopya {0} ms, kırpma {1} ms, filtre {2} ms, OCR {3} ms (güven {4}) , {5}×{6}':
      'копія {0} мс, вирізка {1} мс, фільтр {2} мс, OCR {3} мс (упевненість {4}), {5}×{6}',
  'kıyas': 'порівняти',
  'Çeviri erişimi sona erdi veya doğrulanamadı. Premium ekranını kontrol et.':
      'Доступ до перекладу закінчився або його не вдається перевірити. Перегляньте екран Premium.',
  'Altyazı ayarları kaydedilemedi: {0}': 'Не вдалося зберегти налаштування субтитрів: {0}',
  'Altyazı ayarları kaydedildi.': 'Налаштування субтитрів збережено.',
  'Remote Play açık değil': 'Remote Play неактивний',
  'Seçili alan tek karede taranıyor…': 'Сканування вибраної області в одному кадрі…',
  'Seçili alan sıfırlandı ve kaydedildi.': 'Вибрану область скинуто й збережено.',
  'Tam ortaya hizala · %50': 'Вирівняти по центру · 50%',
  'Arka plan konumu ve boyutu': 'Розташування й розмір фону',
  'Konum ve boyut': 'Розташування й розмір',
  'Tümünü ortala': 'Центрувати все',
  'Yatay merkez': 'Центр по горизонталі',
  'Dikey merkez': 'Центр по вертикалі',
  'Genişlik': 'Ширина',
  'Yükseklik': 'Висота',
  'Remote Play bağlantısı korunuyor; görüntü yüzeyi yenileniyor.':
      'Remote Play залишається підключеним; відновлюється поверхня відео.',
  'Canlı oyun görüntüsü bağlantı kurulunca görünür.': 'Зображення гри з’явиться після підключення.',
  'Altyazı alanı': 'Область субтитрів',
  'Arka plan alanı': 'Область фону',
  'OCR alanı': 'Область OCR',
  'Altyazı önizlemesi': 'Зразок субтитрів',
  'Turkuaz çerçeveler çevirinin gösterileceği yerlerdir. Her alanı seçip görüntüde taşıyabilir ve boyutlandırabilirsin.':
      'Бірюзові рамки показують, де з’явиться переклад. Виберіть область і перемістіть її або змініть розмір на попередньому перегляді.',
  'Sarı çerçeve oyundaki yazının taranacağı OCR alanıdır.':
      'Жовта рамка — це область OCR, у якій читається текст гри.',
  'Altyazı {0}': 'Субтитр {0}',
  'Altyazı alanı ekle': 'Додати область субтитрів',
  'Seçili alanı sil': 'Видалити вибрану область',
  'OCR alanı ekle': 'Додати область OCR',
  'Seçili OCR alanını sil': 'Видалити вибрану область OCR',
  'OCR ipucu: Oyun ayarları izin veriyorsa İngilizce altyazının arka planını açıp opaklığını artır. Koyu zemin ve açık renk yazı, metnin daha net okunmasına ve çevirinin iyileşmesine yardımcı olabilir.':
      'Порада щодо OCR: якщо гра дозволяє, увімкніть фон англійських субтитрів і зробіть його менш прозорим. Світлий текст на темному фоні легше читати, і переклад стає кращим.',
  'Altyazı kutusunu sıfırla': 'Скинути рамку субтитрів',
  'Seçili OCR alanını sıfırla': 'Скинути вибрану область OCR',
  'Son OCR: {0}\n{1}': 'Останній OCR: {0}\n{1}',
  'Ham/filtreli OCR kıyasla': 'Порівняти оригінальний / фільтрований OCR',
  'OCR tarama sıklığı: {0}': 'Частота читання OCR: {0}',
  'OCR {0} diyalog filtresi': 'Фільтр діалогів OCR {0}',
  'Arka plan oyunun renginde olsun': 'Підлаштувати фон до гри',
  'Çeviriyi İngilizce altyazının üstünde göster':
      'Показувати переклад поверх англійських субтитрів',
  'Altyazı {0} İngilizce metnin üstünde': 'Субтитр {0} розміщено поверх англійської',
  'Sabit konuma dön': 'Повернути фіксоване місце',
  'OCR {0} görüntü ön işlemesi': 'Попередня обробка зображення OCR {0}',
  'Ham görüntü': 'Оригінальне зображення',
  'Gri tonlama + kontrast': 'Відтінки сірого + контраст',
  'Adaptif eşikleme': 'Адаптивний поріг',
  'Kenar keskinleştirme': 'Підсилення контурів',
  'Yerel kontrast (ışık/parlama)': 'Локальний контраст (світло / відблиски)',
  'Hassas eşik · açık yazı': 'М’який поріг · світлий текст',
  'Hassas eşik · koyu yazı': 'М’який поріг · темний текст',
  'Hassas eşik · otomatik yön': 'М’який поріг · автополярність',
  'Sarı yazı · mavi/soğuk zemin': 'Жовтий текст · синій / холодний фон',
  'Otomatik renk kanalı': 'Автоматичний канал кольору',
  'OCR görüntü ön işlemesi': 'Попередня обробка зображення OCR',
  'Yalnızca seçili OCR kırpımına uygulanır. Otomatik renk kanalı her karede kırpımdaki RGB kanallarının kontrastını ölçüp o sahnede en çok ayrım sağlayanı seçer; farklı yazı ve arka plan renklerine uyum sağlamayı dener. Sarı yazı seçeneği yalnızca sarı yazı/mavi-soğuk zemin içindir.':
      'Застосовується лише до вибраної вирізки OCR. Автоматичний канал кольору вимірює контраст каналів RGB у кожному кадрі й вибирає той, що відокремлює найчіткіше, тож підлаштовується до різних кольорів тексту й фону. Варіант для жовтого тексту призначено лише для жовтого тексту на синьому або холодному фоні.',
  'OCR alanı büyütme': 'Збільшення області OCR',
  '1× · hızlı': '1× · швидко',
  '2× · küçük yazı': '2× · дрібний текст',
  'Ölçek uygulamadan seçilir ve yalnızca OCR kırpımına uygulanır; oyun görüntüsü değişmez. 1× en hızlısı, 1,5× genelde dengeli seçim, 2× küçük karakterler içindir. 1600 piksel genişlik sınırı korunur.':
      'Збільшення вибирається в застосунку й діє лише на вирізку OCR; відео гри не змінюється. 1× — найшвидше, 1,5× зазвичай збалансоване, а 2× — для дрібних літер. Обмеження ширини 1600 пікселів діє і тут.',
  'OCR alanı boş kalırsa tut: {0} sn': 'Тримати субтитри, коли область OCR порожня: {0} с',
  'Metin yenilenmezse gizle: {0} sn': 'Приховувати, якщо текст не змінюється: {0} с',
  'Yazı boyutu: {0}': 'Розмір шрифту: {0}',
  'Arka plan saydamlığı: {0}%': 'Прозорість фону: {0}%',
  'Arka plan kutusu': 'Рамка фону',
  'Yalnızca yazı kadar': 'За текстом',
  'Seçili alanı doldur': 'Заповнити вибрану область',
  'Arka plan alanını ayarla': 'Редагувати область фону',
  'Arka plan rengi': 'Колір фону',
  'Yazı rengi': 'Колір тексту',
  'Hizalama ve kalınlık': 'Вирівнювання й товщина',
  'Sola hizala': 'Ліворуч',
  'Kalın': 'Жирний',
  'Normal': 'Звичайний',
  'Renk seç · #{0}': 'Вибрати колір · #{0}',
  'Parlaklık': 'Яскравість',
  'Rengi uygula': 'Застосувати колір',
  'İpucu: Oyunda altyazı arka planını aç, OCR daha iyi okur.':
      'Порада: увімкніть у грі фон субтитрів, щоб OCR читав точніше.',
  'Altyazı arka planı kapalıyken ve açıkken OCR karşılaştırması':
      'Порівняння OCR із вимкненим і ввімкненим фоном субтитрів',
  'Anladım': 'Зрозуміло',
  'Görüntü alanı hazırlanıyor…': 'Підготовка поверхні відео…',
  'Görüntü alanı hazır değil': 'Поверхня відео не готова',
  'Remote Play görüntüsü oluşturulamadı. Ekranı yenileyip tekrar dene.':
      'Не вдалося створити область перегляду Remote Play. Оновіть екран і спробуйте ще раз.',
  'Bağlantı başlatılamadı': 'Не вдалося почати підключення',
  'Remote Play yeniden bağlanıyor… {0} sn. Lütfen bekleyin ({1}/4)':
      'Повторне підключення Remote Play… {0} с. Зачекайте ({1}/4)',
  'PS5 bağlantısı kapatılıyor…': 'Завершення з’єднання з PS5…',
  'PS5 Remote Play': 'PS5 Remote Play',
  'Görüntü gizli • Remote Play ve OCR çalışıyor':
      'Зображення приховано • Remote Play і OCR працюють',
  'Görüntüyü göster': 'Показати зображення',
  'Mobil görüntüyü gizle': 'Приховати зображення на телефоні',
  'Çeviri hazırlanıyor…': 'Підготовка перекладу…',
  'Deneme bitti': 'Пробний період закінчився',
  'Ana kullanıcıda oynamak için Remote Play oturumunu açık tut. PS5’e bağlı kumandada PS tuşuna basıp ana kullanıcıyı seç; Remote Play hesabından çıkma veya bağlantıyı kesme.':
      'Щоб грати з основним користувачем, залиште сеанс Remote Play відкритим. Натисніть кнопку PS на контролері, підключеному до PS5, і виберіть основного користувача; не виходьте з облікового запису Remote Play і не відключайте його.',
  'Altyazı alanlarını ve ayarlarını aç': 'Відкрити області та налаштування субтитрів',
  'Bağlantı kesiliyor…': 'Відключення…',
  'PS5 yeniden denenecek…': 'PS5 спробує ще раз…',
  'Çeviriyi durdur': 'Зупинити переклад',
  'PS5’e bağlan': 'Підключитися до PS5',
  'PS5 kaydı siliniyor…': 'Видалення реєстрації PS5…',
  'Bağlantıyı kes, kayıtları sil ve çık': 'Відключити, видалити записи й вийти',
  'Tarayıcı açılamadı. Lütfen tekrar dene.': 'Не вдалося відкрити браузер. Спробуйте ще раз.',
  'Panoda yapıştırılacak bir bağlantı yok.': 'У буфері обміну немає посилання для вставлення.',
  'PSN hesabı doğrulanamadı. Tekrar dene.':
      'Не вдалося підтвердити обліковий запис PSN. Спробуйте ще раз.',
  'PSN doğrulaması başarısız.': 'Не вдалося пройти перевірку PSN.',
  'PSN hesabını bağla': 'Підключіть свій обліковий запис PSN',
  'Yapıştır': 'Вставити',
  'Yardım': 'Допомога',
  'Bağlantı ve çeviri hakkında yanıtlar': 'Відповіді про підключення й переклад',
  'Tamamladığın adımları yeniden incele': 'Переглянути виконані кроки',
  'Bize e-posta gönder': 'Напишіть нам',
  'Uygulama hakkında': 'Про застосунок',
  'Sürüm': 'Версія',
  '{0} varsayılan profil seçildi.': 'Типовий профіль: {0}.',
  'Bu isimde bir oyun profili zaten var.': 'Профіль гри з такою назвою вже існує.',
  'Altyazı ayarları': 'Налаштування субтитрів',
  'Oyun profili ekle': 'Додати профіль гри',
  'Henüz oyun profili yok. Her oyun için OCR alanlarını ve altyazı görünümünü ayrı kaydedebilirsin.':
      'Профілів ігор ще немає. Збережіть для кожної гри власні області OCR і вигляд субтитрів.',
  'İlk profili oluştur': 'Створити перший профіль',
  'Bir oyun profilini açıp OCR ve altyazı konumunu ayrı ayrı düzenle. Yıldızlı profil uygulama açılışında varsayılan olarak kullanılır.':
      'Відкрийте профіль гри, щоб окремо налаштувати в ньому розташування OCR і субтитрів. Профіль із зірочкою використовується під час запуску застосунку.',
  '{0} → {1} · {2} OCR alanı': '{0} → {1} · областей OCR: {2}',
  'Varsayılan profil': 'Типовий профіль',
  'Uygulama açılışında varsayılan yap': 'Використовувати типово під час запуску застосунку',
  'Oyun profili oluştur': 'Створити профіль гри',
  'Oyun adı': 'Назва гри',
  'Oluştur': 'Створити',
  'Devam eden işlemin tamamlanmasını bekle.': 'Зачекайте, доки завершиться поточна дія.',
  'Tekrar denemek için {0} saniye bekle.': 'Наступна спроба можлива через {0} с.',
  'Satın alma sistemi şu anda Android için kullanılabilir.': 'Покупки зараз доступні на Android.',
  'Satın alma hizmeti henüz kullanıma hazır değil.': 'Сервіс покупок ще не готовий.',
  'Satın alma durumu alınamadı.': 'Не вдалося отримати стан покупки.',
  'Google hesabı doğrulanamadı.': 'Не вдалося підтвердити обліковий запис Google.',
  'Deneme başlatılamadı.': 'Не вдалося почати пробний період.',
  'Hesabını silmek için önce giriş yap.': 'Увійдіть, перш ніж видаляти обліковий запис.',
  'Uygulamadaki hesabın silindi. Oturum temizliği tamamlanamadı; uygulamayı kapatıp yeniden aç.':
      'Обліковий запис застосунку видалено. Не вдалося завершити вихід; закрийте застосунок і відкрийте його знову.',
  'Oturumun değişti. Hesap silme işlemini yeniden başlat.':
      'Сеанс змінився. Почніть видалення облікового запису ще раз.',
  'Google hesabı doğrulanamadı. Hesabın silinmedi.':
      'Не вдалося підтвердити обліковий запис Google. Ваш обліковий запис не видалено.',
  'Abonelik planı yüklenemedi. Paketleri yenileyip tekrar dene.':
      'Не вдалося завантажити тариф підписки. Оновіть тарифи й спробуйте ще раз.',
  'Satın alma yanıtı doğrulanamadı. Satın alımları geri yüklemeyi dene.':
      'Не вдалося перевірити відповідь про покупку. Спробуйте відновити покупки.',
  'Google Play satın alımın bulundu ancak Premium erişimin doğrulanamadı. Yeniden ödeme yapma. Satın alımları geri yükle veya destekle iletişime geç.':
      'Покупку в Google Play знайдено, але доступ до Premium не вдалося підтвердити. Не платіть ще раз. Відновіть покупки або зверніться до підтримки.',
  'Aktif satın alma bulunamadı. Ödeme bekliyorsa tamamlandıktan sonra tekrar dene.':
      'Активної покупки не знайдено. Якщо платіж ще обробляється, спробуйте після його завершення.',
  'Google girişi tamamlanmadı. İptal etmediysen tekrar dene; sorun sürerse destekle iletişime geç.':
      'Вхід через Google не завершено. Якщо ви його не скасовували, спробуйте ще раз; якщо проблема не зникає, зверніться до підтримки.',
  'Google girişi bu sürümde kullanılamıyor. Destekle iletişime geç.':
      'Вхід через Google недоступний у цій версії. Зверніться до підтримки.',
  'Google hesabına giriş yapılamadı. Tekrar dene.': 'Не вдалося ввійти в Google. Спробуйте ще раз.',
  'Google hesabı doğrulanamadı. İnternet bağlantını kontrol edip tekrar dene.':
      'Не вдалося підтвердити обліковий запис Google. Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'Uygulamada giriş yaptığın Google hesabını seçerek tekrar dene.':
      'Спробуйте ще раз і виберіть обліковий запис Google, з яким ви ввійшли в застосунок.',
  'Hesabını silmek için yeniden giriş yapıp tekrar dene.':
      'Увійдіть знову й повторіть видалення облікового запису.',
  'Google hesabı doğrulanamadı. Tekrar giriş yapmayı dene.':
      'Не вдалося підтвердити обліковий запис Google. Спробуйте ввійти ще раз.',
  'Erişim durumu alınamadı. Tekrar dene.': 'Не вдалося отримати стан доступу. Спробуйте ще раз.',
  'Bu satın alım Google Play hesabında zaten aktif. Satın alımları geri yükle.':
      'Ця покупка вже активна у вашому обліковому записі Google Play. Відновіть покупки.',
  'Ödemen Google Play onayı bekliyor. Tamamlandığında erişim durumunu yenile.':
      'Платіж очікує схвалення в Google Play. Після завершення оновіть стан доступу.',
  'Satın alma hizmetine bağlanılamadı. İnternet bağlantını kontrol edip tekrar dene.':
      'Не вдалося підключитися до сервісу покупок. Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'Satın alım başka bir hesaba bağlı görünüyor. Satın aldığın Google Play hesabını kontrol et veya destekle iletişime geç.':
      'Ця покупка, схоже, належить іншому обліковому запису. Перевірте обліковий запис Google Play, з якого її зроблено, або зверніться до підтримки.',
  'Google Play bu hesapta satın almaya izin vermiyor. Mağaza hesabını kontrol et.':
      'Google Play не дозволяє покупки в цьому обліковому записі. Перевірте свій обліковий запис у магазині.',
  'Satın alma hizmeti şu anda kullanılamıyor. Destekle iletişime geç.':
      'Сервіс покупок зараз недоступний. Зверніться до підтримки.',
  'İşlem tamamlanamadı. Biraz sonra tekrar dene.': 'Не вдалося виконати дію. Спробуйте пізніше.',
  'Hizmete bağlanılamadı. İnternet bağlantını kontrol edip tekrar dene.':
      'Не вдалося підключитися до сервісу. Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'Sürüm bilgisi alınamadı': 'Дані про версію недоступні',
  'Bağlantı henüz hazır değil. Lütfen daha sonra tekrar dene.':
      'Це посилання ще не готове. Спробуйте пізніше.',
  'Bağlantı açılamadı. Lütfen tekrar dene.': 'Не вдалося відкрити посилання. Спробуйте ще раз.',
  'E-posta uygulaması açılamadı. Bu adresten bize ulaşabilirsin:':
      'Не вдалося відкрити поштовий застосунок. Ви можете написати нам на цю адресу:',
  'E-posta adresi kopyalandı.': 'Адресу електронної пошти скопійовано.',
  'Adresi kopyala': 'Скопіювати адресу',
  'Oyun kataloğu bir liste değil.': 'Каталог ігор не є списком.',
  'Oyun kataloğu kaydı geçersiz.': 'Недійсний запис у каталозі ігор.',
  'Oyun kataloğunda yinelenen ID var.': 'Каталог ігор містить повторні ID.',
  'user_id pozitif bir tam sayı olmalıdır.': 'user_id має бути додатним цілим числом.',
  'user_id geçerli bir sayısal değer değil.': 'user_id не є дійсним числом.',
  'TV sertifikası doğrulanamadı.': 'Не вдалося перевірити сертифікат телевізора.',
  'TV sertifika kaydı geçersiz.': 'Недійсний запис сертифіката телевізора.',
  'TV adresi veya 6 haneli kod geçersiz.': 'Недійсна адреса телевізора або 6-значний код.',
  'TV kimliği ekrandan doğrulanmalı.': 'Перевірте ідентифікатор телевізора на екрані.',
  'TV bağlantı denemesi iptal edildi.': 'Спробу підключення до телевізора скасовано.',
  'TV kimliği doğrulanmadı.': 'Ідентифікатор телевізора не підтверджено.',
  'User disconnected': 'Відключено користувачем',
  'Connection cancelled': 'Підключення скасовано',
  'TV bağlantı güvenliği değişti.': 'Захист з’єднання з телевізором змінився.',
  'Pairing failed': 'Не вдалося створити пару',
  'TV eşleştirme kodunu kabul etmedi.': 'Телевізор відхилив код пари.',
  'TV bağlantısı eşleştirme tamamlanmadan kapandı.':
      'З’єднання з телевізором завершилося до створення пари.',
  'Pairing stopped': 'Створення пари зупинено',
  'Pairing rejected': 'Створення пари відхилено',
  'Invalid pairing data': 'Недійсні дані пари',
  'Pairing timed out': 'Час створення пари вичерпано',
  'Süresiz Premium aktif': 'Довічний Premium активний',
  'Premium aboneliğin aktif': 'Підписка Premium активна',
  'Premium durumun değişti': 'Стан Premium змінився',
  'Premium ayrıntıları': 'Відомості про Premium',
  'Abonelik ayrıntıları': 'Відомості про підписку',
  'Güncel erişim durumunu ve satın alımlarını ayrıntılar ekranından kontrol edebilirsin.':
      'Актуальний стан доступу й покупки дивіться на екрані з відомостями.',
  'Premium çeviri özelliklerine süresiz erişimin var. Tek seferlik satın alımın için otomatik yenileme veya tekrar ödeme yok.':
      'Ви маєте довічний доступ до функцій перекладу Premium. Одноразова покупка не поновлюється автоматично, і більше нічого платити не потрібно.',
  'Google Play deneme aboneliğin aktif. {0}{1}': 'Пробна підписка Google Play активна. {0}{1}',
  'Deneme bitişi: {0}. ': 'Завершення пробного періоду: {0}. ',
  'Deneme sonunda ücretli olarak yenilenir.':
      'Після пробного періоду поновлюється як платна підписка.',
  'Otomatik yenileme kapalı.': 'Автоматичне поновлення вимкнено.',
  'Premium çeviri özelliklerini kullanabilirsin.\n\n{0}{1}':
      'Ви можете користуватися функціями перекладу Premium.\n\n{0}{1}',
  'Otomatik yenileme açık.': 'Автоматичне поновлення ввімкнено.',
  'Otomatik yenileme kapalı; mevcut dönem sonuna kadar erişimin devam eder.':
      'Автоматичне поновлення вимкнено; доступ триває до кінця поточного періоду.',
  'Sonraki yenileme': 'Наступне поновлення',
  'Erişim bitişi': 'Кінець доступу',
  'Önce TV uygulamasını indir': 'Спершу завантажте застосунок для ТВ',
  'Sistem dili': 'Мова системи',
  'Dil tercihi kaydedilemedi. Tekrar dene.': 'Не вдалося зберегти вибір мови. Спробуйте ще раз.',
  'Kapat': 'Закрити',
  'Tamam': 'OK',
  'Kaydet': 'Зберегти',
  'Geri': 'Назад',
  'Devam': 'Продовжити',
  'Hata': 'Помилка',
  'Kaynak': 'З мови',
  'Hedef': 'На мову',
  'hafta': 'тиждень',
  'ay': 'місяць',
  'PS5 gerekli': 'Потрібна PS5',
  'PS5’i kur': 'Налаштувати PS5',
  'Abonelik': 'Підписка',
  'Hesap': 'Обліковий запис',
  'Ortala': 'По центру',
  'Ton': 'Відтінок',
  'Doygunluk': 'Насиченість',
  'Oyun': 'Гра',
  'indirildi': 'завантажено',
  'indirilmedi': 'не завантажено',
  '{0} • indirilmedi': '{0} • не завантажено',
  'Dil paketi gerekli': 'Потрібен мовний пакет',
  'Model B için seçili kaynak ve hedef dil paketlerini önce indir.':
      'Спершу завантажте пакети вибраних вихідної та цільової мов для Model B.',
  '{0} Destek': 'Підтримка – {0}',
  'Deneme için Google hesabınla giriş yap.': 'Щоб отримати пробний період, увійдіть через Google.',
  'Hesap zamanı doğrulanamadı.': 'Не вдалося перевірити час облікового запису.',
  'Deneme kaydı geçersiz.': 'Недійсний запис пробного періоду.',
  'JSONL satır {0} okunamadı.': 'Не вдалося прочитати рядок JSONL {0}.',
  'JSONL satır {0}: ID eksik.': 'Рядок JSONL {0}: немає ID.',
  'JSONL satır {0}: yinelenen ID {1}.': 'Рядок JSONL {0}: повторний ID {1}.',
  'HPLT modeli kapalı.': 'Модель HPLT вимкнено.',
  'HPLT model.bin bulunamadı.': 'Файл HPLT model.bin не знайдено.',
  'HPLT İngilizce sözlüğü açılamadı.': 'Не вдалося відкрити англійський словник HPLT.',
  'HPLT Türkçe sözlüğü açılamadı.': 'Не вдалося відкрити турецький словник HPLT.',
  'HPLT modeli yüklenemedi.': 'Не вдалося завантажити модель HPLT.',
  'OPUS-MT SentencePiece sözlüğü açılamadı': 'Не вдалося відкрити словник SentencePiece OPUS-MT',
  'Almanca': 'Німецька',
  'Katalanca': 'Каталонська',
  'Fransızca': 'Французька',
  'İspanyolca': 'Іспанська',
  'İtalyanca': 'Італійська',
  'Felemenkçe': 'Нідерландська',
  'Yunanca': 'Грецька',
  'Rusça': 'Російська',
  'PSN giriş kodu kabul edilmedi. PSN ile yeniden giriş yap.':
      'Код входу PSN відхилено. Увійдіть у PSN ще раз.',
  'Güvenlik doğrulaması tamamlanamadı. Tekrar dene.':
      'Не вдалося завершити перевірку безпеки. Спробуйте ще раз.',
  'Çok fazla doğrulama denemesi yapıldı. Bir dakika sonra tekrar dene.':
      'Забагато спроб перевірки. Спробуйте ще раз за хвилину.',
  'PSN hesap doğrulama hizmeti henüz hazır değil.':
      'Сервіс перевірки облікового запису PSN ще не готовий.',
  'PSN hesap doğrulama hizmetine ulaşılamadı. Tekrar dene.':
      'Сервіс перевірки облікового запису PSN недоступний. Спробуйте ще раз.',
  'PSN hesap yanıtı geçersiz.': 'Недійсна відповідь щодо облікового запису PSN.',
  'PSN hesap doğrulama sunucusu yapılandırılmamış.':
      'Сервер перевірки облікового запису PSN не налаштовано.',
  'Güvenlik doğrulaması zaman aşımına uğradı. Tekrar dene.':
      'Час перевірки безпеки вичерпано. Спробуйте ще раз.',
  'Güvenlik doğrulaması için güvenli bağlantı kurulamadı.':
      'Не вдалося встановити захищене з’єднання для перевірки.',
  'Güvenlik doğrulama sayfası açılamadı. Tekrar dene.':
      'Не вдалося відкрити сторінку перевірки безпеки. Спробуйте ще раз.',
  'Güvenlik doğrulaması kesildi. Tekrar deneyebilirsin.':
      'Перевірку безпеки перервано. Можна спробувати ще раз.',
  'Güvenlik doğrulama adresi geçersiz.': 'Недійсна адреса перевірки безпеки.',
  'Güvenli bağlantı': 'Захищене з’єднання',
  'Güvenlik doğrulaması iptal edildi. Tekrar deneyebilirsin.':
      'Перевірку безпеки скасовано. Можна спробувати ще раз.',
  'Konsol bilgileri güvenli depoya yazılamadı.':
      'Не вдалося зберегти дані консолі в захищеному сховищі.',
  'Güvenli kayıt silinemedi.': 'Не вдалося видалити захищений запис.',
  'PSN Account ID güvenli depodan silinemedi.':
      'Не вдалося видалити PSN Account ID із захищеного сховища.',
  'PSN Account ID 8 bayt olmalı.': 'PSN Account ID має складатися з 8 байтів.',
  'PSN Account ID güvenli depoya yazılamadı.':
      'Не вдалося зберегти PSN Account ID у захищеному сховищі.',
  'Kayıtlı PSN Account ID geçersiz.': 'Збережений PSN Account ID недійсний.',
  'Uyarı tercihi geçersiz.': 'Недійсний вибір нагадування.',
  'Uyarı tercihi kaydedilemedi.': 'Не вдалося зберегти вибір нагадування.',
  'Kurulum işaretleri geçersiz.': 'Недійсний список кроків налаштування.',
  'Çeviri motoru seçimi geçersiz.': 'Недійсний вибір перекладача.',
  'TV eşleştirme bilgileri geçersiz.': 'Недійсні дані пари з телевізором.',
  'TV eşleştirmesi kaydedilemedi.': 'Не вдалося зберегти пару з телевізором.',
  'Kayıtlı PSN ve PS5 bilgileri silinemedi.': 'Не вдалося видалити збережені дані PSN і PS5.',
  'Bildirim izni isteği zaten açık.': 'Запит на дозвіл сповіщень уже відкрито.',
  'Çeviri bildirimi başlatılamadı.': 'Не вдалося запустити сповіщення про переклад.',
  'Ekran kapalıyken çeviri': 'Переклад із вимкненим екраном',
  'Şimdi değil': 'Не зараз',
  'Ayarları aç': 'Відкрити налаштування',
  'Bir PS5 kayıt işlemi zaten çalışıyor.': 'Реєстрація PS5 уже триває.',
  'Güvenli PSN kaydı açılamadı. PSN hesabını yeniden doğrula.':
      'Не вдалося відкрити захищений запис PSN. Підтвердьте обліковий запис PSN ще раз.',
  'Önce PSN hesabını doğrula.': 'Спершу підтвердьте свій обліковий запис PSN.',
  'Chiaki kayıt işlemi başlatılamadı.': 'Не вдалося почати реєстрацію Chiaki.',
  'Kayıt başlatılırken hata oluştu.': 'Під час запуску реєстрації сталася помилка.',
  'PS5 kaydı alındı ancak güvenli depoya yazılamadı.':
      'Реєстрацію PS5 прийнято, але не вдалося безпечно зберегти.',
  'Chiaki-ng PS5 kaydını tamamlayamadı. Host ve PIN bilgilerini kontrol edip yeniden dene.':
      'Chiaki-ng не вдалося завершити реєстрацію PS5. Перевірте адресу й PIN-код і спробуйте ще раз.',
  'PS5 kayıt işlemi iptal edildi.': 'Реєстрацію PS5 скасовано.',
  'Kayıtlı PS5 bilgileri çözülemedi. Yeniden eşleştirmen gerekebilir.':
      'Не вдалося розшифрувати збережені дані PS5. Можливо, потрібно створити пару знову.',
  'Oyun profilleri okunamadı.': 'Не вдалося прочитати профілі ігор.',
  'PS5 görüntü alanı hazır değil.': 'Поверхня відео PS5 не готова.',
  'PS5 karesini alamadım. Remote Play görüntüsü açıkken yeniden dene.':
      'Не вдалося зробити знімок PS5. Спробуйте ще раз, коли буде видно відео Remote Play.',
  'PS5 ekran görüntüsü uygulama alanına kaydedilemedi.':
      'Не вдалося зберегти знімок екрана PS5 у сховищі застосунку.',
  'Kayıtlı ekran görüntüsü bulunamadı.': 'Збережений знімок екрана не знайдено.',
  'Altyazı ayarları okunamadı.': 'Не вдалося прочитати налаштування субтитрів.',
  'Altyazı ayarları kaydedilemedi.': 'Не вдалося зберегти налаштування субтитрів.',
  'Oyun seçimi kaydedilemedi.': 'Не вдалося зберегти вибір гри.',
  'Oyun çeviri dosyası okunamadı.': 'Не вдалося прочитати файл перекладу гри.',
  'Model C için 64-bit ARM Android gerekiyor.': 'Model C потребує 64-бітного ARM Android.',
  'Model klasörü oluşturulamadı.': 'Не вдалося створити папку моделі.',
  '{0} dosyası eksik veya boyutu doğrulanamadı.':
      'Файл {0} відсутній або не вдається перевірити його розмір.',
  '{0} dosyasının SHA-256 doğrulaması başarısız.': 'Перевірка SHA-256 не вдалася: {0}.',
  'Eski {0} dosyası değiştirilemedi.': 'Не вдалося замінити старий файл {0}.',
  '{0} dosyası kaydedilemedi.': 'Не вдалося зберегти файл {0}.',
  'HPLT model paketi doğrulanamadı.': 'Не вдалося перевірити пакет моделі HPLT.',
  'Bu çevrimdışı dil modeli henüz desteklenmiyor.': 'Ця офлайн-модель мови ще не підтримується.',
  'Dil seçimi okunamadı.': 'Не вдалося прочитати вибір мови.',
  'Bu çevrimdışı dil henüz sunulmuyor.': 'Ця офлайн-мова ще недоступна.',
  'İndirilen model doğrulanamadı.': 'Не вдалося перевірити завантажену модель.',
  'Çevrimdışı model dosyaları beklenen dil modeliyle uyuşmuyor.':
      'Файли офлайн-моделі не відповідають очікуваній мовній моделі.',
  'Çevrimdışı model dosyaları eksik veya sürümleri uyuşmuyor.':
      'Файли офлайн-моделі відсутні або мають іншу версію.',
  'Çevrimdışı dil modeli indirilemedi.': 'Не вдалося завантажити офлайн-модель мови.',
  'Kaynak ve hedef dil seçimini kontrol et.': 'Перевірте вибір вихідної та цільової мов.',
  'Çeviri dil paketleri indirilemedi. İnternet bağlantını kontrol et.':
      'Не вдалося завантажити мовні пакети для перекладу. Перевірте з’єднання з інтернетом.',
  'Bu çeviri dili desteklenmiyor.': 'Ця мова перекладу не підтримується.',
  'Dil paketi indirilemedi. İnternet bağlantını kontrol edip yeniden dene.':
      'Не вдалося завантажити мовний пакет. Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'PSN yönlendirme kodu geçersiz.': 'Недійсний код переспрямування PSN.',
  'PSN hesabı zaten doğrulanıyor.': 'Перевірка облікового запису PSN уже триває.',
  'Doğrulama için uygulamayı yeniden aç.': 'Відкрийте застосунок знову для перевірки.',
  'PSN hesabı doğrulanamadı.': 'Не вдалося підтвердити обліковий запис PSN.',
  'Hesap doğrulama sunucusundan yanıt alınamadı. Tekrar dene.':
      'Сервер перевірки облікового запису не відповідає. Спробуйте ще раз.',
  'Hesap doğrulama sunucusunun TLS sertifikası doğrulanamadı.':
      'Не вдалося перевірити сертифікат TLS сервера облікових записів.',
  'PSN hesabı doğrulanamadı. Giriş akışını yeniden başlatıp tekrar dene.':
      'Не вдалося підтвердити обліковий запис PSN. Почніть вхід ще раз.',
  'Güvenlik doğrulaması açılamadı. Android System WebView\'i kontrol edip tekrar dene.':
      'Не вдалося відкрити перевірку безпеки. Перевірте Android System WebView і спробуйте ще раз.',
  'Bir Remote Play oturumu zaten açık.': 'Сеанс Remote Play уже триває.',
  'Kayıtlı PS5 bilgileri okunamadı. Yeniden PS5 eşleştirmen gerekebilir.':
      'Не вдалося прочитати збережені дані PS5. Можливо, потрібно знову створити пару з PS5.',
  'Önce bir PS5\'i kaydet.': 'Спершу зареєструйте PS5.',
  'Arka plan çeviri servisi başlatılamadı.': 'Не вдалося запустити фонову службу перекладу.',
  'PS5 bağlantısı iptal edildi.': 'Підключення до PS5 скасовано.',
  'Chiaki oturumu başlatılamadı: {0}': 'Не вдалося почати сеанс Chiaki: {0}',
  'Remote Play oturumu başlatılamadı.': 'Не вдалося почати сеанс Remote Play.',
  'Chiaki oturumu kapatılamadı: {0}': 'Не вдалося зупинити сеанс Chiaki: {0}',
  'Remote Play oturumu kapatılırken hata oluştu.': 'Під час зупинки Remote Play сталася помилка.',
  'Yerel ağ keşfi başlatılamadı: {0}': 'Не вдалося почати пошук у локальній мережі: {0}',
  'Bildirim izni isteği tamamlanamadı.': 'Не вдалося завершити запит на дозвіл сповіщень.',
  'Çeviri modeli hazır değil': 'Модель перекладу не готова',
  'OCR kapalı': 'OCR вимкнено',
  'Önceki OCR karesi hâlâ işleniyor': 'Попередній кадр OCR ще обробляється',
  'Video karesi henüz hazır değil': 'Кадр відео ще не готовий',
  'OCR alanı boş': 'Область OCR порожня',
  'Video karesi işlenemedi': 'Не вдалося обробити кадр відео',
  'Seçili alanda metin bulunamadı': 'У вибраній області тексту не знайдено',
  'OCR işlenemedi: {0}': 'Помилка обробки OCR: {0}',
  'OCR hatası': 'Помилка OCR',
  'Çeviri hazırlanıyor': 'Підготовка перекладу',
  'Çevrildi': 'Перекладено',
  'Çeviri başarısız': 'Не вдалося перекласти',
  'Yerel çeviri paketi açılamadı': 'Не вдалося відкрити локальний пакет перекладу',
  'HPLT modeli açılamadı': 'Не вдалося відкрити модель HPLT',
  'HPLT çevirisi hazırlanıyor': 'Підготовка перекладу HPLT',
  'Çevrildi · HPLT': 'Перекладено · HPLT',
  'HPLT çevirisi başarısız': 'Не вдалося перекласти через HPLT',
  'Çeviri için aktif deneme veya Premium gerekiyor.':
      'Для перекладу потрібен активний пробний період або Premium.',
  'Satın alma kontrolü devam ediyor.': 'Триває перевірка покупки.',
  'Hesap değişti.': 'Обліковий запис змінився.',
  'Satın alma durumu alınamadı. İnternete bağlanıp tekrar dene.':
      'Не вдалося отримати стан покупки. Підключіться до інтернету й спробуйте ще раз.',
  'Erişim kontrolü devam ediyor.': 'Триває перевірка доступу.',
  'Deneme durumu alınamadı. Google girişini ve internet bağlantını kontrol et.':
      'Не вдалося отримати стан пробного періоду. Перевірте вхід у Google і з’єднання з інтернетом.',
  'Çeviri beklemede': 'Переклад очікує',
  'İlk video karesi henüz alınmadı. Bildirim açık kalıyor.':
      'Очікування першого кадру відео. Сповіщення залишається активним.',
  'Yeni video karesi yok. Görüntü gelince çeviri sürdürülecek.':
      'Нових кадрів немає. Переклад продовжиться, коли повернеться зображення.',
  'Çeviri çalışıyor': 'Переклад триває',
  'Menüye dönmek için dokun.': 'Торкніться, щоб повернутися до меню.',
  'Çeviri durumu': 'Стан перекладу',
  'Remote Play altyazı çevirisi': 'Переклад субтитрів Remote Play',
  'PS5 bağlantısı arka planda sürüyor. Menüye dönmek için dokun.':
      'PS5 залишається підключеною у фоні. Торкніться, щоб повернутися до меню.',
  'Remote Play oturumu': 'Сеанс Remote Play',
  'Durdur': 'Зупинити',
  'PS5’im bulunmuyor veya bağlanmıyor. Ne yapmalıyım?':
      'PS5 не знаходиться або не підключається. Що робити?',
  'PS5 bağlı görünüyor ama telefondaki görüntü siyah. Ne yapmalıyım?':
      'PS5 начебто підключена, але попередній перегляд на телефоні чорний. Що робити?',
  'Mobil görüntüyü gizlediysen Görüntüyü göster’e dokun. Ana sayfada olmak veya önizlemeyi gizlemek çeviriyi durdurmaz. Önizleme açıkken de görüntü yoksa PS5 kartından Remote Play’e dön; bağlantı veya görüntü yenileniyorsa bekle. Sorun sürerse çeviriyi durdurup yeniden başlat. PS5’te bağlantı bildirimi görünmesi tek başına video akışının hazır olduğunu göstermez.':
      'Якщо ви приховали попередній перегляд на телефоні, торкніться «Показати зображення». Повернення на головний екран або приховування перегляду не зупиняє переклад. Якщо видимий перегляд досі порожній, поверніться до Remote Play з картки PS5 і зачекайте, доки відновиться з’єднання чи зображення. За потреби зупиніть переклад і почніть знову. Саме лише сповіщення про підключення на PS5 не означає, що відео готове.',
  'Uygulamadaki PS5 görüntüsü nereden geliyor?': 'Звідки застосунок бере зображення PS5?',
  'Telefondaki görüntü PS5’ten Remote Play ile alınan canlı akıştır. OCR, bu görüntüde seçtiğin alanlardaki metni okur. TV’de PS5’in HDMI girişini izlersin; çevrilen altyazıyı Android TV uygulaması bu görüntünün üzerinde gösterir.':
      'Телефон отримує потік Remote Play з вашої PS5. OCR читає на цьому зображенні текст у вибраних вами областях. На телевізорі ви дивитеся вхід HDMI від PS5; застосунок для Android TV показує поверх нього перекладені субтитри.',
  'Altyazıları PS5’in HDMI görüntüsünde göstermek için ne gerekli?':
      'Що потрібно, щоб субтитри з’являлися поверх зображення PS5 через HDMI?',
  'Telefon uygulaması, PS5 ve OyunÇevirmeni TV uygulamasını çalıştırabilen bir Android TV gerekir. TV uygulamasına diğer uygulamaların üzerinde gösterim izni ver, telefonu TV ile eşleştir ve telefonda çeviriyi başlat. TV’de altyazı gösterimi açık olmalı. Sonra PS5’in bağlı olduğu HDMI girişine geç. HDMI üzerinde gösterim desteği TV’nin sistemine bağlıdır.':
      'Потрібні застосунок на телефоні, PS5 і Android TV із Console Game Translator TV. Дозвольте застосунку на телевізорі показ поверх інших застосунків, створіть пару телефона з телевізором і почніть переклад на телефоні. Показ субтитрів на телевізорі має бути ввімкнено. Потім перейдіть на вхід HDMI від PS5. Чи з’являться субтитри поверх HDMI, залежить від системи телевізора.',
  'Telefon oyun görüntüsünü TV’ye gönderiyor mu?': 'Чи надсилає телефон відео гри на телевізор?',
  'Hayır. Oyun görüntüsü PS5’in HDMI bağlantısından gelir. Telefon, Remote Play görüntüsünü metni okumak için kullanır; TV’ye çevrilmiş altyazı metnini ve görünüm ayarlarını gönderir. TV uygulaması bu metni ayrı bir katmanda gösterir.':
      'Ні. Зображення гри надходить із PS5 через HDMI. Телефон використовує відео Remote Play, щоб читати текст, і надсилає на телевізор перекладений текст субтитрів і налаштування вигляду. Застосунок на телевізорі показує його окремим шаром.',
  'Uygulama arka plandayken veya telefonun ekranı kapalıyken çeviri devam eder mi?':
      'Чи триває переклад у фоні або з вимкненим екраном телефона?',
  'Evet. Çeviriyi Başlat’tan sonra Remote Play ve OCR arka planda çalışır; uygulama ana sayfaya döner. Başka bir uygulamaya geçebilir veya ekranı kapatabilirsin. Bildirimlere izin vererek çeviri durumunu takip edebilirsin. Kesinti olursa uygulamaya dönüp PS5 ve TV bağlantısını kontrol et; telefonun pil ayarlarında uygulamanın arka plan çalışmasını kısıtlamadığından emin ol. Zorla durdurma işlemi oturumu sonlandırır.':
      'Так. Після «Почати переклад» Remote Play і OCR працюють у фоні, а застосунок повертається на головний екран. Можна користуватися іншим застосунком або вимкнути екран. Дозвольте сповіщення, щоб бачити стан перекладу. Якщо переклад перестав оновлюватися, поверніться в застосунок, перевірте підключення PS5 і телевізора та чи дозволяють налаштування батареї роботу у фоні. Примусове закриття застосунку завершує сеанс.',
  'Çeviriyi Başlat’a bastığımda neden başlamıyor?':
      'Чому після натискання «Почати переклад» нічого не перекладається?',
  'PS5 kaydı hazır, Android TV bağlı ve seçili modelin dil paketleri indirilmiş olmalı. Ayrıca Google hesabınla giriş yapıp kullanılabilir deneme süresine veya Premium erişime sahip olmalısın. Ekrandaki hata mesajına göre eksik adımı tamamla. PS5 yeniden bağlanıyorsa bekle; başarısız olursa bağlantıları kontrol edip tekrar dene.':
      'Реєстрація PS5 має бути готова, Android TV підключений, а мовні пакети вибраної моделі завантажені. Також потрібно ввійти через Google і мати залишок пробного часу або доступ до Premium. Виконайте крок, указаний у повідомленні про помилку. Якщо PS5 підключається повторно, зачекайте; якщо не вдається, перевірте з’єднання та спробуйте ще раз.',
  'Altyazılar TV’de görünmüyor. Neleri kontrol etmeliyim?':
      'Субтитри не з’являються на телевізорі. Що перевірити?',
  'Telefondaki Android TV kartında Bağlı yazdığını ve çevirinin çalıştığını kontrol et. TV uygulamasında İzin ver ile üstte gösterim iznini ver; izin zaten açıksa Altyazıyı aç / yenile’yi kullan. Altyazılar duraklatılmışsa Altyazıları sürdür’e bas. Oyundaki metin sarı OCR alanında olmalı. TV’yi PS5’in HDMI girişine al; sorun sürerse TV uygulamasını yeniden açıp bağlantı durumuna bak.':
      'Перевірте, чи картка Android TV на телефоні показує «Підключено» і чи триває переклад. У застосунку на телевізорі дозвольте накладання через Grant permission; якщо його вже дозволено, скористайтеся Open / refresh subtitles. Якщо показ призупинено, виберіть Resume subtitles. Текст гри має бути в жовтій області OCR. Перемкніть телевізор на вхід HDMI від PS5. За потреби відкрийте застосунок на телевізорі знову й перевірте стан з’єднання.',
  'OCR metni yanlış okuyor veya geç algılıyor. Ne yapabilirim?':
      'OCR читає текст неправильно або розпізнає його повільно. Що можна зробити?',
  'Altyazı → Altyazı görünümü bölümünde sarı OCR alanını yalnızca okunacak metni tam kapsayacak şekilde ayarla. Konuşma altyazılarında diyalog filtresini deneyebilir, görev ve menü yazılarında kapalı tutabilirsin. Ön işleme ve ölçek ayarları her OCR alanı için ayrıdır; küçük yazıda 1,5× veya 2× ölçeği dene. Oyundaki altyazı arka planını açmak ve yazıyı büyütmek de okumayı iyileştirebilir.':
      'Відкрийте Субтитри → Вигляд субтитрів і налаштуйте жовту область OCR так, щоб вона містила лише повний текст, який потрібно читати. Для субтитрів розмов спробуйте фільтр діалогів; для тексту завдань і меню залиште його вимкненим. Попередня обробка й збільшення налаштовуються для кожної області OCR окремо. Для дрібного тексту спробуйте 1,5× або 2×. Також може допомогти фон субтитрів у грі та більший текст.',
  'İstediğim dil neden kaynak veya hedef listesinde görünmüyor?':
      'Чому моєї мови немає серед вихідних або цільових мов?',
  'Dil menüleri seçili modelin desteklediği tüm dilleri gösterir; indirilmemiş olanlar “indirilmedi” olarak işaretlenir. Dili seçtikten sonra altındaki İndir’e dokun veya Dilleri görüntüle ve indir’den paketi indir. Model A’da kaynak dil İngilizcedir; hedef dil paketini seçersin. Model B’de kaynak ve hedef paketleri ayrı gerekir. Bir modelin listesinde bulunmayan dil için diğer modelin desteklediği dilleri kontrol et.':
      'У меню мов показано всі мови, які підтримує вибрана модель; ще не завантажені позначено «не завантажено». Після вибору торкніться «Завантажити» під ним або завантажте пакет у розділі «Переглянути й завантажити мови». Model A використовує англійську як вихідну мову й пакет вибраної цільової мови. Model B потребує окремих пакетів вихідної та цільової мов. Якщо модель не пропонує якоїсь мови, перегляньте мови іншої моделі.',
  'Model A ve Model B arasındaki fark nedir?': 'Чим відрізняються Model A і Model B?',
  'Model A daha yavaş çalışır ancak daha doğru ve kaliteli çeviriler sunar. Model B daha hızlıdır; çevirileri zaman zaman daha az isabetli olabilir. Kalite önceliğinse Model A’yı, hız önceliğinse Model B’yi tercih edebilirsin.':
      'Model A повільніша, але перекладає точніше і якісніше. Model B швидша, але її переклади можуть бути менш точними. Вибирайте Model A, коли найважливіша якість, і Model B, коли важливіша швидкість.',
  'Oyunlar sekmesindeki Oyun Kütüphanesi ne işe yarar?':
      'Для чого бібліотека ігор на вкладці «Ігри»?',
  'Oyun Kütüphanesi, oyununa özel hazır çevirilerle hikâyeyi daha rahat takip etmene yardımcı olur. En iyi deneyim için oyunun listede varsa Oyunlar sekmesindeki Oyun Kütüphanesi bölümünden seç.':
      'Завдяки готовим перекладам у бібліотеці ігор легше стежити за сюжетом. Якщо ваша гра є в бібліотеці, виберіть її на вкладці «Ігри» для найкращого результату.',
  'Uygulamaya döndüğümde PS5’i yeniden kaydetmem gerekir mi?':
      'Чи потрібно знову реєструвати PS5, коли я повертаюся в застосунок?',
  'Hayır. Oturum sürüyorsa mevcut Remote Play bağlantısı kullanılır. Beklenmedik kopmalarda uygulama yeniden bağlanmayı dener; PS5 kartında yeniden bağlanma veya görüntü yenileme durumunu görebilirsin. Denemeler sonuç vermezse konsolun ve ağın açık olduğunu kontrol edip çeviriyi tekrar başlat. PS5’i listeden kaldırmadığın sürece tekrar kayıt gerekmez.':
      'Ні. Активний сеанс використовує наявне з’єднання Remote Play. Після несподіваного відключення застосунок пробує підключитися знову; картка PS5 може показувати повторне підключення або відновлення зображення. Якщо не вдається, перевірте консоль і мережу та почніть переклад знову. Нова реєстрація потрібна, лише якщо ви видалили PS5 зі списку.',
  'Çeviriyi durdurunca PS5 kaydı veya TV eşleştirmesi silinir mi?':
      'Чи видаляє зупинка перекладу реєстрацію PS5 або пару з телевізором?',
  'Hayır. Çeviriyi Durdur, Remote Play ve çeviri akışını durdurup TV’deki mevcut altyazıyı temizler. Kayıtlı PS5, TV eşleştirmesi, dil paketleri ve altyazı ayarları korunur. PS5’i listeden kaldırmak ayrı bir işlemdir; TV eşleştirmesi de TV uygulamasındaki sıfırlama işlemiyle ayrıca yenilenir.':
      'Ні. «Зупинити переклад» завершує Remote Play і переклад та прибирає поточний субтитр із телевізора. Зареєстрована PS5, пара з телевізором, мовні пакети й налаштування субтитрів залишаються. Видалення PS5 зі списку — окрема дія. Пару з телевізором можна скинути окремо в застосунку на телевізорі.',
  'TV eşleştirme kodu veya bağlantısı çalışmıyor. Ne yapmalıyım?':
      'Код пари або з’єднання з телевізором не працює. Що робити?',
  'İlk eşleştirmede TV uygulamasını aç; TV ve telefonu aynı yerel ağa bağla. TV’yi ağda bul ile TV’yi seç veya ekrandaki adresi elle gir, ardından güncel 6 haneli kodu kullan. Kimlik doğrulama ekranı açılırsa değeri TV’deki Güvenli bağlantı kimliği ile karşılaştır. Daha önce eşleşmiş TV bağlanmıyorsa TV uygulamasını yeniden açıp tekrar dene; eşleştirme sıfırlandıysa yeniden eşleştir.':
      'Для першої пари відкрийте застосунок на телевізорі й підключіть обидва пристрої до однієї локальної мережі. Скористайтеся «Знайти телевізор у мережі» або введіть показану адресу вручну, а потім актуальний 6-значний код. Якщо з’явиться перевірка ідентифікатора, порівняйте його із Secure connection identity на телевізорі. Якщо раніше підключений телевізор не підключається, відкрийте на ньому застосунок знову й повторіть спробу. Якщо пару було скинуто, створіть її ще раз.',
  'Çeviri için internet gerekli mi?': 'Чи потрібен для перекладу інтернет?',
  'OCR ve indirilmiş modellerle metin çevirisi telefonda yapılır; metin çevirisi için buluta gönderilmez. Ancak ilk kurulum, Google/PSN girişi, dil veya Oyun Kütüphanesi üzerinden çeviri indirme, erişim ve satın alma doğrulamaları için internet gerekir. Kullanım sırasında telefon, PS5 ve TV’nin aynı yerel ağdaki bağlantısı sürmelidir; uygulamanın bütünü için tamamen çevrimdışı çalışma garantisi yoktur.':
      'OCR і переклад із завантаженими моделями працюють на вашому телефоні; текст не надсилається на переклад у хмару. Інтернет потрібен для першого налаштування, входу в Google і PSN, завантаження мов або перекладів із бібліотеки ігор, перевірки доступу й покупок. Телефон, PS5 і телевізор під час використання мають залишатися в одній локальній мережі. Повністю автономна робота всього застосунку не гарантується.',
  'TV’de Play Store’dan **Oyun Çevirmeni TV**’yi kur. TV İngilizceyse **Console Game Translator TV** ara. En güncel sürüm her zaman sitede.':
      'Установіть на телевізор **Console Game Translator TV** з Play Store. Найновіша версія завжди є на нашому сайті.',
  'TV ve telefon aynı Wi-Fi ağında olsun; TV uygulamasını aç.':
      'Тримайте телевізор і телефон в одній мережі Wi-Fi та відкрийте застосунок на телевізорі.',
  'TV’yi ağda bul’a dokun ya da TV ekranındaki adresi yaz.':
      'Торкніться «Знайти телевізор у мережі» або введіть адресу, показану на телевізорі.',
  'TV ekranındaki 6 haneli kodu girip eşleştir.':
      'Введіть 6-значний код, показаний на телевізорі, і створіть пару.',
  'Google Play’de aç': 'Відкрити в Google Play',
  'Siteden indir': 'Завантажити із сайту',
  'Seçili oyunun çeviri paketi {0}, çeviri dili ise {1}. Oyunun kendi çevirileri kullanılmayacak; oyunu {1} paketiyle yeniden seç ya da çeviri dilini değiştir.':
      'Пакет перекладу вибраної гри — {0}, а мова перекладу — {1}. Власні переклади гри не використовуватимуться; виберіть гру знову з пакетом {1} або змініть мову перекладу.',
  'Oyun paketinin dili farklı': 'Пакет гри іншою мовою',
  'Oyunda renksiz yazılan adlar için sabit renk':
      'Фіксований колір для імен, які гра пише без кольору',
  'Özel ad rengi seç': 'Вибрати власний колір імен',
  'Sabit renk yok': 'Без фіксованого кольору',
  'Türkçe seslendirme': 'Озвучення турецькою',
  'Seslendirme yalnız çeviri dili Türkçeyken çalışır.':
      'Озвучення працює, лише коли мова перекладу — турецька.',
  'Telefonda Türkçe ses bulunamadı. Metin okuma ayarlarından Türkçe ses paketini indir.':
      'На телефоні не знайдено турецького голосу. Завантажте турецький голосовий пакет у налаштуваннях синтезу мовлення.',
  'Türkçe ses paketini aç': 'Відкрити турецький голосовий пакет',
  'Adı tanınmayan karakterlerin sesi': 'Голос для персонажів із нерозпізнаним іменем',
  'Erkek': 'Чоловічий',
  'Kadın': 'Жіночий',
  'Dinle': 'Прослухати',
  'GTA 6 telefonunu çevir': 'Перекладати телефон у GTA 6',
  'Telefon çevirisi nerede gösterilsin?': 'Де показувати переклад телефона?',
  'Telefonun üzerinde': 'На телефоні',
  'Telefonun yanında': 'Поруч із телефоном',
  'Çalışması için TV uygulaması en az {0} sürümü olmalı.':
      'Потрібен застосунок для ТВ версії {0} або новішої.',
  'Siteden indir / güncelle': 'Завантажити / оновити із сайту',
  'TV adresini kontrol et.': 'Перевірте адресу телевізора.',
  'TV’de izin bekleniyor: “USB hata ayıklamaya izin verilsin mi?” penceresinde “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.':
      'Очікування телевізора: у вікні «Дозволити налагодження USB?» позначте «Завжди дозволяти з цього комп’ютера» і натисніть «Дозволити».',
  'Yeni TV uygulaması indiriliyor…': 'Завантаження нового застосунку для ТВ…',
  'TV’ye gönderiliyor…': 'Надсилання на телевізор…',
  'TV’ye kuruluyor…': 'Установлення на телевізор…',
  'TV uygulaması açılıyor…': 'Відкриття застосунку на телевізорі…',
  'TV uygulaması güncellendi. Telefon birkaç saniye içinde TV’ye yeniden bağlanır.':
      'Застосунок для ТВ оновлено. Телефон знову підключиться до телевізора за кілька секунд.',
  'TV’ye ulaşılamadı. TV’de Geliştirici seçenekleri → USB hata ayıklama açık mı, TV adresi doğru mu ve telefonla TV aynı ağda mı kontrol et.':
      'Телевізор недоступний. Перевірте, чи ввімкнено Для розробників → Налагодження USB, чи правильна адреса телевізора та чи телефон і телевізор в одній мережі.',
  'TV izin vermedi. Tekrar dene ve TV’de çıkan pencerede İzin ver’e bas.':
      'Телевізор не дав дозволу. Спробуйте ще раз і натисніть «Дозволити» у вікні на телевізорі.',
  'TV’deki izin penceresine yanıt verilmedi. Tekrar dene; pencere çıkınca İzin ver’e bas.':
      'Вікно дозволу на телевізорі залишилося без відповіді. Спробуйте ще раз і натисніть «Дозволити», коли воно з’явиться.',
  'Bu TV yalnız kablosuz hata ayıklama eşleştirmesiyle bağlanıyor; bu yöntem henüz desteklenmiyor. TV uygulamasını siteden indirip kurabilirsin.':
      'Цей телевізор підключається лише через пару бездротового налагодження, яка ще не підтримується. Застосунок для ТВ можна завантажити й установити із сайту.',
  'Yeni TV uygulaması indirilemedi. İnternet bağlantını kontrol edip tekrar dene.':
      'Не вдалося завантажити новий застосунок для ТВ. Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'İndirilen dosya doğrulanamadı. Tekrar dene.':
      'Не вдалося перевірити завантажений файл. Спробуйте ще раз.',
  'Dosya TV’ye gönderilemedi. TV’de yeterli boş yer olduğundan emin olup tekrar dene.':
      'Не вдалося надіслати файл на телевізор. Перевірте, чи на телевізорі достатньо місця, і спробуйте ще раз.',
  'TV’deki uygulama başka bir imzayla kurulmuş (eski bir site sürümü olabilir). TV’den Oyun Çevirmeni TV’yi bir kez kaldırıp tekrar dene.':
      'Застосунок на телевізорі встановлено з іншим підписом (можливо, це стара версія із сайту). Один раз видаліть Console Game Translator TV з телевізора й спробуйте ще раз.',
  'TV’de bu sürümden daha yeni bir TV uygulaması kurulu.':
      'На телевізорі встановлено новіший застосунок, ніж ця версія.',
  'TV’de yeterli boş yer yok.': 'На телевізорі недостатньо вільного місця.',
  'TV uygulaması kurulamadı ({0}).': 'Не вдалося встановити застосунок для ТВ ({0}).',
  'Bu TV’nin işlemcisine uygun TV uygulaması yok ({0}).':
      'Для процесора цього телевізора немає застосунку ({0}).',
  'Güncelleme iptal edildi.': 'Оновлення скасовано.',
  'TV ile bağlantı koptu. Tekrar dene.': 'З’єднання з телевізором перервалося. Спробуйте ще раз.',
  'TV uygulamasını güncelle': 'Оновити застосунок для ТВ',
  'Yeni sürüm: {0}. TV’deki sürüm 1.0.7 veya daha eski.':
      'Нова версія: {0}. На телевізорі 1.0.7 або старіша.',
  'Yeni sürüm: {0}. TV’deki sürüm: {1}.': 'Нова версія: {0}. Версія на телевізорі: {1}.',
  'TV’de bir kez yapılacaklar': 'Кроки, які потрібно виконати на телевізорі один раз',
  'TV’de Ayarlar → Sistem → Hakkında’ya gir (bazı TV’lerde Ayarlar → Cihaz Tercihleri → Hakkında).':
      'Відкрийте на телевізорі Налаштування → Система → Про пристрій (на деяких телевізорах Налаштування → Параметри пристрою → Про пристрій).',
  '“Android TV OS derlemesi” (ya da “Derleme”) satırına art arda 7 kez bas. “Artık geliştiricisiniz” yazısı çıkar.':
      'Натисніть рядок «Збірка ОС Android TV» (або «Збірка») 7 разів поспіль. З’явиться «Тепер ви розробник».',
  'Geri dön, Sistem (ya da Cihaz Tercihleri) → Geliştirici seçenekleri’ni aç ve “USB hata ayıklama”yı aç. Listede “Ağ üzerinden hata ayıklama” varsa onu da aç.':
      'Поверніться назад, відкрийте Система (або Параметри пристрою) → Для розробників і ввімкніть «Налагодження USB». Якщо у списку є «Налагодження через мережу», увімкніть і його.',
  'Aşağıdaki Güncelle’ye bas. TV’de “USB hata ayıklamaya izin verilsin mi?” penceresi çıkınca “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.':
      'Натисніть нижче «Оновити». Коли на телевізорі з’явиться «Дозволити налагодження USB?», позначте «Завжди дозволяти з цього комп’ютера» і натисніть «Дозволити».',
  'Ayarların, eşleştirmen ve dil seçimin korunur. USB hata ayıklamayı açık bırakırsan sonraki güncellemeler tek dokunuşla olur.':
      'Налаштування, пара й вибір мови збережуться. Якщо залишити налагодження USB увімкненим, наступні оновлення робляться одним дотиком.',
  'TV adresi': 'Адреса телевізора',
  'Eşleşmiş TV’nin adresi otomatik yazılır. Gerekirse TV’de Ayarlar → Ağ’daki IP adresini gir.':
      'Адреса телевізора, з яким створено пару, заповнюється автоматично. За потреби введіть IP-адресу з Налаштування → Мережа на телевізорі.',
  'Güncelle': 'Оновити',
  'Olmazsa: siteden indirip kendin kur': 'Якщо не працює: завантажте із сайту й установіть вручну',
  'TV uygulaması güncellendi': 'Застосунок для ТВ оновлено',
  'TV uygulamasının yeni sürümü ({0}) çıktı. Yeni özelliklerin TV’de çalışması için güncelle. Telefondan güncelleyebilirsin; ayarların ve eşleştirmen korunur.':
      'Вийшла нова версія застосунку для ТВ ({0}). Оновіть його, щоб нові функції працювали на телевізорі. Це можна зробити з телефона; налаштування й пара збережуться.',
  'Sonra': 'Пізніше',
  'TV uygulamasının yeni sürümü var ({0}).': 'Доступна нова версія застосунку для ТВ ({0}).',
  'TV uygulaması kuruldu ve TV’de açıldı. Şimdi TV’deki eşleştirme kodunu gir.':
      'Застосунок для ТВ встановлено й відкрито на телевізорі. Тепер введіть код пари, показаний на телевізорі.',
  'Kur': 'Установити',
  'TV’nin IP adresini öğren: TV’de Ayarlar → Ağ ve İnternet → bağlı olduğun Wi-Fi ağına gir, IP adresi orada yazar.':
      'Дізнайтеся IP-адресу телевізора: відкрийте на ньому Налаштування → Мережа й інтернет → мережа Wi-Fi, до якої він підключений; IP-адресу показано там.',
  'Aşağıya TV’nin IP adresini yazıp Kur’a bas. TV’de “USB hata ayıklamaya izin verilsin mi?” penceresi çıkınca “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.':
      'Введіть нижче IP-адресу телевізора й натисніть «Установити». Коли на телевізорі з’явиться «Дозволити налагодження USB?», позначте «Завжди дозволяти з цього комп’ютера» і натисніть «Дозволити».',
  'TV uygulamasını uzaktan kur': 'Установити застосунок для ТВ віддалено',
  'Kurulumdan sonra TV uygulaması açılır ve eşleştirme kodunu gösterir. USB hata ayıklamayı açık bırakırsan güncellemeler de telefondan tek dokunuşla olur.':
      'Після встановлення застосунок відкриється на телевізорі й покаже код пари. Якщо залишити налагодження USB увімкненим, оновлення з телефона теж робляться одним дотиком.',
  'TV’de Ayarlar → Ağ ve İnternet’te yazan IP adresini gir. Telefon ile TV aynı Wi-Fi ağında olmalı.':
      'Введіть IP-адресу з Налаштування → Мережа й інтернет на телевізорі. Телефон і телевізор мають бути в одній мережі Wi-Fi.',
  'Önce TV uygulamasını kur': 'Спершу встановіть застосунок для ТВ',
  '**Oyun Çevirmeni TV**’yi telefondan uzaktan kurabilirsin. TV’de bir kez **USB hata ayıklama**yı açman yeterli, gerisini telefon yapar.':
      '**Console Game Translator TV** можна встановити віддалено з телефона. Потрібно лише один раз увімкнути на телевізорі **Налагодження USB**; решту зробить телефон.',
  'Uzaktan kur': 'Установити віддалено',
  'TV ile telefon aynı Wi-Fi ağında olsun.': 'Телевізор і телефон мають бути в одній мережі Wi-Fi.',
  'Aşağıda TV’yi ağda bul’a bas ve TV’ni seç (bulunamazsa IP adresini elle yaz), sonra Kur’a bas. TV’de “USB hata ayıklamaya izin verilsin mi?” penceresi çıkınca “Bu bilgisayardan her zaman izin ver”i işaretleyip İzin ver’e bas.':
      'Натисніть нижче «Знайти телевізор у мережі» і виберіть свій телевізор (якщо не знаходиться, введіть його IP-адресу), потім натисніть «Установити». Коли на телевізорі з’явиться «Дозволити налагодження USB?», позначте «Завжди дозволяти з цього комп’ютера» і натисніть «Дозволити».',
  'TV bulunamazsa TV’de Ayarlar → Ağ ve İnternet → bağlı olduğun Wi-Fi ağında yazan IP adresini gir.':
      'Якщо телевізор не знаходиться, введіть IP-адресу, показану на ньому в Налаштування → Мережа й інтернет → мережа Wi-Fi, до якої він підключений.',
  'Ağ taranıyor…': 'Пошук у мережі…',
  'TV bulunamadı. USB hata ayıklamanın açık olduğundan emin olup tekrar dene ya da TV’nin IP adresini aşağıya elle yaz.':
      'Телевізор не знайдено. Перевірте, чи ввімкнено налагодження USB, і спробуйте ще раз або введіть IP-адресу телевізора нижче.',
  'Bulunan cihazlar, seçmek için dokun:': 'Знайдені пристрої, торкніться, щоб вибрати:',
  'Ekran yazılarını otomatik çevir': 'Автоматично перекладати тексти на екрані',
  'Neler çevrilsin?': 'Що перекладати?',
  'Görev ve hedef yazısı': 'Тексти цілей і місій',
  'Yardım kutuları ve tuş ipuçları': 'Вікна підказок і написи кнопок',
  'Diğer ekran yazıları': 'Інші тексти на екрані',
  'En fazla 9 OCR alanıyla çalışır; fazlası olunca ekran yazıları okunmaz.':
      'Працює щонайбільше з 9 областями OCR; якщо їх більше, тексти на екрані не читаються.',
  'Menüler (duraklatma, harita, ayarlar)': 'Меню (пауза, карта, налаштування)',
  'Menülerde Türkçeyi yanına yaz': 'Писати переклад поруч із текстом меню',
  'Oyunlar': 'Ігри',
  'Yazı tipi, renk, boyut ve yeri': 'Шрифт, колір, розмір і розташування',
  'OCR alanları': 'Області OCR',
  'OCR {0} ile birlikte taşı': 'Рухати разом з OCR {0}',
  'OCR {0} tarama sıklığı': 'Частота читання OCR {0}',
  'Oyundaki yazıların okunduğu yerler': 'Де читається текст гри',
  'Bu oyun için OCR alanları hazır.': 'Області OCR для цієї гри готові.',
  'Göster': 'Показати',
  'Oyunun hazır yerleşimine dön': 'Готове розташування для гри',
  'Oyunun hazır OCR alanları yerleştirildi.': 'Готові області OCR цієї гри застосовано.',
  'Geri al': 'Скасувати дію',
  'Konuşmacı adını göster': 'Показувати ім’я мовця',
  'Altyazının başında, örneğin Joel:': 'Перед субтитром, наприклад Joel:',
  'Oyundaki renkler': 'Кольори гри',
  'Adlar ve renkli kelimeler oyundaki gibi': 'Імена й кольорові слова, як у грі',
  'Ekran': 'Екран',
  'Ekran yazıları': 'Тексти на екрані',
  'Menüler, harita, görev ve yardım yazıları': 'Меню, карта, цілі та підказки',
  'Çeviriler telefonun sesiyle okunur': 'Телефон озвучує переклади',
  'Altyazı, ekran yazıları ve oyuna özel ayarlar.':
      'Субтитри, тексти на екрані й налаштування для окремих ігор.',
  'Oyuna özel': 'Для окремих ігор',
  'GTA 6 telefonu': 'Телефон GTA 6',
  'Yalnız GTA 6 seçiliyken çalışır': 'Працює, лише коли вибрано GTA 6',
  'Altyazı alanları': 'Області субтитрів',
  'OCR ipucu': 'Порада щодо OCR',
  'Okuma': 'Читання',
  'Yazı': 'Текст',
  'Arka plan': 'Фон',
  'Satın alma sistemi bu cihazda kullanılamıyor.': 'Покупки недоступні на цьому пристрої.',
  'Apple hesabı doğrulanamadı. Hesabın silinmedi.':
      'Не вдалося підтвердити обліковий запис Apple. Ваш обліковий запис не видалено.',
  'App Store satın alımın bulundu ancak Premium erişimin doğrulanamadı. Yeniden ödeme yapma. Satın alımları geri yükle veya destekle iletişime geç.':
      'Покупку в App Store знайдено, але доступ до Premium не вдалося підтвердити. Не платіть ще раз. Відновіть покупки або зверніться до підтримки.',
  'Uygulamada giriş yaptığın hesabı seçerek tekrar dene.':
      'Виберіть обліковий запис, з яким ви ввійшли в застосунок, і спробуйте ще раз.',
  'Hesabın doğrulanamadı. Tekrar giriş yapmayı dene.':
      'Не вдалося підтвердити ваш обліковий запис. Спробуйте ввійти ще раз.',
  'Bu satın alım App Store hesabında zaten aktif. Satın alımları geri yükle.':
      'Ця покупка вже активна у вашому обліковому записі App Store. Відновіть покупки.',
  'Ödemen App Store onayı bekliyor. Tamamlandığında erişim durumunu yenile.':
      'Платіж очікує схвалення в App Store. Після завершення оновіть стан доступу.',
  'Satın alım başka bir hesaba bağlı görünüyor. Satın aldığın Apple hesabını kontrol et veya destekle iletişime geç.':
      'Ця покупка, схоже, належить іншому обліковому запису. Перевірте обліковий запис Apple, з якого її зроблено, або зверніться до підтримки.',
  'App Store bu hesapta satın almaya izin vermiyor. Ekran Süresi kısıtlamalarını ve mağaza hesabını kontrol et.':
      'App Store не дозволяє покупки в цьому обліковому записі. Перевірте обмеження «Екранного часу» і свій обліковий запис у магазині.',
  'Uygulamadaki hesabın kalıcı olarak silinir ve oturumun kapatılır. Tekrarlanan denemeleri önleyen bitiş kaydı saklanır. Bu işlem App Store aboneliğini iptal etmez; aboneliğini iPhone Ayarlar › Apple Hesabı › Abonelikler’den yönetebilirsin.':
      'Ваш обліковий запис застосунку буде остаточно видалено, і ви вийдете з нього. Запис про завершення, який не дає повторити пробний період, зберігається. Підписка App Store при цьому не скасовується; керуйте нею в Параметри iPhone › Обліковий запис Apple › Підписки.',
  'Hesabın': 'Ваш обліковий запис',
  'Deneme ve hesap işlemleri için Apple veya Google hesabınla giriş yap.':
      'Увійдіть через Apple або Google, щоб отримати пробний період і керувати обліковим записом.',
  'Apple ile giriş yap': 'Увійти через Apple',
  'Giriş yöntemini seç': 'Виберіть спосіб входу',
  'App Store teklif kodu': 'Код пропозиції App Store',
  'Önceki satın alımlarını App Store’dan geri getir.': 'Відновіть попередні покупки з App Store.',
  'Girişin tamamlandı. Ücretsiz denemen, Çeviriyi başlat düğmesine basıp Remote Play bağlantısı kurulduğunda başlayacak.':
      'Ви ввійшли. Безплатний пробний період почнеться, коли ви торкнетеся «Почати переклад» і підключиться Remote Play.',
  'App Store denemen {0} tarihine kadar aktif. Ücret alınmasını istemiyorsan deneme bitmeden App Store’dan iptal et.':
      'Пробний період App Store діє до {0}. Щоб уникнути оплати, скасуйте його в App Store до завершення.',
  'Premium aktif. Aboneliğini App Store’dan yönetebilirsin.':
      'Premium активний. Підпискою можна керувати в App Store.',
  'App Store ile güvenli ödeme': 'Безпечна оплата через App Store',
  'Son ödeme koşulları App Store ekranında gösterilir.':
      'Остаточні умови оплати показуються на екрані App Store.',
  'App Store aboneliğini yönet / iptal et': 'Керувати підпискою App Store / скасувати її',
  'Deneme için giriş yap': 'Увійти й спробувати',
  'Apple veya Google hesabınızla {0} dakika ücretsiz deneyebilirsiniz.':
      'Спробуйте {0} хв безплатно з обліковим записом Apple або Google.',
  '{0} / {1}. Aboneliğin otomatik yenilenir; App Store’dan iptal edebilirsin.':
      '{0} / {1}. Підписка поновлюється автоматично; скасувати її можна в App Store.',
  'App Store deneme aboneliğin aktif. {0}{1}': 'Пробна підписка App Store активна. {0}{1}',
  'Bu özellik iPhone sürümünde henüz yok.': 'Ця функція ще недоступна на iPhone.',
  'Model C iPhone\'da kullanılamıyor.': 'Model C недоступна на iPhone.',
  'Deneme için Google veya Apple hesabınla giriş yap.':
      'Щоб отримати пробний період, увійдіть через Google або Apple.',
  'Deneme durumu alınamadı. Hesap girişini ve internet bağlantını kontrol et.':
      'Не вдалося отримати стан пробного періоду. Перевірте вхід в обліковий запис і з’єднання з інтернетом.',
  'Güvenlik doğrulaması açılamadı. Uygulamayı yeniden açıp tekrar dene.':
      'Не вдалося відкрити перевірку безпеки. Відкрийте застосунок знову й повторіть спробу.',
  'Remote Play karesi bekleniyor': 'Очікування зображення Remote Play',
  'Ekranı açmak için dokun': 'Торкніться, щоб знову ввімкнути екран',
  'Arka planda sürdür (Resim içinde resim)': 'Перекладати далі у фоні (Картинка в картинці)',
  'Bu cihaz Resim içinde resmi desteklemiyor. Oyun oynarken uygulamayı ekranda açık tut.':
      'Цей пристрій не підтримує «Картинку в картинці». Під час гри тримайте застосунок відкритим на екрані.',
  'Uygulamadan çıkınca bu görüntü ve canlı altyazı küçük bir pencerede sürer, çeviri ve TV’ye gönderim devam eder. Küçük pencereyi kapatırsan iOS uygulamayı duraklatır.':
      'Коли ви виходите із застосунку, це зображення й субтитри залишаються в малому вікні, а переклад і надсилання на телевізор тривають. Якщо закрити мале вікно, iOS призупинить застосунок.',
  'Oyun oynarken uygulamayı ekranda açık tut ya da bu ayarı aç. iOS, uygulama arka plana geçince bağlantıyı durdurur.':
      'Під час гри тримайте застосунок відкритим на екрані або ввімкніть це налаштування. Коли застосунок переходить у фон, iOS зупиняє з’єднання.',
  'Küçük pencereyi aç': 'Відкрити мале вікно',
  'Ekranı karart': 'Затемнити екран',
  'En hızlı çeviri için ekranı karart. Telefon biraz daha ısınır, pil daha çabuk azalır. Kilitlersen çeviri sürer ama yavaşlayabilir.':
      'Для найшвидшого перекладу залишайте екран затемненим. Телефон трохи більше нагрівається, а батарея розряджається швидше. Якщо заблокувати його, переклад триває, але може сповільнитися.',
  'Ekran kilitlenirse iOS çeviriyi durdurur. Ekranı karartınca çeviri sürer; dokununca ekran açılır.':
      'Коли екран заблоковано, iOS зупиняє переклад. Із затемненим екраном переклад триває; торкніться, щоб знову його ввімкнути.',
  'Uygulama arka plandayken ya da ekran kilitliyken iOS çeviriyi durdurdu. Remote Play yeniden bağlanıyor.':
      'iOS зупинила переклад, бо застосунок був у фоні або екран було заблоковано. Remote Play підключається знову.',
  'Yerel - Hızlı': 'Локальний - швидкий',
  'Yerel çeviri dilleri': 'Мови локального перекладу',
  'Yerel çeviri için seçili kaynak ve hedef dil paketlerini önce indir.':
      'Спершу завантажте вибрані вихідний і цільовий пакети для локального перекладу.',
  'Yerel - Hızlı ile yerel çeviri kullanılıyor.':
      'Для локального перекладу використовується «Локальний - швидкий».',
  'Bu dil çifti için yerel paket yüklü değil. Yerel - Hızlı dil paketini indir. Önbellekteki çeviriler kullanılabilir.':
      'Для цієї мовної пари немає встановленого локального пакета. Завантажте мовний пакет «Локальний - швидкий». Переклади з кешу залишаються доступними.',
  'Yerel paket açılamadı. Yerel - Hızlı dil paketini yeniden indir. Önbellekteki çeviriler kullanılabilir.':
      'Не вдалося відкрити локальний пакет. Завантажте мовний пакет «Локальний - швидкий» ще раз. Переклади з кешу залишаються доступними.',
  'Gemini beklerken önce önbellek, ardından bu dil çifti için yüklü Yerel - Hızlı paketi kullanılır. Yerel paketleri Yerel - Hızlı’nın dil paketleri bölümünden indirebilirsin.':
      'Коли Gemini очікує, спершу використовуються переклади з кешу, а потім встановлений пакет «Локальний - швидкий» для цієї мовної пари. Завантажте локальні пакети в розділі мовних пакетів «Локальний - швидкий».',
  'En fazla 5 anahtar ekleyebilirsin. Bir anahtar sınıra ulaşırsa hazır diğer anahtara geçilir; hepsi bekliyorsa önbellek ve yüklü yerel paketler kullanılır.':
      'Можна додати до 5 ключів. Коли один досягне обмеження, використовується інший доступний. Якщо всі ключі очікують, працюють переклади з кешу та встановлені локальні пакети.',
  'Uygulama dili Yerel - Hızlı’nın hedef dilini otomatik ayarlar.':
      'Мова застосунку автоматично задає цільову мову для «Локальний - швидкий».',
  'Dosya altyazı metinlerini içerir; API anahtarlarını ve hesap bilgilerini içermez. İçeri aktarma mevcut kayıtları birleştirir; ayarlarını değiştirmez. Yerel çeviri oturum önbelleği yedeğe dahil değildir.':
      'Файл містить текст субтитрів, але не містить ключів API чи даних облікового запису. Імпорт об’єднує збережені записи й не змінює ваших налаштувань. Кеш сеансу локального перекладу не включено.',
  'Dil menüleri seçili modelin desteklediği tüm dilleri gösterir; indirilmemiş olanlar “indirilmedi” olarak işaretlenir. Dili seçtikten sonra altındaki İndir’e dokun veya Dilleri görüntüle ve indir’den paketi indir. Kaynak ve hedef dil paketleri ayrı gerekir. Bir modelin listesinde bulunmayan dil için diğer modellerin desteklediği dilleri kontrol et.':
      'У меню мов показано всі мови, які підтримує вибрана модель; ще не завантажені позначено «не завантажено». Після вибору торкніться «Завантажити» під ним або завантажте пакет у розділі «Переглянути й завантажити мови». Пакети вихідної та цільової мов потрібні окремо. Якщо модель не пропонує якоїсь мови, перегляньте мови інших моделей.',
  'DeepL {0} dilini desteklemiyor. Bu dile DeepL ile çeviri yapılmaz; başka bir model seç ya da hedef dili değiştir.':
      'DeepL не підтримує мову «{0}». Цією мовою він не перекладатиме; виберіть іншу модель або змініть цільову мову.',
  'DeepL seçilen hedef dile çeviri yapmıyor. Çeviri yapılmadı; başka bir model ya da hedef dil seç.':
      'DeepL не перекладає вибраною цільовою мовою. Нічого не перекладено; виберіть іншу модель або цільову мову.',
  'LG TV\'de gösterilmez.': 'Не показується на телевізорах LG.',
  'Samsung TV\'de çalışması için TV uygulaması en az {0} sürümü olmalı.':
      'Потрібен застосунок для Samsung TV {0} або новіший.',
  'Dublaj': 'Дубляж',
  'Altyazı + Dublaj': 'Субтитри + дубляж',
  'Dublaj indiriliyor: %{0}. Bitene kadar altyazı çalışır, sonra ses kendiliğinden başlar.':
      'Завантаження дубляжу: {0}%. Доки воно триває, працюють субтитри, потім голоси ввімкнуться самі.',
  'Dublajı güncelle ({0} MB)': 'Оновити дубляж ({0} МБ)',
  'Dublajı indir ({0} MB)': 'Завантажити дубляж ({0} МБ)',
  'Karakterlere özel seslendirme; aylık, yıllık ve süresiz Premium’a dahil.':
      'Окремий голос для кожного персонажа, входить у місячний, річний і довічний Premium.',
  'Aylık plana geç': 'Перейти на місячний тариф',
  'Dublaj aylık, yıllık ve süresiz planlarda. Haftalık planda altyazı çevirisi aynen devam eder.':
      'Дубляж входить у місячний, річний і довічний тарифи. У тижневому тарифі переклад субтитрів працює, як і раніше.',
  'Dublaj için planını yükselt': 'Отримайте дубляж із вищим тарифом',
  'Süresiz planı alırsan haftalık aboneliğini mağazadan iptal etmeyi unutma.':
      'Якщо купуєте довічний тариф, не забудьте скасувати тижневу підписку в магазині.',
  'Dublaj hariç': 'Без дубляжу',
  'Dublaj dahil': 'З дубляжем',
  'Dublaj dili': 'Мова дубляжу',
  'Arapça': 'Арабська',
  '{0} dublaj': 'Дубляж: {0}',
  'Bu dil için henüz dublaj yok.': 'Цією мовою дубляжу ще немає.',
  '{0} dk': '{0} хв',
  '{0} sa {1} dk': '{0} год {1} хв',
  'Premium ile aç': 'Відкрити з Premium',
  'Hazırlanıyor %{0}': 'Підготовка {0}%',
  'İndiriliyor %{0}': 'Завантаження {0}%',
  'Dublajı indirmek için hesabınla giriş yap.':
      'Щоб завантажити дубляж, увійдіть у свій обліковий запис.',
  'Çok fazla deneme oldu. Biraz sonra tekrar dene.': 'Забагато спроб. Спробуйте трохи пізніше.',
  'Dublaj indirilemedi. Bağlantını kontrol edip tekrar dene.':
      'Не вдалося завантажити дубляж. Перевірте з’єднання та спробуйте ще раз.',
  'Premium’un doğrulanamadı. Biraz sonra tekrar dene; sürerse bize yaz.':
      'Не вдалося перевірити ваш Premium. Спробуйте трохи пізніше; якщо це повторюється, напишіть нам.',
  'Parlak kenarlı arka plan': 'Фон із блискучим краєм',
  'Seslendirilen satırları boş kutuyla kapat': 'Закривати озвучені репліки порожньою рамкою',
  'Dublaj sesi TV\'den gelsin': 'Відтворювати дубляж на телевізорі',
  'Android TV uygulamasıyla; kapalıysa ses bu cihazdan gelir':
      'Із застосунком для Android TV; якщо вимкнено, голос звучить на цьому пристрої',
  'Dublaj ses seviyesi: %{0}': 'Гучність дубляжу: {0}%',
  'Oyunun sesi değişmez; dublaj öne çıkıyorsa kıs.':
      'Звук самої гри не змінюється; якщо дубляж загучний, зменште це значення.',
  'Çeviri': 'Переклад',
  'Dublaj + Çeviri': 'Дубляж + переклад',
  'Çeviriyi gösterme': 'Приховати переклад',
  'Seslendirilen satırın yalnız sesi gelir.': 'Озвучені репліки буде лише чути.',
  'Varsayılana döndür (%{0})': 'Повернути типове ({0}%)',
  'Arka plan stili': 'Стиль фону',
  'Düz': 'Суцільний',
  'Parlak kenarlı': 'Блискучий край',
  'Kutup ışığı': 'Полярне сяйво',
  'Düz stil İngilizcenin üstünü hep tam kapatır; saydamlık için başka bir stil seç.':
      'Суцільний завжди повністю закриває англійську; для прозорості виберіть інший стиль.',
  'İpucu: oyunun ses ayarlarından yalnız diyalog (konuşma) sesini kıs. Müzik ve efektler aynı kalır, Türkçe dublaj öne çıkar.':
      'Порада: у налаштуваннях звуку гри зменште лише гучність діалогів (голосів). Музика й ефекти не зміняться, а турецький дубляж буде чути краще.',
  '%100 kaydın kendi sesi, üstü sesi yükseltir. Oyunun sesi değişmez.':
      '100% — це оригінальний запис; більше значення робить його гучнішим. Звук самої гри не змінюється.',
  'Dublaj için hesabınla giriş yap. Satın aldığın plan hesabına aktarılır, yeniden ödemezsin.':
      'Щоб отримати дубляж, увійдіть у свій обліковий запис. Придбаний тариф перейде на нього; платити знову не доведеться.',
  'Giriş yap': 'Увійти',
  'Uygulama': 'Застосунок',
  'BETA': 'BETA',
  'Xbox (Beta)': 'Xbox (Beta)',
  'Xbox bağlantısı (Beta)': 'Підключення Xbox (Beta)',
  'Xbox desteği yeni. Sorun yaşarsan bize bildir.':
      'Підтримка Xbox нова. Якщо щось піде не так, повідомте нам.',
  'Kendi Microsoft hesabınla, evdeki Xbox’ından':
      'З вашого домашнього Xbox, із вашим обліковим записом Microsoft',
  'Xbox bağlı': 'Xbox підключено',
  'Xbox hazır': 'Xbox готовий',
  'Xbox’a bağlanılıyor': 'Підключення до Xbox',
  'Xbox’a bağlanılıyor…': 'Підключення до Xbox…',
  'Xbox’a bağlan': 'Підключитися до Xbox',
  'Xbox bağlantısı kapatılıyor…': 'Завершення з’єднання з Xbox…',
  'Xbox bağlantısı kesildi.': 'Xbox відключено.',
  'Xbox’ı kur': 'Налаштувати Xbox',
  'Görüntüye dön': 'Назад до зображення',
  'Görüntüyü aç': 'Відкрити зображення',
  'Xbox ayarları': 'Налаштування Xbox',
  'Yeniden bağlanılıyor…': 'Повторне підключення…',
  'Önce Xbox kurulumunu tamamla': 'Спершу завершіть налаштування Xbox',
  'Xbox’a bağlanır ve altyazılar TV’de başlar': 'Підключає Xbox і вмикає субтитри на ТВ',
  'Bağlantı açık': 'З’єднання відкрите',
  'Konsolu değiştirmek için önce çeviriyi ve bağlantıyı durdur.':
      'Щоб змінити консоль, спершу зупиніть переклад і з’єднання.',
  'Xbox bağlantısı ve devam eden çeviri durur. İstediğin zaman yeniden bağlanabilirsin.':
      'З’єднання з Xbox і поточний переклад буде зупинено. Підключитися знову можна будь-коли.',
  'Xbox, uzaktan oynatma açıkken TV’nin sesini kesip oyun sesini telefona gönderir. Oyunu Xbox’ta kendi kumandanla oynamaya devam et.':
      'Поки ввімкнено віддалену гру, Xbox вимикає звук телевізора й передає звук гри на телефон. Грайте далі на Xbox зі своїм контролером.',
  'Microsoft hesabınla giriş yap': 'Увійдіть з обліковим записом Microsoft',
  'Xbox’ta oyun oynadığın hesabı kullan; ikinci bir hesap gerekmez. Giriş, Microsoft’un kendi sayfasında yapılır, şifreni uygulama görmez.':
      'Використовуйте обліковий запис, з яким граєте на Xbox; другий не потрібен. Ви входите на сторінці Microsoft, тож застосунок ніколи не бачить вашого пароля.',
  'Microsoft ile giriş yap': 'Увійти через Microsoft',
  'Microsoft sayfasına bu kodu yaz': 'Введіть цей код на сторінці Microsoft',
  'Kodu kopyala': 'Скопіювати код',
  'Kod kopyalandı': 'Код скопійовано',
  'Sayfa: {0}\nGirişi bitirince buraya dön, gerisi kendiliğinden tamamlanır.':
      'Сторінка: {0}\nПісля входу поверніться сюди; решта відбудеться сама.',
  'Microsoft sayfasını aç': 'Відкрити сторінку Microsoft',
  'Girişin tamamlanması bekleniyor…': 'Очікування завершення входу…',
  'Xbox’ını seç': 'Виберіть свій Xbox',
  'Xbox’ta Ayarlar › Cihazlar ve bağlantılar › Uzak özellikler’i aç ve uzaktan oynatmayı etkinleştir. Xbox ile telefon aynı ağda olsun.':
      'Відкрийте на Xbox Налаштування › Пристрої та підключення › Віддалені функції і ввімкніть віддалену гру. Тримайте Xbox і телефон в одній мережі.',
  'Xbox’lar aranıyor…': 'Пошук ваших консолей Xbox…',
  'Bu hesapta Xbox bulunamadı. Xbox’ta aynı hesapla oturum açıp yeniden ara.':
      'У цьому обліковому записі Xbox не знайдено. Увійдіть на Xbox із тим самим обліковим записом і повторіть пошук.',
  'Yeniden ara': 'Шукати знову',
  'Oyun sesini telefonda çal': 'Відтворювати звук гри на телефоні',
  'Xbox, uzaktan oynatma açıkken TV’nin sesini kesip oyun sesini telefona gönderir. Sesi daha iyi duymak için telefona kulaklık ya da hoparlör bağlayabilirsin.':
      'Поки ввімкнено віддалену гру, Xbox вимикає звук телевізора й передає звук гри на телефон. Щоб чути краще, підключіть до телефона навушники або колонку.',
  'Microsoft hesabından çık': 'Вийти з Microsoft',
  'Uzaktan oynatma açık': 'Віддалену гру ввімкнено',
  'Uzaktan oynatma kapalı': 'Віддалену гру вимкнено',
  'Microsoft girişinin süresi doldu. Xbox ayarlarından yeniden giriş yap.':
      'Термін входу в Microsoft закінчився. Увійдіть ще раз у налаштуваннях Xbox.',
  'Kodun süresi doldu. Yeni kod al.': 'Термін дії коду закінчився. Отримайте новий.',
  'Microsoft sayfasında izin verilmedi. Tekrar dene.':
      'На сторінці Microsoft не надано дозволу. Спробуйте ще раз.',
  'Bu Microsoft hesabının Xbox profili yok. Xbox’ta kullandığın hesapla giriş yap.':
      'Цей обліковий запис Microsoft не має профілю Xbox. Увійдіть з обліковим записом, який використовуєте на Xbox.',
  'Xbox’a ulaşılamadı. Xbox’ta Ayarlar › Cihazlar ve bağlantılar › Uzak özellikler’i aç ve uzaktan oynatmayı etkinleştir.':
      'Xbox недоступний. Відкрийте на Xbox Налаштування › Пристрої та підключення › Віддалені функції і ввімкніть віддалену гру.',
  'Xbox şu an başka bir cihaza yayın yapıyor. Oradaki uzaktan oynatmayı kapatıp yeniden dene.':
      'Xbox зараз передає зображення на інший пристрій. Закрийте там віддалену гру й спробуйте ще раз.',
  'Xbox yanıt vermedi.': 'Xbox не відповів.',
  'İnternet bağlantısı kurulamadı ya da koptu.':
      'З’єднання з інтернетом немає або воно перервалося.',
  'Xbox’tan gelen görüntü kesildi.': 'Зображення з Xbox зупинилося.',
  'Xbox’tan görüntü gelmedi. Oyunu tamamen kapatıp yeniden aç. Düzelmezse Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, sonra tekrar aç.':
      'Із Xbox не надійшло зображення. Повністю закрийте гру й відкрийте знову. Якщо не допоможе, утримуйте кнопку живлення Xbox 10 секунд, щоб вимкнути його, а потім увімкніть.',
  'Xbox ses gönderdi ama görüntü göndermedi. Oyunu tamamen kapatıp yeniden aç. Düzelmezse Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, sonra tekrar aç.':
      'Із Xbox надійшов звук, але не зображення. Повністю закрийте гру й відкрийте знову. Якщо не допоможе, утримуйте кнопку живлення Xbox 10 секунд, щоб вимкнути його, а потім увімкніть.',
  'Xbox uzaktan oynatmayı başlatamadı. Xbox’ı güç düğmesine 10 saniye basılı tutarak kapat, tekrar açıp yeniden dene.':
      'Xbox не зміг почати віддалену гру. Утримуйте кнопку живлення 10 секунд, щоб вимкнути його, увімкніть і спробуйте ще раз.',
  'Xbox bağlantısı koptu. Sık oluyorsa Xbox’ı modeme kabloyla bağla.':
      'З’єднання з Xbox перервалося. Якщо це трапляється часто, підключіть Xbox до роутера кабелем.',
  'Telefonun Wi-Fi bağlantısı koptu. Bağlantı dönünce kendiliğinden yeniden bağlanılacak.':
      'Телефон утратив з’єднання Wi-Fi. Коли воно повернеться, підключення відновиться саме.',
  'Telefonun Wi-Fi bağlantısı sık sık kopuyor ya da geri gelmiyor. Telefonu modeme yaklaştır. Düzelmezse modemi ve telefonu yeniden başlatıp tekrar bağlan.':
      'Wi-Fi телефона постійно зникає або не повертається. Перенесіть телефон ближче до роутера. Якщо не допоможе, перезапустіть роутер і телефон та підключіться знову.',
  'Xbox hizmeti beklenmedik bir yanıt verdi. Biraz sonra yeniden dene.':
      'Сервіс Xbox надіслав неочікувану відповідь. Спробуйте трохи пізніше.',
  'Sorun bildir': 'Повідомити про проблему',
  'Sorunu bize bildir': 'Повідомте нам про проблему',
  'E-posta uygulaman açılır; hazırlanan e-postayı göndermen yeterli. İçinde bağlantı adımları, telefon modeli ve uygulama sürümü bulunur. Şifren, hesap adın ve oyundaki yazılar bulunmaz.':
      'Відкриється поштовий застосунок; просто надішліть готовий лист. Він містить кроки підключення, модель телефона й версію застосунку. У ньому немає вашого пароля, назви облікового запису чи тексту з гри.',
  'E-postayı aç': 'Відкрити лист',
  'Sorun bildirimi': 'Повідомлення про проблему',
  'Ne oldu?': 'Що сталося?',
  'Örneğin: görüntü donuyor, çeviri gecikiyor':
      'Наприклад: зображення зависає, переклади запізнюються',
  'Ne olduğunu yaz, teknik kayıtla birlikte bize ulaşsın':
      'Напишіть нам, що сталося; технічний запис буде додано',
  'Premium’un bu telefonda doğrulanamadı. Satın alımlarını geri yükle ya da Premium’un hesabındaysa giriş yap.':
      'Не вдалося перевірити Premium на цьому телефоні. Відновіть покупки або ввійдіть, якщо Premium у вашому обліковому записі.',
  'Geri yükle': 'Відновити',
  'Satın alımların geri yüklendi. Oyunu yeniden seç.': 'Покупки відновлено. Виберіть гру ще раз.',
  'Satın alımlar geri yüklenemedi': 'Не вдалося відновити покупки',
  'Yeni oyun bildirimleri': 'Сповіщення про нові ігри',
  'Telefonda bildirim izni kapalı, açmak için dokun':
      'Сповіщення на цьому телефоні заблоковано, торкніться, щоб дозволити',
  'Dilinde yeni oyunlar eklenince sessizce haber verir':
      'Беззвучно повідомляє, коли додаються ігри вашою мовою',
  'TV’ye bağlanılamadı. TV’deki uygulama açık mı ve kod doğru mu bak, sonra tekrar dene.':
      'Не вдалося підключитися до телевізора. Перевірте, чи застосунок на телевізорі відкритий і чи правильний код, і спробуйте ще раз.',
  'Sony’nin sayfası açılmıyorsa internetini kontrol et ya da tarayıcıda giriş yap.':
      'Якщо сторінка Sony не відкривається, перевірте інтернет або ввійдіть у браузері.',
  'Google hesabınla giriş yapıyorsan giriş tarayıcıda açılır.':
      'Якщо ви входите через Google, вхід відкриється в браузері.',
  'Hesap PS5’te zaten varsa yeniden ekleme, yalnız o kullanıcıya geç.':
      'Якщо обліковий запис уже є на PS5, не додавайте його знову; просто перейдіть до цього користувача.',
  'PS5’te ikinci hesabın açık olmalı. Ana hesabın açıksa eşleştirme olmaz.':
      'На PS5 має бути активним ваш другий обліковий запис. З основним пара не створиться.',
  'Kod birkaç dakika geçerlidir. Süresi dolduysa “Cihazı Eşleştir”i yeniden aç.':
      'Код діє кілька хвилин. Якщо термін минув, відкрийте «Підключити пристрій» ще раз.',
  'PS5 bulunmadıysa adresini elle yaz. Adres, PS5’te Ayarlar › Ağ › Bağlantı Durumu’nda yazar.':
      'Якщо PS5 не знаходиться, введіть її адресу. На PS5 вона в Налаштування › Мережа › Стан з’єднання.',
  'TV’deki uygulamamız açık olmalı. İzin isterse ver; altyazı bu izinle oyunun üstünde görünür.':
      'Наш застосунок має бути відкритий на телевізорі. Якщо він просить дозволу, надайте його: завдяки цьому субтитри з’являються поверх гри.',
  'TV bulunmadıysa TV ekranındaki adresi elle yaz.':
      'Якщо телевізор не знаходиться, введіть адресу, показану на його екрані.',
  'Dil paketi inmediyse Wi-Fi bağlantını kontrol edip tekrar dene.':
      'Якщо мовний пакет не завантажився, перевірте Wi-Fi і спробуйте ще раз.',
  'Telefon, {0} ve TV evde aynı ağa bağlı olsun. Misafir ağı kullanma.':
      'Тримайте телефон, {0} і телевізор в одній домашній мережі. Не використовуйте гостьову мережу.',
  'Tarayıcıda giriş yap': 'Увійти в браузері',
  'Konsolu veya TV’yi değiştir': 'Змінити консоль або телевізор',
  'Sık sorulan sorular': 'Поширені запитання',
  'İkinci hesap aç': 'Створити другий обліковий запис',
  'Sony’nin sayfasında yeni hesap oluşturmayı seç.':
      'На сторінці Sony виберіть створення нового облікового запису.',
  'Ana hesabındakinden farklı bir e-posta adresi yaz.':
      'Використайте іншу адресу електронної пошти, ніж для основного облікового запису.',
  'Hesap açılınca aynı sayfada giriş yap.':
      'Коли обліковий запис буде готовий, увійдіть на тій самій сторінці.',
  'Hesap ücretsizdir, PS Plus gerekmez.': 'Обліковий запис безплатний і не потребує PS Plus.',
  'Sony sayfasını aç': 'Відкрити сторінку Sony',
  'Cihazlarını seç': 'Виберіть свої пристрої',
  'Yalnız sana gereken adımları göstereceğiz. Birkaç dakika sürer, yarıda bırakırsan kaldığın yerden devam edersin.':
      'Ми покажемо лише потрібні вам кроки. Це займе кілька хвилин; можна зупинитися будь-коли й продовжити з того самого місця.',
  'Oyun konsolun': 'Ваша консоль',
  'Sony, Philips, TCL, Xiaomi ve benzerleri': 'Sony, Philips, TCL, Xiaomi та інші',
  'Televizyonun': 'Ваш телевізор',
  'Telefon, konsol ve TV açık ve evde aynı ağa bağlı olsun.':
      'Тримайте телефон, консоль і телевізор увімкненими та в одній домашній мережі.',
  'Başla': 'Почати',
  'Bu hesabı PS5’e ekle': 'Додайте цей обліковий запис на PS5',
  'Telefonda girdiğin hesap PS5’te de kullanıcı olmalı.':
      'Обліковий запис, з яким ви ввійшли на телефоні, має також бути користувачем на PS5.',
  'PS5’in ana ekranında sağ üstteki profil resmini seç.':
      'На головному екрані PS5 виберіть зображення профілю праворуч угорі.',
  'Kullanıcı Değiştir › Kullanıcı Ekle’yi seç.':
      'Виберіть Змінити користувача › Додати користувача.',
  'Telefonda girdiğin ikinci hesapla oturum aç.':
      'Увійдіть із другим обліковим записом, який ви використали на телефоні.',
  'Hesap PS5’te zaten varsa yalnız o kullanıcıya geç.':
      'Якщо обліковий запис уже є на PS5, просто перейдіть до цього користувача.',
  'Xbox’ını bağla': 'Підключіть свій Xbox',
  'Xbox’ta kullandığın Microsoft hesabıyla giriş yap ve evdeki Xbox’ını seç.':
      'Увійдіть з обліковим записом Microsoft, який використовуєте на Xbox, і виберіть свій домашній Xbox.',
  'Xbox bağlandı': 'Xbox підключено',
  'İkinci PSN hesabınla giriş yap': 'Увійдіть із другим обліковим записом PSN',
  'Telefon oyunu bu hesapla görür. Sen ana hesabınla oynamaya devam edersin.':
      'Телефон бачить гру через цей обліковий запис. Ви й далі граєте з основним.',
  'Ana hesabını bağlama. Bağlarsan oyun sırasında bağlantı kopar.':
      'Не підключайте основний обліковий запис. З’єднання перерветься під час гри.',
  'Hesap bağlandı': 'Обліковий запис підключено',
  'Başka hesap bağla': 'Підключити інший обліковий запис',
  'Şifreni yalnız Sony görür.': 'Ваш пароль бачить лише Sony.',
  'İkinci hesabım yok': 'У мене немає другого облікового запису',
  'PS5’teki kodu yaz': 'Введіть код із PS5',
  'PS5 eşleştirildi': 'Пару з PS5 створено',
  'PS5’te ikinci hesabın açık olsun.': 'Використовуйте на PS5 свій другий обліковий запис.',
  'Ayarlar › Sistem › Uzaktan Oynama’ya gir ve Uzaktan Oynama’yı Etkinleştir’i aç.':
      'Відкрийте Налаштування › Система › Remote Play і ввімкніть «Увімкнути Remote Play».',
  'Cihazı Eşleştir’i seç. Ekranda 8 haneli bir kod çıkar.':
      'Виберіть «Підключити пристрій». На екрані з’явиться 8-значний код.',
  'PS5 aranıyor…': 'Пошук вашої PS5…',
  'PS5 henüz bulunamadı. PS5 açık mı ve telefonla aynı ağda mı bak.':
      'Вашу PS5 ще не знайдено. Перевірте, чи вона ввімкнена й у тій самій мережі, що й телефон.',
  'Uyku modunda, PS5’i aç': 'У режимі спокою, увімкніть PS5',
  'PS5 adresini elle yaz': 'Ввести адресу PS5',
  'PS5 ekranındaki 8 haneli kod': '8-значний код на екрані PS5',
  'TV’ni bağla': 'Підключіть свій телевізор',
  'TV bağlandı': 'Телевізор підключено',
  'Başka TV bağla': 'Підключити інший телевізор',
  'LG TV’ye uygulama kurman gerekmez. TV’nin adresini yazarsın, TV’de çıkan isteği kumandayla onaylarsın.':
      'На телевізорі LG застосунок не потрібен. Ви вводите адресу телевізора й підтверджуєте запит пультом.',
  'Uygulamamızı TV’ye kur. Kuruluysa bu adımı geç.':
      'Установіть наш застосунок на телевізор. Якщо він уже є, пропустіть цей крок.',
  'TV’ye telefondan kur': 'Установити на телевізор із телефона',
  'TV’de uygulamamızı aç.': 'Відкрийте наш застосунок на телевізорі.',
  'TV’de çıkan 6 haneli kodu buraya yaz.': 'Введіть тут 6-значний код із телевізора.',
  'TV henüz bulunamadı. TV’de uygulamamız açık mı bak.':
      'Ваш телевізор ще не знайдено. Перевірте, чи на ньому відкрито наш застосунок.',
  'TV adresini elle yaz': 'Ввести адресу телевізора',
  'Xbox’ta oyununu aç.': 'Відкрийте свою гру на Xbox.',
  'PS5’te ana hesabına geç ve oyununu aç.':
      'На PS5 перейдіть до основного облікового запису й відкрийте свою гру.',
  'Aşağıdan oyununu seç, çeviriler daha hızlı ve doğru olur.':
      'Виберіть нижче свою гру, щоб переклад був швидшим і точнішим.',
  'Kolu açınca PS5’te ana hesabını seç. İkinci hesapla oynarsan bağlantı kopar.':
      'Увімкнувши контролер, виберіть на PS5 свій основний обліковий запис. Якщо грати з другим, з’єднання перерветься.',
  'Oyununu seç': 'Виберіть свою гру',
  'Henüz seçilmedi': 'Ще не вибрано',
  'Dil paketi indiriliyor…': 'Завантаження мовного пакета…',
  'Dil paketi indirilemedi. Tekrar denemek için dokun.':
      'Мовний пакет не завантажився. Торкніться, щоб спробувати ще раз.',
  'Devam et': 'Продовжити',
  'Hesap doğrulanıyor…': 'Перевірка облікового запису…',
  'Sony ile giriş yap': 'Увійти в Sony',
  'Ekledim': 'Обліковий запис додано',
  'Eşleştir': 'Створити пару',
  'Xbox’ı bağla': 'Підключити Xbox',
  'TV’yi bağla': 'Підключити телевізор',
  'Çeviriyi başlat': 'Почати переклад',
  'Adım {0} / {1}': 'Крок {0} з {1}',
  'Bu, girişten sonraki sayfanın adresi değil. Beyaz sayfa açıkken adres çubuğundaki bağlantının tamamını kopyala.':
      'Це не адреса сторінки після входу. Коли відкрито білу сторінку, скопіюйте з адресного рядка все посилання.',
  'Google ile giriş yalnız tarayıcıda çalışır.': 'Вхід через Google працює лише в браузері.',
  'Sony’nin sayfasını aç ve ikinci hesabınla giriş yap.':
      'Відкрийте сторінку Sony і ввійдіть із другим обліковим записом.',
  'Giriş bitince beyaz bir sayfa açılır. Adres çubuğundaki bağlantının tamamını kopyala.':
      'Після входу відкриється біла сторінка. Скопіюйте з адресного рядка все посилання.',
  'Uygulamaya dön ve bağlantıyı yapıştır.': 'Поверніться в застосунок і вставте посилання.',
  'Kopyaladığın bağlantı': 'Скопійоване посилання',
  'Yapıştır ve devam et': 'Вставити й продовжити',
  'Sony girişi tamamlanmadı. Tekrar dene.': 'Вхід у Sony не завершено. Спробуйте ще раз.',
  'PS5 bağlantıyı kapatıyor. Büyük olasılıkla telefona bağladığın hesapla oynuyorsun. PS5’te ana hesabına geç; bağladığın zaten ana hesabınsa ikinci bir hesap bağla.':
      'PS5 постійно розриває з’єднання. Імовірно, ви граєте з обліковим записом, підключеним до телефона. Перейдіть на PS5 до основного облікового запису; якщо ви підключили основний, підключіть замість нього другий.',
  'PS5 bağlantıyı kapattı. Oyunu PS5’te ana hesabınla oyna.':
      'PS5 розірвала з’єднання. Грайте на PS5 зі своїм основним обліковим записом.',
  'İkinci bir PSN hesabıyla bağlanır': 'Підключається через другий обліковий запис PSN',
  'Hangi PSN hesabını bağlamalıyım? Bağlantı oynarken neden kopuyor?':
      'Який обліковий запис PSN підключати? Чому з’єднання переривається під час гри?',
  'Telefona ana hesabını değil, ikinci bir PSN hesabı bağla. Hesap ücretsizdir, PS Plus gerekmez. Bu hesabı PS5’e kullanıcı olarak ekle, oyunu ise ana hesabınla oyna. Telefona bağladığın hesapla oynarsan PS5 bağlantıyı kapatır. Yanlış hesabı bağladıysan kurulum rehberinin ilk adımında “Başka hesap bağla”ya dokun.':
      'Підключіть до телефона другий обліковий запис PSN, а не основний. Він безплатний і не потребує PS Plus. Додайте його на PS5 як користувача, але грайте з основним. Якщо грати з обліковим записом, підключеним до телефона, PS5 розірве з’єднання. Якщо ви підключили не той обліковий запис, торкніться «Підключити інший обліковий запис» на першому кроці посібника з налаштування.',
  'Telefon ve PS5 evde aynı ağda olmalı; PS5 kabloyla, telefon Wi-Fi ile bağlanabilir. PS5’i aç ve bağladığın ikinci hesaba geç. Ayarlar › Sistem › Uzaktan Oynama’da Uzaktan Oynama’yı Etkinleştir açık olsun. PS5 bulunmazsa adresini elle yaz: Ayarlar › Ağ › Bağlantı Durumu. Sonra Cihazı Eşleştir’deki yeni 8 haneli kodla tekrar dene.':
      'Телефон і PS5 мають бути в одній домашній мережі; PS5 може бути підключена кабелем, а телефон — через Wi-Fi. Увімкніть PS5 і перейдіть до другого, підключеного облікового запису. У Налаштування › Система › Remote Play має бути ввімкнено «Увімкнути Remote Play». Якщо PS5 не знаходиться, введіть її адресу: Налаштування › Мережа › Стан з’єднання. Потім спробуйте з новим 8-значним кодом із «Підключити пристрій».',
  'TV eşleştirme ekranında LG webOS veya Samsung Tizen seç. LG’de iki yol var: bildirim modu TV’ye uygulama kurmadan, TV’de verdiğin izinle çalışır, altyazının yerini TV belirler. TV uygulamamız (Beta) Android telefondan TV’ye kurulur; altyazının yerini sen seçersin, menüler de çevrilir. İkisi arasında ana sayfadaki TV kartından geçebilirsin. Samsung’da uygulamamız TV’ye Android telefondan ya da bilgisayardan kurulur; sonra TV telefonu kendisi bulur ve telefon uygulamayı TV’de açabilir. Sorun yaşarsan TV modelini ve ekran görüntüsünü destek ekibimize gönder. Philips ve Sony Android TV / Google TV cihazlarında mevcut Android TV seçeneğini kullan.':
      'На екрані створення пари з телевізором виберіть LG webOS або Samsung Tizen. Для LG є два способи: режим сповіщень не потребує застосунку на телевізорі, лише вашого дозволу, а місце субтитрів вибирає телевізор. Наш застосунок для ТВ (Beta) встановлюється з телефона Android; місце субтитрів вибираєте ви, а меню теж перекладаються. Перемикатися можна на картці телевізора на головному екрані. На Samsung наш застосунок встановлюється з телефона Android або комп’ютера; потім телевізор сам знаходить телефон, а телефон може відкрити застосунок на телевізорі. Якщо виникли труднощі, надішліть підтримці модель телевізора й знімок екрана. Для телевізорів Philips і Sony з Android TV / Google TV використовуйте наявний варіант Android TV.',
  'Oyununu seç ve başla': 'Виберіть гру й почніть',
  'Hesabınla giriş yap': 'Увійдіть у свій обліковий запис',
  'Giriş yapıldı': 'Ви ввійшли',
  'Oyun çevirileri ve ücretsiz deneme için gerekli.':
      'Потрібно для перекладів ігор і безплатного пробного періоду.',
  'Örnek dinle': 'Прослухати зразки',
  '{0} dublajdan kısa sahneler': 'Короткі сцени з дубляжу – {0}',
  '{0} sn': '{0} с',
  'Örnek çalınamadı. İnternet bağlantını kontrol edip yeniden dene.':
      'Не вдалося відтворити зразок. Перевірте з’єднання з інтернетом і спробуйте ще раз.',
  'Bildirim modu': 'Режим сповіщень',
  'Kurulum yok, altyazı TV bildirimi olarak çıkar':
      'Без встановлення, субтитри показуються як сповіщення телевізора',
  'TV uygulaması • Beta': 'Застосунок для ТВ • Beta',
  'Altyazı yeri, menü ve ekran yazıları': 'Розташування субтитрів, меню й тексти на екрані',
  'Uygulamamızı bu telefondan LG TV’ne kurarız. Bir kez ücretsiz LG geliştirici hesabı gerekir; yaklaşık 10 dakika sürer.':
      'Ми встановимо наш застосунок на телевізор LG із цього телефона. Ви один раз створите безплатний обліковий запис розробника LG; це займе близько 10 хвилин.',
  'Uygulamamızı TV’de telefondan aç; kendisi bağlanır.':
      'Відкрийте наш застосунок на телевізорі з цього телефона; він підключиться сам.',
  'TV’de aç ve bağlan': 'Відкрити на телевізорі й підключити',
  'Kendisi bağlanmazsa TV’ye bu adresi ve kodu yaz: {0} • {1}':
      'Якщо не підключиться сам, введіть на телевізорі цю адресу й код: {0} • {1}',
  'Yeniden kur ya da başka TV seç': 'Установити знову або вибрати інший телевізор',
  'Oyun uygulamamızın içinde görünür; oynarken TV uygulaması açık kalsın. TV başka girişe geçerse buradan yeniden aç. Yazılar ev ağında şifresiz gider.':
      'Гра показується всередині нашого застосунку; під час гри тримайте його відкритим на телевізорі. Якщо телевізор перемкнеться на інший вхід, відкрийте його знову звідси. Текст передається домашньою мережею незашифрованим.',
  'Bu mod yeni. Olmazsa Bildirim modunu kullan ve “Sorun bildir” ile bize yaz.':
      'Цей режим новий. Якщо він не працює, скористайтеся «Режимом сповіщень» і напишіть нам через «Повідомити про проблему».',
  'TV bulunamadı. TV açık ve aynı Wi-Fi’da mı? Adresini aşağıya elle de yazabilirsin.':
      'Телевізор не знайдено. Чи він увімкнений і в тій самій мережі Wi-Fi? Також можна ввести його адресу нижче.',
  'TV olabilecek birden çok cihaz bulundu. TV’nin adresini seç; TV’de Ayarlar > Ağ bölümünde yazar.':
      'Знайдено кілька пристроїв, які можуть бути вашим телевізором. Виберіть адресу свого; на телевізорі її можна знайти в Налаштування > Мережа.',
  'TV uygulamamız ({0}) TV’de hazır. Şimdi telefonla bağlayalım.':
      'Наш застосунок для ТВ ({0}) готовий на телевізорі. Тепер підключимо його до телефона.',
  'LG TV kurulumu': 'Налаштування телевізора LG',
  'Bilgisayar gerekmez. webOS 4 (2018) ve sonrası LG TV’ler için.':
      'Комп’ютер не потрібен. Для телевізорів LG із webOS 4 (2018) або новішою.',
  'Passphrase': 'Passphrase',
  'TV ekranında yazan 6 karakter': '6 символів з екрана телевізора',
  'LG geliştirici modunu 1000 saatle sınırlar; süre dolarsa uygulama TV’den silinir. TV’ye her bağlandığında bu süreyi kendimiz uzatırız.':
      'LG обмежує режим розробника 1000 годинами; коли вони минуть, застосунок буде видалено з телевізора. Ми продовжуємо цей час під час кожного підключення до телевізора.',
  'webostv.developer.lge.com adresinde ücretsiz LG geliştirici hesabı aç.':
      'Створіть безплатний обліковий запис розробника LG на webostv.developer.lge.com.',
  'TV’de LG Content Store’dan “Developer Mode” uygulamasını kur. Aç, bu hesapla giriş yap ve Dev Mode Status’u aç. TV yeniden başlar.':
      'Установіть на телевізор застосунок «Developer Mode» з LG Content Store. Відкрийте його, увійдіть із цим обліковим записом і ввімкніть Dev Mode Status. Телевізор перезапуститься.',
  'Developer Mode uygulamasını yeniden aç, Key Server’ı aç ve uygulamayı ekranda bırak.':
      'Знову відкрийте застосунок Developer Mode, увімкніть Key Server і залиште застосунок на екрані.',
  'Sol altta yazan 6 karakterli Passphrase’i aşağıya yaz ve Kur’a bas.':
      'Введіть нижче 6-значну Passphrase, показану ліворуч унизу, і торкніться «Установити».',
  'TV’deki 6 karakterli Passphrase’i yaz.': 'Введіть 6-значну Passphrase, показану на телевізорі.',
  'Passphrase doğru değil. TV ekranındakiyle karşılaştır.':
      'Passphrase неправильна. Порівняйте її з тією, що на екрані телевізора.',
  'TV kayıtlı anahtarı artık kabul etmiyor. TV’de Developer Mode uygulamasını aç, Key Server’ı aç ve Passphrase’i yeniden yazarak kur.':
      'Телевізор більше не приймає збережений ключ. Відкрийте на телевізорі застосунок Developer Mode, увімкніть Key Server і повторіть встановлення з Passphrase.',
  'TV’den anahtar alınamadı. Developer Mode uygulamasında Key Server açık olsun ve uygulama ekranda kalsın.':
      'Не вдалося отримати ключ із телевізора. Увімкніть Key Server у застосунку Developer Mode і залиште його на екрані.',
  'TV açık ama geliştirici modu kapalı ya da süresi dolmuş. Developer Mode uygulamasında Dev Mode Status’u aç; TV yeniden başladıktan sonra Key Server’ı açıp tekrar dene.':
      'Телевізор увімкнено, але режим розробника вимкнено або його термін минув. Увімкніть Dev Mode Status у застосунку Developer Mode; після перезапуску телевізора ввімкніть Key Server і спробуйте ще раз.',
  'Geliştirici modu açık ama TV kurulum bağlantısını kabul etmiyor. TV’nin fişini 30 saniye çek, Developer Mode uygulamasını ve Key Server’ı yeniden açıp tekrar dene.':
      'Режим розробника ввімкнено, але телевізор відхиляє з’єднання для встановлення. Від’єднайте телевізор від розетки на 30 секунд, знову відкрийте застосунок Developer Mode і Key Server та спробуйте ще раз.',
  'TV bu adreste yanıt vermiyor. TV açık ve telefonla aynı Wi-Fi’da mı? TV’yi ağda yeniden ara.':
      'Телевізор за цією адресою не відповідає. Чи він увімкнений і в тій самій мережі Wi-Fi, що й телефон? Виконайте пошук телевізора ще раз.',
  'TV’nin tarihi ve saati yanlış olduğu için paketi kabul etmedi. TV’nin tarih ve saatini düzelt, TV’yi yeniden başlat ve tekrar dene.':
      'Телевізор відхилив пакет через неправильні дату й час. Виправте їх, перезапустіть телевізор і спробуйте ще раз.',
  'TV ile önceki işlem hâlâ sürüyor. Birkaç saniye bekleyip tekrar dene.':
      'Попередній крок із телевізором ще триває. Зачекайте кілька секунд і спробуйте ще раз.',
  'LG’de iki yol var. Birini seç; sonra ikisini de kurup istediğin zaman geçiş yapabilirsin.':
      'Для LG є два способи. Виберіть один; пізніше можна налаштувати обидва й перемикатися між ними будь-коли.',
  'En kolayı. TV’ye uygulama kurulmaz; altyazı TV bildirimi olarak çıkar, yerini TV belirler.':
      'Найпростіший. Застосунку на телевізорі немає; субтитри показуються як сповіщення, а їхнє місце вибирає телевізор.',
  'Altyazının yerini sen seçersin, menü ve ekran yazıları da çevrilir. Uygulamamızı bu telefondan TV’ye kurarız, yaklaşık 10 dakika.':
      'Місце субтитрів вибираєте ви, а меню й тексти на екрані теж перекладаються. Ми встановимо наш застосунок на телевізор із цього телефона приблизно за 10 хвилин.',
  'Bu iki mod arasında istediğin zaman geçebilirsin; ana sayfadaki TV kartında da durur.':
      'Між цими двома режимами можна перемикатися будь-коли; перемикач також є на картці телевізора на головному екрані.',
  'TV uygulaması açıldı ama telefona bağlanmadı. Telefon ve TV aynı Wi-Fi’da mı? Tekrar dene.':
      'Застосунок відкрився на телевізорі, але не підключився до телефона. Чи телефон і телевізор в одній мережі Wi-Fi? Спробуйте ще раз.',
  'TV uygulaması': 'Застосунок для ТВ',
  '“Bağlantıyı kullan”a basınca TV bir izin sorar. Kabul edersen, oyunda PS tuşuna bastığında altyazı ekranı kendiliğinden geri gelir.':
      'Після натискання «Використати з’єднання» телевізор попросить дозволу. Якщо його надати, екран субтитрів повертатиметься сам після натискання кнопки PS у грі.',
};
