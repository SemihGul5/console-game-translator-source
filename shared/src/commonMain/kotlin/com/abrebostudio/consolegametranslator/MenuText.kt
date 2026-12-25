package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile
import kotlin.math.max
import kotlin.math.min

/**
 * Game menus for "Ekran yazılarını otomatik çevir": the pause menu, the map,
 * settings. Idea from CouchSubs (AGPL; no code taken): a menu is recognised by
 * the interface words it shows (tabs, button legend: MAP, BRIEF, SETTINGS,
 * RECENTER, SET DESTINATION, BACK…); while a menu is up the screen's area
 * reads the whole screen and the user's areas wait. Common interface words get
 * a fixed Turkish ([uiCommandTurkish]) so the same button reads the same in
 * every menu.
 */
object MenuText {
    /** A menu needs this many different interface words in one read. */
    const val MIN_HITS = 2

    /** A menu stays up this long after the last read that showed one. */
    const val HOLD_MILLIS = 2_000L

    /** A label line: a tab, a list entry, a setting's name or value. */
    const val LABEL_WORDS = 4

    /** A menu label off any flat panel (a place name on the map) is dropped unless known. */
    const val MAP_LABEL_WORDS = 3
}

/** English interface words (normalised, see [menuKey]) and their Turkish. */
private val UI_COMMANDS: Map<String, String> = mapOf(
    // Map legend (GTA 6, RDR2 and most open worlds)
    "recenter" to "Ortala",
    "re center" to "Ortala",
    "2d view" to "2B Görünüm",
    "3d view" to "3B Görünüm",
    "add marker" to "İşaret Ekle",
    "remove marker" to "İşareti Kaldır",
    "set destination" to "Hedef Belirle",
    // Short: it stands between its button and an icon on the map.
    "invite jason" to "Jason'ı Çağır",
    "invite lucia" to "Lucia'yı Çağır",
    "remove destination" to "Hedefi Kaldır",
    "set waypoint" to "Hedef Belirle",
    "remove waypoint" to "Hedefi Kaldır",
    "center" to "Ortala",
    "place waypoint" to "Hedef Belirle",
    "sort" to "Sırala",
    "change category" to "Kategori Değiştir",
    "toggle data" to "Verileri Değiştir",
    "set for all" to "Hepsine Uygula",
    "place marker" to "İşaret Koy",
    "legend" to "Simgeler",
    "zoom" to "Yakınlaştır",
    "zoom in" to "Yakınlaştır",
    "zoom out" to "Uzaklaştır",
    "close menu" to "Menüyü Kapat",
    "open menu" to "Menüyü Aç",
    "change tab" to "Sekme Değiştir",
    "navigate" to "Gezin",
    "scroll" to "Kaydır",
    "filter" to "Filtrele",
    "fast travel" to "Hızlı Seyahat",
    // Pause menu tabs
    "map" to "Harita",
    "brief" to "Özet",
    "progress" to "İlerleme",
    "settings" to "Ayarlar",
    "options" to "Seçenekler",
    "inventory" to "Envanter",
    "stats" to "İstatistikler",
    "statistics" to "İstatistikler",
    "journal" to "Günlük",
    "arsenal" to "Cephanelik",
    "collection" to "Koleksiyon",
    "collections" to "Koleksiyonlar",
    "rides" to "Araçlar",
    "quests" to "Görevler",
    "missions" to "Görevler",
    "objectives" to "Hedefler",
    // Mafia III (24 Dec test bench).
    "assets" to "Varlıklar",
    "kill list" to "Hedef Listesi",
    "gallery" to "Galeri",
    "online" to "Çevrimiçi",
    "story" to "Hikâye",
    "skills" to "Yetenekler",
    "equipment" to "Ekipman",
    "crafting" to "Üretim",
    "collectibles" to "Koleksiyonlar",
    "photo mode" to "Fotoğraf Modu",
    "help" to "Yardım",
    "status" to "Durum",
    "system" to "Sistem",
    // Pause menu entries
    "resume" to "Devam Et",
    "resume game" to "Oyuna Devam Et",
    "continue" to "Devam Et",
    "quit" to "Çık",
    "quit game" to "Oyundan Çık",
    "quit to main menu" to "Ana Menüye Dön",
    "main menu" to "Ana Menü",
    "load game" to "Oyun Yükle",
    "save game" to "Oyunu Kaydet",
    "new game" to "Yeni Oyun",
    "restart" to "Yeniden Başlat",
    "restart checkpoint" to "Kontrol Noktasından Başla",
    "retry" to "Yeniden Dene",
    "pause" to "Duraklat",
    "paused" to "Duraklatıldı",
    // Menus of other games (test bench, 22 Dec 2026: Battlefield 1, COD WWII, Cyberpunk 2077, Wolverine, RDR 1 and 2)
    "multiplayer" to "Çok Oyunculu",
    "single player" to "Tek Oyunculu",
    "campaign" to "Senaryo",
    "store" to "Mağaza",
    "home" to "Ana Sayfa",
    "more" to "Daha Fazla",
    "match" to "Maç",
    "lobby" to "Lobi",
    "quickmatch" to "Hızlı Maç",
    "quick match" to "Hızlı Maç",
    "custom games" to "Özel Oyunlar",
    "server browser" to "Sunucu Tarayıcısı",
    "map select" to "Harita Seçimi",
    "character" to "Karakter",
    // Spider-Man's tabs: one letter from the singular.
    "characters" to "Karakterler",
    "weapon" to "Silah",
    "weapons" to "Silahlar",
    "outfit" to "Kıyafet",
    "outfits" to "Kıyafetler",
    "abilities" to "Yetenekler",
    "technique" to "Teknik",
    "techniques" to "Teknikler",
    "upgrade" to "Yükselt",
    "upgrades" to "Yükseltmeler",
    "loadout" to "Teçhizat",
    "cheats" to "Hileler",
    "game" to "Oyun",
    // Settings
    "interface" to "Arayüz",
    "saturation" to "Doygunluk",
    "gamma correction" to "Gama Düzeltmesi",
    "control scheme" to "Kontrol Şeması",
    "vibration mode" to "Titreşim Modu",
    "vibration intensity" to "Titreşim Yoğunluğu",
    "invert look control" to "Bakış Kontrolünü Ters Çevir",
    "look sensitivity" to "Bakış Hassasiyeti",
    "aim sensitivity" to "Nişan Hassasiyeti",
    "hud visibility" to "Gösterge Görünürlüğü",
    "minimap" to "Mini Harita",
    "show map" to "Haritayı Göster",
    "show waypoint" to "Hedef İşaretini Göster",
    "health bar" to "Can Çubuğu",
    "crosshair" to "Nişangâh",
    "colorblind mode" to "Renk Körü Modu",
    "colorblind modes" to "Renk Körü Modları",
    "none" to "Yok",
    "both" to "İkisi de",
    "hold" to "Basılı Tut",
    "toggle" to "Aç/Kapat",
    "controls" to "Kontroller",
    "controller" to "Kumanda",
    "audio" to "Ses",
    "sound" to "Ses",
    "display" to "Ekran",
    "graphics" to "Grafik",
    "video" to "Görüntü",
    "gameplay" to "Oynanış",
    "accessibility" to "Erişilebilirlik",
    "language" to "Dil",
    "subtitles" to "Altyazılar",
    "subtitle size" to "Altyazı Boyutu",
    "brightness" to "Parlaklık",
    "contrast" to "Kontrast",
    "difficulty" to "Zorluk",
    "vibration" to "Titreşim",
    "camera" to "Kamera",
    "sensitivity" to "Hassasiyet",
    "volume" to "Ses Düzeyi",
    "master volume" to "Ana Ses Düzeyi",
    "music" to "Müzik",
    "music volume" to "Müzik Ses Düzeyi",
    "sound effects" to "Ses Efektleri",
    "dialogue" to "Diyalog",
    "dialogue volume" to "Diyalog Ses Düzeyi",
    "radio" to "Radyo",
    "notifications" to "Bildirimler",
    "aim assist" to "Nişan Yardımı",
    "invert look" to "Bakışı Ters Çevir",
    "field of view" to "Görüş Alanı",
    "motion blur" to "Hareket Bulanıklığı",
    "safe zone" to "Güvenli Alan",
    "calibration" to "Ayarlama",
    "key bindings" to "Tuş Atamaları",
    "button layout" to "Tuş Düzeni",
    // Button legend
    "change" to "Değiştir",
    "rotate" to "Döndür",
    "collapse" to "Daralt",
    "collapse all" to "Tümünü Daralt",
    "expand" to "Genişlet",
    "expand all" to "Tümünü Genişlet",
    "show preview" to "Önizlemeyi Göster",
    "previous next section" to "Önceki/Sonraki Bölüm",
    "restore all" to "Tümünü Geri Yükle",
    "restore default" to "Varsayılanı Geri Yükle",
    "switch view" to "Görünümü Değiştir",
    "reset camera" to "Kamerayı Sıfırla",
    // Mafia: The Old Country's shops (24 Dec test bench).
    "switch camera" to "Kamerayı Değiştir",
    "full view" to "Tam Görünüm",
    "purchase" to "Satın Al",
    "customize" to "Özelleştir",
    "free camera" to "Serbest Kamera",
    "track waypoint" to "Hedefi Takip Et",
    "open journal" to "Günlüğü Aç",
    "reminders" to "Hatırlatıcılar",
    "back" to "Geri",
    "select" to "Seç",
    "confirm" to "Onayla",
    "cancel" to "İptal",
    "accept" to "Kabul Et",
    "decline" to "Reddet",
    "answer" to "Cevapla",
    "hang up" to "Kapat",
    "apply" to "Uygula",
    "reset" to "Sıfırla",
    "defaults" to "Varsayılanlar",
    "reset to default" to "Varsayılana Döndür",
    "reset to defaults" to "Varsayılana Döndür",
    "restore defaults" to "Varsayılanları Geri Yükle",
    "exit" to "Çık",
    "close" to "Kapat",
    "details" to "Ayrıntılar",
    "equip" to "Kuşan",
    "unequip" to "Çıkar",
    "discard" to "At",
    "inspect" to "İncele",
    "track" to "Takip Et",
    "untrack" to "Takibi Bırak",
    "skip" to "Atla",
    "next" to "İleri",
    "previous" to "Geri",
    "yes" to "Evet",
    "no" to "Hayır",
    "ok" to "Tamam",
    "on" to "Açık",
    "off" to "Kapalı",
    "low" to "Düşük",
    "medium" to "Orta",
    "high" to "Yüksek",
    "very low" to "Çok Düşük",
    "very high" to "Çok Yüksek",
    "easy" to "Kolay",
    "normal" to "Normal",
    "hard" to "Zor",
    "default" to "Varsayılan",
    "custom" to "Özel",
    // A fence's card on GTA 6's map (22 Dec log: "DROP-OFFS - GOODS" came out as "mallarınızı...") and the statistics' tab.
    "goods" to "Mallar",
    "jewelry" to "Mücevher",
    "wanted & heat" to "Aranma ve Takip",
)

