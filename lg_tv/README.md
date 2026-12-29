# LG TV uygulaması (webOS, Beta)

Telefonun çevirilerini oyunun üstüne çizen LG uygulaması. LG, başka uygulamaların HDMI üstüne çizmesine izin vermez; bu
yüzden konsolun HDMI girişini uygulamanın kendisi gösterir ve altyazı, menü ve ekran yazılarını onun üstüne çizer.
Eski LG yolu (bildirim modu, `lib/services/lg_webos_client.dart`) bundan bağımsızdır ve varsayılandır.

| Dosya | Ne |
|---|---|
| `../samsung_tv/app.js` | Ayar ekranı, telefona bağlanma, HDMI seçimi, kumanda; Samsung ile **aynı dosya**, pakete oradan girer |
| `platform.js` | LG'ye özgü kısım: HDMI görüntüsü, siyah ekrandan kurtulma, ekran koruyucu (CouchSubs, commit `556cb4d`) |
| `../samsung_tv/receiver.js` | Çizim ve protokol; Samsung ile **aynı dosya**, pakete oradan girer |
| `e2e/` | Testlerin sahte LG TV'si |

Telefonla konuşması Samsung alıcısıyla aynıdır (`SamsungTvSession.lg`), fazladan `{"type":"log"}` satırları yollar:
model, HDMI ve bağlantı olayları. Bunlar "Sorun bildir" e-postasında `lg-app: TV: …` diye görünür; altyazı, kod ve
adres içermez.

## Değiştirince

1. Sürümü `appinfo.json` ve `index.html` (`#version`) içinde birlikte artır; telefon TV'deki sürüm eskiyse yenisini kurar.
2. `node --test lg_tv/*.test.cjs` (ilk seferde `lg_tv` içinde `npm install`).
3. `python tool/package_lg_receiver.py` ile `assets/tv/lg-receiver.ipk` yenilenir (LG'nin paketleyicisi gerekir:
   `npm install -g @webos-tools/cli`). `--check` paketin kaynakla aynı olduğuna bakar. `samsung_tv/receiver.js`
   veya `samsung_tv/app.js` değişince de gerekir.

## Kurulum

Telefon, LG'nin Developer Mode'u üzerinden SSH ile kurar (`android/.../lgtv/`, `LgTvAppInstaller.kt`) ve uygulamayı
kendi adresi ve eşleştirme koduyla açar. LG bu modu 1000 saatle sınırlar; telefon TV'yi her açışında (en çok 20 saatte
bir) süreyi baştan başlatır.

## Bilinen sınırlar

- Gerçek LG TV'de henüz denenmedi.
- Konsol TV'yi HDMI girişine geçirirse (CEC) uygulama arkada kalır; telefondan "TV’de aç ve bağlan" ile geri gelir.
- iPhone'dan kurulum yok; orada yalnız bildirim modu var.