/**
 * Words that alone show nothing about a menu: a line of dialogue or a sign can
 * be just this ("Yes.", "Help!", "OK", "CLOSED", "LOW").
 */
private val WEAK_MENU_WORDS = setOf(
    "invite jason", "invite lucia",
    "yes", "no", "ok", "on", "off", "help", "next", "previous", "continue", "close", "back", "skip", "track",
    "low", "medium", "high", "very low", "very high", "easy", "normal", "hard", "default", "custom",
    "story", "status", "system", "radio", "sound", "music", "video", "camera", "zoom", "pause", "paused",
    "online", "inspect", "discard", "equip", "select", "exit", "quit", "reset", "details", "accept", "cancel",
    // A phone call's buttons are no menu.
    "decline", "answer", "hang up",
    // Signs, prompts and everyday words too.
    "arsenal", "collection", "collections", "rides", "sort", "center",
    "store", "home", "more", "match", "lobby", "character", "characters", "weapon", "weapons", "outfit", "outfits", "technique",
    "upgrade", "upgrades", "game", "interface", "none", "both", "hold", "toggle", "change", "rotate", "expand",
    "collapse", "crosshair", "reminders", "goods", "jewelry", "purchase", "customize", "assets",
)

/** Interface words a sign or a badge in the world shows as well: no proof of a button there ([isButtonWord]). */
private val SIGN_WORDS = setOf("store", "home", "more", "match", "lobby", "weapon", "weapons", "outfit", "outfits", "game", "goods", "jewelry")

/** One letter off these is another everyday word ("chance", "charge"): only an exact read counts. */
private val EXACT_COMMANDS = setOf("change", "rotate", "toggle", "expand", "collapse", "upgrade", "weapon", "outfit", "campaign", "purchase", "customize", "assets",
    "controller",
    // "COLLECTORS" on GTA 6's map is no "collections".
    "collections", "characters")

/** Shoulder buttons read as one token ("L2)/(R2", "L1/R1"). */
private val SHOULDER_PAIR = Regex("^[^\\p{L}\\p{N}]*L[123BTS][^\\p{L}\\p{N}]+R[123BTS][^\\p{L}\\p{N}]*$", RegexOption.IGNORE_CASE)

/** [token] is a pair of shoulder buttons in front of a label ("L2)/(R2 PREVIOUS/NEXT SECTION"). */
fun isShoulderPair(token: String): Boolean = SHOULDER_PAIR.matches(token)

/** A controller glyph as OCR spells it at the end of a legend line ("EXIT O", "RECENTER L3"). */
private val MENU_BUTTON_TOKEN = Regex(
    // "L3", "R3)", "(R3", "3)", "R)", "3": stick buttons as OCR breaks them; "A)" and "(A" a button with half its ring.
    "^([(\\[]?[LR]?[123]?[)\\]]?|LB|RB|LT|RT|LS|RS|[(\\[]?[XOABY][)\\]]?|Δ|△|□|○|◯|✕|⊗|⊙|@|©|®|\\(.{1,2}\\)|\\[.{1,2}\\])$",
    RegexOption.IGNORE_CASE,
)

/** [text] as an interface key: lower case, buttons at either end and punctuation dropped. */
fun menuKey(text: String): String {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
    // Buttons, and what OCR leaves of their ring (")" of "⊗ COLLAPSE").
    fun button(word: String) = MENU_BUTTON_TOKEN.matches(word) || isShoulderPair(word) || word.none(Char::isLetterOrDigit)
    while (words.size > 1 && button(words.first())) words.removeAt(0)
    while (words.size > 1 && button(words.last())) words.removeAt(words.lastIndex)
    return words.joinToString(" ").lowercase()
        .replace(Regex("[^\\p{L}\\p{N}&' ]"), " ")
        .replace(Regex("\\s+"), " ").trim()
}

/**
 * The interface word [text] stands for, also as OCR misspells it on the map legend (29 Nov log: "ADD MARKERO",
 * "SET DESTINATON", "3D VEW", "EXITO", "EADD MARKER"): a button glued to the end ("O") comes off; a long
 * word may differ in one letter (two from 10 letters on). Short words ("Back") must match exactly: "Bank"
 * is no button.
 */
fun uiCommandKey(text: String): String? {
    val key = menuKey(text)
    if (key.isEmpty()) return null
    if (key in UI_COMMANDS) return key
    // A lock before a tab that is not open yet, read as a small letter ("aMAP", Mafia: The Old Country).
    if (GLUED_LOCK.matches(text.trim())) key.drop(1).takeIf { it in UI_COMMANDS }?.let { return it }
    val unglued = key.takeIf { k -> k.substringAfterLast(' ').length >= 4 && (k.endsWith('o') || k.endsWith('0')) }
        ?.takeIf { it !in NOT_GLUED }?.dropLast(1)
    if (unglued != null && unglued in UI_COMMANDS) return unglued
    // The stick's icon behind a map button read as two letters ("2D VIEW SR", GTA 6).
    key.substringBeforeLast(' ').takeIf { it in MAP_COMMANDS && key.length - it.length <= 3 }?.let { return it }
    // The space lost, a road for a letter ("SETDESTINATION", "STOESTINATON").
    key.replace(" ", "").let { joined ->
        MAP_COMMANDS.firstOrNull { known ->
            val whole = known.replace(" ", "")
            ' ' in known && (whole == joined || whole.length >= 12 && joined.length >= 10 && editDistance(whole, joined, 3) <= 3)
        }?.let { return it }
    }
    // Digits read for letters in a game's own lettering ("5TATS", "LONTROL5", RDR 1).
    val folded = key.takeIf { DIGIT_IN_WORD.containsMatchIn(it) }
        ?.map { DIGIT_LETTERS[it] ?: it }?.joinToString("")
    if (folded != null && folded in UI_COMMANDS) return folded
    for (candidate in listOfNotNull(key, unglued, folded)) {
        if (candidate.length < FUZZY_MIN_LENGTH) continue
        val words = candidate.count { it == ' ' }
        val allowed = if (candidate.length >= 10) 2 else 1
        UI_COMMANDS.keys.firstOrNull { known ->
            known.length >= FUZZY_MIN_LENGTH && known !in EXACT_COMMANDS && known.count { it == ' ' } == words &&
                kotlin.math.abs(known.length - candidate.length) <= allowed && editDistance(known, candidate, allowed) <= allowed
        }?.let { return it }
    }
    return null
}

private const val FUZZY_MIN_LENGTH = 6
private val GLUED_LOCK = Regex("""\p{Ll}\p{Lu}{3,}""")
/** Words of their own, no command with a button behind it (a region of Far Cry 6). */
private val NOT_GLUED = setOf("quito")
private val DIGIT_IN_WORD = Regex("\\p{L}{2}[0158]|[0158]\\p{L}{2}")
private val DIGIT_LETTERS = mapOf('0' to 'o', '1' to 'i', '5' to 's', '8' to 'b')

/** Levenshtein distance, stopping once it is over [limit]. */
private fun editDistance(a: String, b: String, limit: Int): Int {
    var previous = IntArray(b.length + 1) { it }
    var current = IntArray(b.length + 1)
    for (i in 1..a.length) {
        current[0] = i
        var best = current[0]
        for (j in 1..b.length) {
            current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            best = minOf(best, current[j])
        }
        if (best > limit) return limit + 1
        val swap = previous; previous = current; current = swap
    }
    return previous[b.length]
}

/** The interface word of a cover: one of the ways its English was read is enough ("3D VIEW R", then "3D VIEW"). */
fun CoverItem.commandKey(): String? = readings().firstNotNullOfOrNull(::uiCommandKey)

/** The ways a cover's English was read so far ([CoverItem.source]). */
fun CoverItem.readings(): List<String> = source?.lines().orEmpty()

/** Whether [text] (a whole line or label) is a known interface word. */
fun isUiCommand(text: String): Boolean = uiCommandKey(text) != null

/** An interface word that no sign or badge in the game world shows. */
fun isButtonWord(text: String): Boolean = uiCommandKey(text)?.let { it !in SIGN_WORDS } == true

/**
 * The fixed Turkish of an interface word, in the English's letter case
 * ("EXIT" -> "ÇIK", "Exit" -> "Çık"), or null.
 */
fun uiCommandTurkish(text: String): String? {
    val turkish = uiCommandKey(text)?.let { UI_COMMANDS[it] } ?: return null
    val letters = text.filter(Char::isLetter)
    val tr = localeForTag("tr")
    return when {
        // One small letter among capitals is OCR's ("SET DESTiNATION").
        letters.length >= 2 && (letters.none(Char::isLowerCase) || letters.count(Char::isUpperCase) * 2 > letters.length && letters.length > 3) -> turkish.uppercaseIn(tr).replace("LUCİA", "LUCIA")
        letters.isNotEmpty() && letters.first().isUpperCase() && letters.drop(1).all(Char::isLowerCase) &&
            ' ' !in text.trim() -> turkish.lowercaseIn(tr).replaceFirstChar { it.uppercaseIn(tr) }
        else -> turkish
    }
}

/**
 * How many different interface words that only menus show stand in a read's
 * [lines]: a line that is one of them, or a tab bar read as one line
 * ("JASON & LUCIA MAP BRIEF PROGRESS") with two or more.
 */
fun menuCommandHits(lines: List<String>): Int {
    val strong = HashSet<String>()
    val weak = HashSet<String>()
    for (line in lines) {
        val key = uiCommandKey(line) ?: menuKey(line)
        if (key.isEmpty()) continue
        if (key in UI_COMMANDS) {
            if (key in WEAK_MENU_WORDS) weak += key else strong += key
            continue
        }
        val words = key.split(' ')
        if (words.size in 2..8 && !isProseLine(line)) {
            val inside = words.filter { it in UI_COMMANDS }
            if (inside.size >= 2) inside.forEach { if (it in WEAK_MENU_WORDS) weak += it else strong += it }
        }
    }
    // Weak words count only once the strong ones already show a menu.
    return if (strong.size >= MenuText.MIN_HITS) strong.size + weak.size else strong.size
}

/**
 * A line of a sentence, no tab bar: "Don't really have any options, No" in a GTA 6 chat holds "options" and "no", and with the
 * phone's SCROLL button it passed for a menu, which stopped the phone's own reads (22 Dec log). Most of a tab bar's
 * words are interface words, and none of its other words starts small.
 */
private fun isProseLine(line: String): Boolean {
    val words = plainWords(line).filter { word -> word.any(Char::isLetter) }
    val known = words.count(::isUiCommand)
    return known * 2 < words.size && words.count { word -> !isUiCommand(word) && word.first(Char::isLetter).isLowerCase() } >= 2
}

/** A tab bar read as one line: three interface words or more, all in capitals, and most of the line's words. */
fun isTabRow(line: String): Boolean {
    if (line.any(Char::isLowerCase) && line.count(Char::isLowerCase) > 1) return false
    val words = plainWords(line).filter { word -> word.count(Char::isLetter) >= 3 }
    val known = words.count { tabWord(it) != null }
    return known >= 3 && known * 2 >= words.size
}

/** The known tab in [word], also behind its icon read as a digit ("9RIDES"), or null. */
fun tabWord(word: String): String? = word.takeIf(::isUiCommand)
    ?: word.takeIf { it.firstOrNull()?.isDigit() == true }?.drop(1)?.takeIf(::isUiCommand)

/** "© 1997, 2020 SQUARE ENIX CO., LTD. All Rights Reserved. …": never translated. */
fun isCopyright(text: String): Boolean = COPYRIGHT_YEAR.containsMatchIn(text) && COPYRIGHT_WORDS.containsMatchIn(text)

private val COPYRIGHT_YEAR = Regex("(19|20)\\d\\d")
private val COPYRIGHT_WORDS = Regex("(?i)©|\\(c\\)|rights reserved")

/** Pure numbers, money, distances and clock times: never translated ("124 ft", "$233", "12:00 pm"). */
fun isMeasureOrTime(text: String): Boolean =
    Regex("(?i)^[\\s$€£¥+\\-−.,:/%#x×0-9]*[0-9][\\s$€£¥+\\-−.,:/%#x×0-9]*(ft|m|km|mi|yd|kg|lb|lbs|am|pm|k|mph|kmh|km/h|hp|%)?\\s*$")
        .matches(text.trim())

/** A waypoint's distance with the arrow behind it read as a letter ("788 m A": 788 m ▲, AC Valhalla). */
fun isWaypointDistance(text: String): Boolean = Regex("(?i)^\\d[\\d.,]*\\s?(m|km|mi|ft)\\s\\S$").matches(text.trim())

/** A label line of a menu: a few words or all capitals; longer lower-case lines form a description. */
fun isMenuLabelLine(text: String): Boolean {
    val words = text.trim().split(Regex("\\s+")).count { word -> word.any(Char::isLetterOrDigit) }
    if (words <= MenuText.LABEL_WORDS) return true
    val letters = text.filter(Char::isLetter)
    return letters.isNotEmpty() && letters.none(Char::isLowerCase) && !Regex("[.!?]\\s*$").containsMatchIn(text)
}

/**
 * Which of a screen read's lines belong to a description (a mission card's or
 * a place card's text), across ML Kit blocks: the recognizer often returns
 * each line of a paragraph as a block of its own, and the lines were then
 * translated one by one ("Donnie will pay for any narcotics," / "jewelry and
 * marked bills dropped off" / "at his trailer."). A long lower-case line is a
 * description line; a short one ("at his trailer.", "wear.") right under a
 * description line, starting at the same left edge, continues it.
 */
fun descriptionLines(lines: List<Pair<String, CoverBox>>, startsItem: BooleanArray? = null, menu: Boolean = true): BooleanArray {
    val description = BooleanArray(lines.size) { !isMenuLabelLine(lines[it].first) }
    // A short first line that the next one carries on in lower case ("Nautical-themed souvenir" / "store selling…").
    // From the bottom up: so does a line with a comma or a full stop in it above such a one ("Dinners at Effluvia, Vice" /
    // "Beach. Rooftop bar. Got" / "quite the ambiance…", a message on GTA 6's phone).
    val carried = BooleanArray(lines.size)
    for (index in lines.indices.sortedByDescending { lines[it].second.top }) {
        val (text, box) = lines[index]
        if (description[index] || text.none(Char::isLowerCase) || TEXT_END.containsMatchIn(text)) continue
        val inner = hasInnerWord(text)
        val right = columnRight(lines, index)
        // The next line's first word had no room here: one text, whatever it starts with ("Poolside bar at the Beach Rose" /
        // "Apartments serving beer,"; "Vice City throwback, Malibu" / "Club and all."). Not a heading, which ends early.
        description[index] = lines.indices.any { other ->
            val (next, below) = lines[other]
            other != index && next.any(Char::isLowerCase) && isNextLine(box, below) && wrapped(box, next, below, right, menu) &&
                (if (description[other]) inner || next.trimStart().first().isLowerCase() || box.right < right - below.height * 0.1f
                    else inner && TEXT_END.containsMatchIn(next))
        }
        // "Burned Man" is a name or a heading, whatever follows it.
        if (description[index] || !inner) continue
        carried[index] = lines.indices.any { other ->
            val (next, below) = lines[other]
            (next.trimStart().firstOrNull()?.isLowerCase() == true && next.trim().count { it == ' ' } >= 2 ||
                carried[other] && INNER_STOP.containsMatchIn(text)) &&
                below.top - box.bottom in 0f..box.height * SENTENCE_GAP_LINES &&
                kotlin.math.abs(below.left - box.left) <= box.height * 0.5f && below.height in box.height * 0.7f..box.height * 1.4f }
        description[index] = carried[index]
    }
    val order = lines.indices.sortedBy { lines[it].second.top }
    var changed = true
    while (changed) {
        changed = false
        for (index in order) {
            if (description[index]) continue
            // A line under its own icon ("ⓧ Use item") starts an item: it continues no text above it.
            if (startsItem?.get(index) == true) continue
            val (text, box) = lines[index]
            // A sentence's last word may be a number or a name in capitals ("…Top Hooker" / "2016.").
            val lastWord = LAST_WORD.matches(text.trim())
            if (text.none(Char::isLowerCase) && !lastWord && text.trim().contains(' ')) continue
            val right = columnRight(lines, index)
            val above = order.any { other ->
                if (!description[other] || other == index) return@any false
                val previous = lines[other].second
                val line = previous.height
                val gap = box.top - previous.bottom
                val broken = !TEXT_END.containsMatchIn(lines[other].first) && isNextLine(previous, box) && wrapped(previous, text, box, right, menu) &&
                    // Two titles of a list ("The Stagger Effect Pt. 1" / "Report 04", FF7 Remake).
                    (hasInnerWord(lines[other].first) || hasInnerWord(text) || TEXT_END.containsMatchIn(text))
                val goesOn = goesOn(lines[other].first, text) || broken
                val lastWord = lastWord || broken && text.none { it in " !?" } && lines[other].first.trim().substringAfterLast(' ') in OPEN_WORDS
                if (!lastWord && text.none(Char::isLowerCase)) return@any false
                (text.any(Char::isLowerCase) || broken) && (gap >= -line * 0.3f && gap <= line * (if (goesOn) SENTENCE_GAP_LINES else DESCRIPTION_GAP_LINES) &&
                    box.overlapsHorizontally(previous) && sameEdgeOrAxis(previous, box, line) &&
                    (box.height in previous.height * 0.7f..previous.height * 1.4f ||
                        // A sentence that goes on, however low its letters ("news.") or high OCR's box.
                        goesOn && box.height in previous.height * 0.45f..previous.height * 1.7f)) ||
                    // The rest of a row after a button icon ("press ⓡ to stomp on their face.").
                    (text.trimStart().firstOrNull()?.isLowerCase() == true && endsWithButtonVerb(lines[other].first) &&
                        continuesRow(previous, box))
            }
            if (above) {
                description[index] = true
                changed = true
            }
        }
    }
    return description
}

private val INNER_STOP = Regex("""\p{L}[.!?,] """)
private val TEXT_END = Regex("[.!?…:]\\s*$")

/** A word in lower case after the first, or a comma at the end: not a title. */
private fun hasInnerWord(text: String): Boolean =
    text.trim().split(' ').drop(1).any { it.firstOrNull()?.isLowerCase() == true } || text.trim().endsWith(',')

/** "…a freefall from 40 feet" / "20 times." */
private val COUNT_GOES_ON = Regex("""^\s*\d+ \p{Ll}{3}""")

/** [next] carries on the sentence of [text]: it starts in lower case, or [text] ends in a word that wants more ("…accessories and"). */
private fun goesOn(text: String, next: String): Boolean = !TEXT_END.containsMatchIn(text) &&
    (next.trimStart().firstOrNull()?.isLowerCase() == true || COUNT_GOES_ON.containsMatchIn(next) || text.trim().substringAfterLast(' ') in OPEN_WORDS)

/** [box] is the row right under [above] at the same left edge, however high its letters are ("Summer wear." has none that hang). */
private fun isNextLine(above: CoverBox, box: CoverBox): Boolean {
    val line = maxOf(above.height, box.height)
    return box.top - above.bottom in -line * 0.3f..line * SENTENCE_GAP_LINES && kotlin.math.abs(box.left - above.left) <= line * 0.5f &&
        box.height in above.height * 0.5f..above.height * 2f
}

/**
 * The first word of the line [next] ([box]) had no room left at the end of [above] in a column that reaches to [right]: the
 * game broke the line there, so both are one text. A heading or a fact on its own row ends early. Outside a [menu] a wider
 * line has to show where the column ends: two speakers' subtitles stand under each other too.
 */
private fun wrapped(above: CoverBox, next: String, box: CoverBox, right: Float, menu: Boolean): Boolean {
    val text = next.trim()
    // Nor is a lone word without a full stop its rest: a label ("Suit").
    if (!menu && (right < above.right + box.height * 0.1f || !text.contains(' ') && !TEXT_END.containsMatchIn(text))) return false
    return above.right + box.width * (text.substringBefore(' ').length + 1) / text.length >= right
}

/** Where the text column of line [index] ends: its widest line with the same left edge (a card's title in capitals does not count). */
private fun columnRight(lines: List<Pair<String, CoverBox>>, index: Int): Float {
    val box = lines[index].second
    return lines.filter { (text, other) -> text.any(Char::isLowerCase) && kotlin.math.abs(other.left - box.left) <= box.height * 0.5f &&
        kotlin.math.abs(other.top - box.top) <= box.height * COLUMN_REACH_LINES && other.height in box.height * 0.5f..box.height * 2f }
        .maxOfOrNull { it.second.right } ?: box.right
}

/** A line's letters stand on this height: OCR's box reaches below it only under a "g" or a comma. */
private fun baseline(line: Pair<String, CoverBox>): Float =
    line.second.bottom - if (line.first.any { it in "gjpqy,;()$" }) line.second.height * HANGING_SHARE else 0f

/** Line [index] is as far below [group]'s last line as that group's lines are apart: the same paragraph. */
private fun samePitch(lines: List<Pair<String, CoverBox>>, group: List<Int>, index: Int): Boolean {
    if (group.size < 2) return false
    val own = group.zipWithNext { a, b -> baseline(lines[b]) - baseline(lines[a]) }.sorted()[(group.size - 1) / 2]
    return isNextLine(lines[group.last()].second, lines[index].second) &&
        kotlin.math.abs(baseline(lines[index]) - baseline(lines[group.last()]) - own) <= own * SAME_PITCH
}

private const val COLUMN_REACH_LINES = 14f
private const val HANGING_SHARE = 0.2f
private const val SAME_PITCH = 0.1f
private const val FACT_PITCH = 1.12f
/** The gaps of one text differ this much at most: a row of low letters under one without any that hang. */
private const val WRAPPED_GAP_LINES = 0.5f
private val LAST_WORD = Regex("""[^\s.!?]{1,14}\.""")

// Not "her", "in" or "to": a sentence can end in them ("…and look at her").
private val OPEN_WORDS = setOf("and", "or", "the", "a", "an", "of", "for", "with", "from", "your", "their")

/**
 * A paragraph's next line starts at its left edge, or, in centred text (AC Valhalla's codex), stands on its
 * middle ("off violence and intimidation." under a wider line).
 */
private fun sameEdgeOrAxis(previous: CoverBox, box: CoverBox, line: Float) =
    kotlin.math.abs(box.left - previous.left) <= line * DESCRIPTION_LEFT_LINES ||
        (kotlin.math.abs(box.centerX - previous.centerX) <= line * CENTRED_AXIS_LINES &&
            box.left >= previous.left - line * CENTRED_AXIS_LINES && box.right <= previous.right + line * CENTRED_AXIS_LINES)

/**
 * How much wider than its paragraph's own line gaps a gap may be, in line heights: past it a new paragraph starts.
 * COD WWII's equipment card has a half-empty line between its facts ("…a burst of flying shrapnel." / "6 Meter
 * Blast Radius" / "Hold R1 to cook grenade"); they were run together into one sentence.
 */
private const val PARAGRAPH_GAP_LINES = 0.35f

/** Centred lines of one paragraph share their middle to within this much (the codex's: 4 px at 1080p). */
private const val CENTRED_AXIS_LINES = 0.35f

/** A paragraph's next line starts at most this far below the last, in line heights. */
private const val DESCRIPTION_GAP_LINES = 0.9f
/** …or this far when the sentence goes on (LEROY'S card on GTA 6's map). */
private const val SENTENCE_GAP_LINES = 1.3f

/** …and this close to its left edge. */
private const val DESCRIPTION_LEFT_LINES = 1.5f

/** Last (or first) words of a place on the map ("Gambit Bay", "Key Lento", "Sunbelt Hwy"). */
private val PLACE_WORDS = setOf(
    // "sland": the I lost beside the n before it ("Catalan sland", GTA 6).
    "bay", "key", "keys", "island", "islands", "sland", "beach", "harbor", "harbour", "lake", "river", "creek", "cove",
    "reef", "springs", "heights", "hills", "park", "marina", "inlet", "lagoon", "glades", "everglades", "shore",
    "shores", "point", "port", "pier", "canal", "swamp", "bayou", "hwy", "highway", "fwy", "freeway",
    "dr", "drive", "st", "street", "ave", "avenue", "rd", "road", "blvd", "boulevard", "ln", "lane", "pkwy", "parkway",
    // 29 Nov second log: "Pelican Valley Outpost", "MARIANA COUNTY", "HAMLET BACKYARD", "SUNRISE RV PARK".
    "valley", "outpost", "county", "district", "village", "town", "city", "station", "ranch", "farm", "plaza",
    "square", "docks", "dock", "airport", "airfield", "airstrip", "camp", "campground", "yard", "backyard", "woods",
    "forest", "trail", "canyon", "ridge", "cliffs", "falls", "gardens", "estates", "terrace", "court", "marsh",
    "preserve", "sanctuary", "landing", "bridge", "junction", "lodge", "mansion", "motel", "trailer", "lighthouse",
    // Businesses on the map ("Griffin Shooting Range", "Farm Fix Meth Lab").
    "range", "lab", "laboratory", "shop", "store", "bar", "club", "diner", "hotel", "garage", "gym", "salon",
    "market", "mart", "arena", "stadium", "mall", "warehouse", "factory", "plant", "yard", "depot", "terminal",
)

/** First words of a place ("Lake Leonida", "Port Gellhorn", "Key Lento"). */
private val PLACE_FIRST_WORDS = setOf("lake", "port", "key", "mount", "mt", "fort", "cape", "isla", "san", "santa")

/** A place card's or shop's kind ("LEROY'S SOUVENIRS", "PAY 'N' SPRAY", "SUNSHINE MOTEL"). */
private val BUSINESS_WORDS = setOf(
    "shop", "store", "souvenirs", "garage", "bar", "diner", "motel", "hotel", "club", "pawn", "jewelry", "spray",
    "salon", "barber", "tattoo", "gym", "market", "mart", "liquor", "pharmacy", "clinic", "bank", "cafe", "grill",
    "restaurant", "lounge", "dealership", "autos", "customs", "marina", "whale",
)

/** "HIT RICHARDSON JEWELRY"; but "HIT 'N' RUN VC" is a name. */
private fun startsWithVerb(words: List<String>) = words.first().trimEnd('.') in TITLE_VERBS && words.getOrNull(1) !in setOf("'n'", "’n’")
private fun isPhrase(words: List<String>) = words.drop(1).zipWithNext().any { (a, b) -> b == "the" && a in setOf("by", "at", "in", "on", "to", "from", "with", "under") }

/** Verbs a mission title starts with ("MEET BRIAN", "HELP KIRK FIND MR. MANGROVE"): no place. */
private val TITLE_VERBS = setOf(
    "hit", "meet", "help", "find", "get", "go", "steal", "rob", "follow", "kill", "deliver", "bring", "take", "earn",
    "sell", "buy", "collect", "visit", "drive", "escape", "lose", "chase", "save", "rescue", "track", "hunt",
    "return", "reach", "head", "enter", "leave", "defend", "protect", "search", "explore", "investigate",
    "meditate", "pawn", "use", "clear", "board", "fly", "swim", "ride", "park", "wait",
)

private fun plainWords(text: String) = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/**
 * A place name on the map ("Gambit Bay", "Key Lento", "Sunbelt Hwy", a faint piece "on Key"): two or three
 * words of letters, not all capitals, a place word first or last. Never translated (the engine turned
 * "Key Lento" into "Anahtar lento", "Maroon Key" into "Bordo anahtarı"). Idea also used by CouchSubs; our
 * own pixel test (a light, uneven map behind the label) runs beside it.
 */
fun isPlaceName(text: String): Boolean {
    // A list icon read as a letter or two in front ("O Pelican Valley Outpost") is no part of the name.
    val all = plainWords(text)
    val words = if (all.size >= 3 && all.first().length <= 2) all.drop(1) else all
    // The end of a card's sentence ("on Waxman Island.").
    if (text.trim().let { it.endsWith('.') && it.first().isLowerCase() }) return false
    // "Go to Waxman Island" is what to do.
    if (words !== all && all.first().equals("go", ignoreCase = true)) return false
    if (all.size >= 3 && all.first().lowercase() in PLACE_TASK_VERBS) return false
    if (words.size !in 2..4 || isUiCommand(text)) return false
    // "NW 4th Ave" is a street too.
    if (!words.all { word -> word.any(Char::isLetter) && word.all { it.isLetter() || it in "'’-." } || STREET_NUMBER.matches(word) }) return false
    if (!words.drop(1).all { it.first().isUpperCase() || it.lowercase() == "sland" || STREET_NUMBER.matches(it) }) return false
    val first = words.first().trimEnd('.').lowercase()
    val last = words.last().trimEnd('.').lowercase()
    // All capitals is a place card's title ("SUNRISE RV PARK"); never a mission ("MEET BRIAN").
    val letters = words.joinToString("").filter(Char::isLetter)
    if (letters.none(Char::isLowerCase) && words.map { it.lowercase() }.let { startsWithVerb(it) || isPhrase(it) }) return false
    // A settings page's keys ("Key Config", Sekiro) are no island's.
    if (first == "key" && last in KEY_SETTINGS) return false
    // What a character spends ("1 Technique Point", Wolverine) is no place.
    if (last == "point" && first in GAME_POINTS) return false
    return last in PLACE_WORDS || first in PLACE_FIRST_WORDS
}

/** "Explore Waxman Island", "Visit the…": what to do there. None of them starts a place's name. */
val PLACE_TASK_VERBS = setOf("explore", "visit", "leave", "reach", "find", "enter", "search", "travel", "go", "drive", "escape", "return",
    "rob", "steal", "meet", "follow", "help", "get", "buy", "sell")

private val STREET_NUMBER = Regex("(?i)\\d{1,3}(st|nd|rd|th)")

private val KEY_SETTINGS = setOf("config", "configuration", "bindings", "binding", "settings", "options", "layout", "mapping", "assignment",
    "items", "item")

/**
 * The place names among [lines] (text and box, both axes in one unit) that are entries of a list whose other entries are
 * none by [isPlaceName] ("Sunken Valley" between "Ashina Castle" and "Ashina Depths", Sekiro's travel page): translated
 * like the rest of the list. On a map page names stay as they are.
 */
fun listedPlaces(lines: List<Pair<String, CoverBox>>): Set<Int> {
    val named = lines.indices.filter { isPlaceName(lines[it].first) }
    if (named.isEmpty() || isMapPage(lines)) return emptySet()
    return named.filterTo(HashSet()) { index ->
        val box = lines[index].second
        lines.indices.count { other ->
            val it = lines[other].second
            val high = maxOf(it.height, box.height)
            other !in named && high <= minOf(it.height, box.height) * LIST_SIZE_RATIO &&
                kotlin.math.abs(it.centerY - box.centerY) > high && (kotlin.math.abs(it.left - box.left) <= high * LIST_EDGE_LINES ||
                kotlin.math.abs(it.centerX - box.centerX) <= high * LIST_EDGE_LINES)
        } >= LIST_NEIGHBOURS
    }
}

private const val LIST_SIZE_RATIO = 1.8f
private const val LIST_EDGE_LINES = 0.4f
/** This many other entries at one edge make a list. */
private const val LIST_NEIGHBOURS = 3

/** What the buttons of a map's legend say; no other screen has them. */
private val MAP_COMMANDS = setOf("recenter", "add marker", "remove marker", "set destination", "2d view", "3d view",
    "set waypoint", "place waypoint")

/** The page is the game's map: its button legend is read. */
fun isMapPage(lines: List<Pair<String, CoverBox>>): Boolean = lines.any { (text, _) -> isMapCommand(text) }

/** A button of the map's legend, "Close menu" and "Exit" under it too. */
fun isMapButton(text: String): Boolean = uiCommandKey(text)?.let { it in MAP_COMMANDS || it == "close menu" || it == "exit" } == true

fun isMapCommand(text: String): Boolean = uiCommandKey(text) in MAP_COMMANDS

/**
 * The lines of a map page that are names written on the map itself ("Ocean", "Hamlet", "Leonida", the cut
 * "…srivers"), as indices of [lines]. No list of names: the map writes them in lower case letters and each
 * stands alone, while the interface is in capitals and a card's or a list's text has other text right above
 * or below it. The ground says nothing here: the sea and the parts not explored yet are as even as a panel.
 */
fun mapLabels(lines: List<Pair<String, CoverBox>>): Set<Int> {
    if (!isMapPage(lines)) return emptySet()
    return taggedMapNames(lines) + lines.indices.filterTo(HashSet()) { index ->
        val (text, box) = lines[index]
        isMapWriting(text) && lines.indices.none { other ->
            other != index && !isMeasureOrTime(lines[other].first) && lines[other].second.let {
                val height = maxOf(box.height, it.height)
                val gap = maxOf(it.top - box.bottom, box.top - it.bottom)
                val overlaps = minOf(it.right, box.right) > maxOf(it.left, box.left)
                val sameColumn = kotlin.math.abs(it.left - box.left) <= height * COLUMN_LINES
                (overlaps && gap <= height * CARD_GAP_LINES) || (sameColumn && gap <= height * LIST_GAP_LINES)
            }
        } && !inList(lines, index)
    }
}

/**
 * Whether line [index] stands alone on a page whose tab bar has the map: no other text near it nor at its left edge,
 * and it is neither a tab nor a button of the legend. With an uneven picture behind it, it is the name of a town
 * ("SAN CELESTE", read "SANNCELESTE", Mafia: The Old Country), on a map without the buttons [isMapPage] knows.
 */
fun standsAloneOnMapTab(lines: List<Pair<String, CoverBox>>, index: Int): Boolean {
    val (text, box) = lines[index]
    if (box.top <= TAB_ROW || box.bottom >= MAP_LEGEND_ROW || isUiCommand(text)) return false
    if (lines.none { (tab, at) -> at.bottom <= TAB_ROW && plainWords(tab).any { uiCommandKey(it) == "map" } }) return false
    return lines.indices.none { other ->
        val at = lines[other].second
        val height = maxOf(box.height, at.height)
        other != index && (kotlin.math.abs(at.left - box.left) <= height * COLUMN_LINES ||
            maxOf(at.top - box.bottom, box.top - at.bottom) <= height * LIST_GAP_LINES &&
            maxOf(at.left - box.right, box.left - at.right) <= height * LIST_GAP_LINES)
    }
}

/** A page's buttons stand below this. */
private const val MAP_LEGEND_ROW = 0.88f

/** Line [index] starts exactly where several others do: an entry of the list at the map's left ("Visit Andy's New House", GTA 6). */
private fun inList(lines: List<Pair<String, CoverBox>>, index: Int): Boolean {
    val box = lines[index].second
    return lines.indices.count { other -> other != index && lines[other].first.any(Char::isLowerCase) &&
        kotlin.math.abs(lines[other].second.left - box.left) <= box.height * LIST_SAME_EDGE } >= LIST_MIN_OTHERS
}

private const val LIST_SAME_EDGE = 0.2f
private const val LIST_MIN_OTHERS = 3

/**
 * Regions written in capitals with their level right under them, on the same middle ("VENCEJO" over "RANK 4", Far Cry 6):
 * the name and its tag. A card's title starts at the left edge of the text under it instead. One cut at the frame's
 * side ("…RÍA") counts too once the page shows such names.
 */
private fun taggedMapNames(lines: List<Pair<String, CoverBox>>): Set<Int> {
    fun name(index: Int): Boolean {
        val (text, box) = lines[index]
        val words = plainWords(text)
        return box.top > TAB_ROW && words.size in 1..3 && !isUiCommand(text) && text.count(Char::isLetter) >= 2 &&
            text.none(Char::isLowerCase) && words.all { word -> word.all { it.isLetter() || it in "'’-" } }
    }
    val found = HashSet<Int>()
    for (index in lines.indices) {
        if (!name(index)) continue
        val box = lines[index].second
        val tag = lines.indices.firstOrNull { other ->
            val (text, below) = lines[other]
            val words = plainWords(text)
            words.size == 2 && words[0].all(Char::isUpperCase) && words[1].all(Char::isDigit) &&
                below.top - box.bottom in -box.height * 0.3f..box.height * CARD_GAP_LINES &&
                kotlin.math.abs(below.centerX - box.centerX) <= box.height * TAG_MIDDLE_LINES &&
                below.left - box.left > box.height * TAG_INSIDE_LINES
        } ?: continue
        found += index
        found += tag
    }
    if (found.isNotEmpty()) lines.indices.filterTo(found) { name(it) && lines[it].second.left <= CUT_AT_SIDE }
    return found
}

/** A page's tabs stand above this; a name starting this near the frame's side is cut there (shares of its height). */
private const val TAB_ROW = 0.1f
private const val CUT_AT_SIDE = 0.02f
private const val TAG_MIDDLE_LINES = 0.4f
/** …and starts this much right of it at least. */
private const val TAG_INSIDE_LINES = 0.1f

/** One to four words of letters, not in capitals, no interface word and no sentence ("treasure."). */
private fun isMapWriting(text: String): Boolean {
    val words = plainWords(text)
    if (words.size !in 1..4 || isUiCommand(text) || text.none(Char::isLowerCase)) return false
    // A button read in front of its label ("C Center").
    if (withoutListIcon(text)?.let(::isUiCommand) == true) return false
    if (!words.all { word -> word.any(Char::isLetter) && word.all { it.isLetter() || it in "'’-" } }) return false
    // Only a name's first word may be cut at the screen's edge.
    return words.drop(1).all { it.first().isUpperCase() }
}

/** Text of one card: this many line heights apart at most… */
private const val CARD_GAP_LINES = 1.5f
/** …entries of one list, which share their left edge ([COLUMN_LINES]). */
private const val LIST_GAP_LINES = 2.5f
private const val COLUMN_LINES = 0.75f

private val GAME_POINTS = setOf("skill", "technique", "ability", "upgrade", "talent", "attribute", "perk", "experience")

/**
 * A place card's title, a shop's name ("LEROY'S", "THE WONDER WHALE", "PAY 'N' SPRAY - PORT GELLHORN"): all
 * capitals, not a mission title (no verb first), with a possessive, "&", "'N'", " - " or a business word.
 * Never translated (as CouchSubs does): the engine translates names word by word.
 */
fun isPlaceTitle(text: String): Boolean {
    val letters = text.filter(Char::isLetter)
    if (letters.length < 3 || letters.any(Char::isLowerCase)) return false
    val words = plainWords(text).map { it.lowercase() }
    // "HIT 'N' RUN VC - LA PERLE"
    val longest = if (words.any { it == "'n'" || it == "’n’" }) 8 else 6
    if (words.isEmpty() || words.size > longest || startsWithVerb(words)) return false
    // "DOWN BY THE DOCKS" is a mission's title.
    if (isPhrase(words)) return false
    // A heading over a list of missions ("THE CARTEL HEIST", "RANDY'S WISH LIST", GTA 6's map).
    if (words.last() in TASK_NOUNS) return false
    if (words.any { it == "-" || it == "–" || it == "&" || it == "'n'" || it == "’n’" }) return true
    if (words.any { it.endsWith("'s") || it.endsWith("’s") }) return true
    // An interface word alone is a menu's tab ("STORE", COD WWII).
    return (words.last() in BUSINESS_WORDS && !(words.size == 1 && isUiCommand(text))) || (words.first() == "the" && words.size in 2..4)
}

private val TASK_NOUNS = setOf("heist", "heists", "list", "job", "jobs", "plan", "score", "robbery", "car")

/** Names only ("JASON & LUCIA", "Bonnie & Clyde"): never translated. */
fun isNamePair(text: String): Boolean {
    val parts = text.trim().split(Regex("\\s+&\\s+"))
    if (parts.size < 2) return false
    return parts.all { part ->
        val words = plainWords(part)
        words.size in 1..2 && words.all { word -> word.count(Char::isLetter) >= 2 && word.all { it.isLetter() || it in "'’-." } &&
            word.first().isUpperCase() }
    }
}

/**
 * A menu list entry read with its icon as a letter or two in front ("P Donnie's Trailer", "KA Help Kirk
 * Find Mr. Mangrove", "a Brian's Lockup", "6 Meet Brian"): the entry without it, or null when nothing
 * stands in front. The caller keeps it only when the rest is a known line.
 */
fun withoutListIcon(text: String): String? {
    val words = plainWords(text)
    if (words.size < 2) return null
    val first = words.first()
    val next = words[1]
    if (first.length > 2 || !next.first().isUpperCase()) return null
    return words.drop(1).joinToString(" ")
}

/**
 * A screen read's description lines as paragraphs: indices, each paragraph top to bottom. A line joins the
 * paragraph whose last line stands right above it (same left edge, a line's gap at most); lines of other
 * places on screen between them (a list entry at the left) no longer cut a card's text apart.
 */
fun paragraphs(lines: List<Pair<String, CoverBox>>, startsItem: BooleanArray? = null, menu: Boolean = true): List<List<Int>> {
    val groups = ArrayList<MutableList<Int>>()
    // The narrowest line gap of a group; of a group of one line, the one of a text above it with the same left edge.
    fun gapOf(group: List<Int>): Float? {
        fun own(of: List<Int>) = of.zipWithNext { a, b -> lines[b].second.top - lines[a].second.bottom }.minOrNull()
        val first = lines[group.first()].second
        return own(group) ?: groups.asReversed().firstOrNull { other ->
            other !== group && other.size > 1 && lines[other.first()].second.let {
                kotlin.math.abs(it.left - first.left) <= first.height * DESCRIPTION_LEFT_LINES &&
                    first.height in it.height * 0.7f..it.height * 1.4f }
        }?.let(::own)
    }
    for (index in lines.indices.sortedBy { lines[it].second.top }) {
        val box = lines[index].second
        // A line under its own icon starts a paragraph of its own (ScreenLegend, withoutLeadingIcon).
        val group = if (startsItem?.get(index) == true) null else groups.asReversed().filter { group ->
            val previous = lines[group.last()].second
            val line = previous.height
            val gap = box.top - previous.bottom
            val usual = gapOf(group)
            val goesOn = goesOn(lines[group.last()].first, lines[index].first) || !TEXT_END.containsMatchIn(lines[group.last()].first) &&
                (usual == null || gap <= max(usual, 0f) + line * WRAPPED_GAP_LINES) && isNextLine(previous, box) && wrapped(previous, lines[index].first, box, columnRight(lines, index), menu) || samePitch(lines, group, index)
            gap >= -line * 0.3f && gap <= line * (if (goesOn) SENTENCE_GAP_LINES else DESCRIPTION_GAP_LINES) && box.overlapsHorizontally(previous) &&
                sameEdgeOrAxis(previous, box, line) && run {
                    // A line that goes on in lower case is the same sentence, however its letters set the gap.
                    usual == null || goesOn || lines[index].first.trim().firstOrNull()?.isLowerCase() == true || gap <= max(usual, 0f) + line * PARAGRAPH_GAP_LINES }
        // Of two texts that overlap side by side the one this line is set under.
        }.minByOrNull { group ->
            val above = lines[group.last()].second
            minOf(kotlin.math.abs(above.left - box.left), kotlin.math.abs(above.centerX - box.centerX))
        }
        if (group != null) group += index else groups += mutableListOf(index)
    }
    // A fact over a card's text stands a little farther from it than its lines from each other ("$14,890 - Collectibles to
    // sell" over "Pawn shop that buys…", GTA 6).
    for (group in groups.toList()) {
        if (group.size < 3 || TEXT_END.containsMatchIn(lines[group[0]].first) || goesOn(lines[group[0]].first, lines[group[1]].first)) continue
        val pitches = group.zipWithNext { a, b -> baseline(lines[b]) - baseline(lines[a]) }
        val usual = pitches.drop(1).sorted()[(pitches.size - 1) / 2]
        if (pitches[0] <= usual * FACT_PITCH) continue
        groups.add(groups.indexOf(group), mutableListOf(group.removeAt(0)))
    }
    // The rest of a row after a button icon ("press ⓡ" / "to stomp on their face.") joins the paragraph the
    // button's verb is in, which is then read row by row, left to right.
    var merged = true
    while (merged) {
        merged = false
        for (rest in groups) {
            val first = rest.minByOrNull { lines[it].second.top } ?: continue
            val (text, box) = lines[first]
            if (text.trimStart().firstOrNull()?.isLowerCase() != true) continue
            val host = groups.firstOrNull { group ->
                group !== rest && group.any { member -> endsWithButtonVerb(lines[member].first) && continuesRow(lines[member].second, box) }
            } ?: continue
            host += rest
            groups.remove(rest)
            val ordered = readingOrder(host.map { lines[it].second }).map { host[it] }
            host.clear(); host += ordered
            merged = true
            break
        }
    }
    return groups
}

/**
 * [box] carries on the row of [previous] after a button icon OCR left out ("press ⓡ to stomp on their face.",
 * AC Valhalla's skill card): on the same row, right of it, at most [ROW_ICON_GAP_LINES] line heights away. The
 * callers also want [previous] to end with a button's verb and [box] to start in lower case: text side by side
 * on one row is otherwise two things.
 */
private fun continuesRow(previous: CoverBox, box: CoverBox): Boolean {
    val overlap = minOf(previous.bottom, box.bottom) - maxOf(previous.top, box.top)
    val gap = box.left - previous.right
    return overlap >= minOf(previous.height, box.height) * 0.5f && gap >= -previous.height * 0.2f &&
        gap <= previous.height * ROW_ICON_GAP_LINES
}

/** [boxes]' indices in reading order: rows top to bottom (a line whose middle is in a row's band joins it), left to right. */
private fun readingOrder(boxes: List<CoverBox>): List<Int> {
    val rows = ArrayList<MutableList<Int>>()
    for (index in boxes.indices.sortedBy { boxes[it].top }) {
        val box = boxes[index]
        val row = rows.lastOrNull()?.takeIf { row -> boxes[row.first()].let { box.centerY in it.top..it.bottom } }
        if (row != null) row += index else rows += mutableListOf(index)
    }
    return rows.flatMap { row -> row.sortedBy { boxes[it].left } }
}

/** A row's rest after a button icon is at most this far from its start, in line heights. */
private const val ROW_ICON_GAP_LINES = 3f

/** Whether a menu is up: [observe] once per read of the whole screen. */
class MenuState(private val holdMillis: Long = MenuText.HOLD_MILLIS) {
    @Volatile private var seenAt = Long.MIN_VALUE / 2
    @Volatile private var wasActive = false
    @Volatile private var lastHits = 0
    @Volatile private var dialogueAt = Long.MIN_VALUE / 2
    /** The map page is up ([observeMap]). */
    @Volatile var mapUp = false
        private set

    /** Returns whether the menu is up after a read showing [hits] interface words. */
    fun observe(hits: Int, now: Long): Boolean {
        lastHits = hits
        if (hits >= MenuText.MIN_HITS && (hits >= SURE_HITS || now - dialogueAt > DIALOGUE_MILLIS)) seenAt = now
        return active(now)
    }

    /**
     * Whether the map page is up ([ScreenMapPanel]), before [observe]. Once it has gone and the read shows no
     * other menu page ([hits]; [still]: nor are the covers' places as before), the menu is closed: no waiting.
     */
    fun observeMap(up: Boolean, hits: Int, still: Boolean) {
        if (mapUp && !up && hits < MenuText.MIN_HITS && !still) seenAt = Long.MIN_VALUE / 2
        mapUp = up
    }

    /**
     * A spoken line stands in the subtitle area: a menu guessed from few words was none (CouchSubs' idea,
     * ScreenTextDetector.noteDialogue). It ends, and for [DIALOGUE_MILLIS] few words open none. A menu with many of its
     * words on screen stays. Returns whether a menu ended.
     */
    fun dialogue(now: Long): Boolean {
        if (lastHits >= SURE_HITS) return false
        dialogueAt = now
        return active(now).also { if (it) seenAt = Long.MIN_VALUE / 2 }
    }

    fun active(now: Long) = now - seenAt <= holdMillis

    /** The menu's page is still on screen: a menu that is up stays up (one read missing its interface words). */
    fun hold(now: Long) {
        if (active(now) && now - dialogueAt > DIALOGUE_MILLIS) seenAt = now
    }

    /** True once, on the first read after the menu went away. */
    fun ended(now: Long): Boolean {
        val active = active(now)
        val ended = wasActive && !active
        wasActive = active
        return ended
    }

    fun clear() {
        seenAt = Long.MIN_VALUE / 2
        wasActive = false
        lastHits = 0
        mapUp = false
        dialogueAt = Long.MIN_VALUE / 2
    }

    private companion object {
        /** This many interface words in one read are a menu, whatever else is on screen. */
        const val SURE_HITS = 4
        const val DIALOGUE_MILLIS = 1_500L
    }
}

/**
 * [lines] (text and frame box) of the subtitle area are a line of dialogue: one or two with a speaker's name in front
 * ("Jason: Get in the car."), centred, with little else. A list of past dialogue in a menu has more of them, a setting
 * ("Difficulty: Hard") has fewer words after its name.
 */
fun isSpokenLine(lines: List<Pair<String, CoverBox>>): Boolean {
    if (lines.size !in 1..3) return false
    val spoken = lines.filter { (text, _) -> SPOKEN_LINE.containsMatchIn(text) }
    return spoken.size in 1..2 && spoken.all { (_, box) -> kotlin.math.abs(box.centerX - 0.5f) <= SPOKEN_OFF_CENTRE }
}

private val SPOKEN_LINE = Regex("""^\s*\p{Lu}[\p{L}.'’-]*(?:\s\p{Lu}[\p{L}.'’-]*){0,2}:\s+\S+\s+\S+\s+\S+""")
private const val SPOKEN_OFF_CENTRE = 0.12f

/**
 * "Menülerde Türkçeyi yanına yaz": each translated menu label goes next to its
 * English (into the free side: left of a label on the right half, right of one
 * on the left half; else below), so both stay readable. A label with no free
 * place next to it is covered as usual. Boxes are frame shares.
 */
object MenuLayout {
    /** Space between the English and the Turkish, in line heights. */
    const val GAP_LINES = 0.4f

    /** The Turkish box is this much wider than the English (Turkish runs longer). */
    const val WIDEN = 1.25f

    /** Another text this close is in the way, in line heights. */
    const val CLEAR_LINES = 0.15f

    /** [items]: cover id and the English label's box; [obstacles]: the boxes of every word on screen. */
    fun beside(items: List<Pair<Int, CoverBox>>, obstacles: List<CoverBox>): Map<Int, CoverBox> {
        val placed = HashMap<Int, CoverBox>()
        val taken = ArrayList<CoverBox>()
        for ((id, box) in items.sortedBy { it.second.top }) {
            val line = max(box.height, 0.001f)
            val gap = line * GAP_LINES
            val width = box.width * WIDEN
            val clear = line * CLEAR_LINES
            fun free(candidate: CoverBox) = candidate.left >= 0f && candidate.right <= 1f &&
                candidate.top >= 0f && candidate.bottom <= 1f &&
                obstacles.none { other -> !within(other, box) && overlaps(candidate, other, clear) } &&
                taken.none { overlaps(candidate, it, clear) }
            val left = CoverBox(box.left - gap - width, box.top, box.left - gap, box.bottom)
            val right = CoverBox(box.right + gap, box.top, box.right + gap + width, box.bottom)
            val below = CoverBox(box.left, box.bottom + gap, box.left + width, box.bottom + gap + box.height)
            val sides = if (box.centerX >= 0.5f) listOf(left, right, below) else listOf(right, left, below)
            val chosen = sides.firstOrNull(::free)
            if (chosen != null) {
                placed[id] = chosen
                taken += chosen
            }
        }
        return placed
    }

    /** [word] (an obstacle: one word's box) is mostly part of [label] itself. */
    private fun within(word: CoverBox, label: CoverBox): Boolean {
        val width = min(word.right, label.right) - max(word.left, label.left)
        val height = min(word.bottom, label.bottom) - max(word.top, label.top)
        if (width <= 0f || height <= 0f) return false
        val area = word.width * word.height
        return area > 0f && width * height / area >= 0.6f
    }

    private fun overlaps(a: CoverBox, b: CoverBox, clear: Float) =
        a.left < b.right + clear && b.left < a.right + clear && a.top < b.bottom + clear && b.top < a.bottom + clear
}

