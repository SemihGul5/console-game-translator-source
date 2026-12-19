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
    "remove destination" to "Hedefi Kaldır",
    "set waypoint" to "Hedef Belirle",
    "remove waypoint" to "Hedefi Kaldır",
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
    "quests" to "Görevler",
    "missions" to "Görevler",
    "objectives" to "Hedefler",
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
    // Settings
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
)

/**
 * Words that alone show nothing about a menu: a line of dialogue or a sign can
 * be just this ("Yes.", "Help!", "OK", "CLOSED", "LOW").
 */
private val WEAK_MENU_WORDS = setOf(
    "yes", "no", "ok", "on", "off", "help", "next", "previous", "continue", "close", "back", "skip", "track",
    "low", "medium", "high", "very low", "very high", "easy", "normal", "hard", "default", "custom",
    "story", "status", "system", "radio", "sound", "music", "video", "camera", "zoom", "pause", "paused",
    "online", "inspect", "discard", "equip", "select", "exit", "quit", "reset", "details", "accept", "cancel",
    // A phone call's buttons are no menu.
    "decline", "answer", "hang up",
)

/** A controller glyph as OCR spells it at the end of a legend line ("EXIT O", "RECENTER L3"). */
private val MENU_BUTTON_TOKEN = Regex(
    // "L3", "R3)", "(R3", "3)", "R)", "3": stick buttons as OCR breaks them.
    "^([(\\[]?[LR]?[123]?[)\\]]?|LB|RB|LT|RT|LS|RS|X|O|A|B|Y|Δ|△|□|○|◯|✕|⊗|⊙|@|©|®|\\(.{1,2}\\)|\\[.{1,2}\\])$",
    RegexOption.IGNORE_CASE,
)

/** [text] as an interface key: lower case, buttons at either end and punctuation dropped. */
fun menuKey(text: String): String {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
    while (words.size > 1 && MENU_BUTTON_TOKEN.matches(words.first())) words.removeAt(0)
    while (words.size > 1 && MENU_BUTTON_TOKEN.matches(words.last())) words.removeAt(words.lastIndex)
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
    val unglued = key.takeIf { k -> k.substringAfterLast(' ').length >= 4 && (k.endsWith('o') || k.endsWith('0')) }
        ?.dropLast(1)
    if (unglued != null && unglued in UI_COMMANDS) return unglued
    for (candidate in listOfNotNull(key, unglued)) {
        if (candidate.length < FUZZY_MIN_LENGTH) continue
        val words = candidate.count { it == ' ' }
        val allowed = if (candidate.length >= 10) 2 else 1
        UI_COMMANDS.keys.firstOrNull { known ->
            known.length >= FUZZY_MIN_LENGTH && known.count { it == ' ' } == words &&
                kotlin.math.abs(known.length - candidate.length) <= allowed && editDistance(known, candidate, allowed) <= allowed
        }?.let { return it }
    }
    return null
}

private const val FUZZY_MIN_LENGTH = 6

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

/** Whether [text] (a whole line or label) is a known interface word. */
fun isUiCommand(text: String): Boolean = uiCommandKey(text) != null

/**
 * The fixed Turkish of an interface word, in the English's letter case
 * ("EXIT" -> "ÇIK", "Exit" -> "Çık"), or null.
 */
fun uiCommandTurkish(text: String): String? {
    val turkish = uiCommandKey(text)?.let { UI_COMMANDS[it] } ?: return null
    val letters = text.filter(Char::isLetter)
    val tr = localeForTag("tr")
    return when {
        letters.length >= 2 && letters.none(Char::isLowerCase) -> turkish.uppercaseIn(tr)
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
        if (words.size in 2..8) {
            val inside = words.filter { it in UI_COMMANDS }
            if (inside.size >= 2) inside.forEach { if (it in WEAK_MENU_WORDS) weak += it else strong += it }
        }
    }
    // Weak words count only once the strong ones already show a menu.
    return if (strong.size >= MenuText.MIN_HITS) strong.size + weak.size else strong.size
}

/** Pure numbers, money, distances and clock times: never translated ("124 ft", "$233", "12:00 pm"). */
fun isMeasureOrTime(text: String): Boolean =
    Regex("(?i)^[\\s$€£¥+\\-−.,:/%#x×0-9]*[0-9][\\s$€£¥+\\-−.,:/%#x×0-9]*(ft|m|km|mi|yd|kg|lb|lbs|am|pm|k|mph|kmh|km/h|hp|%)?\\s*$")
        .matches(text.trim())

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
fun descriptionLines(lines: List<Pair<String, CoverBox>>, startsItem: BooleanArray? = null): BooleanArray {
    val description = BooleanArray(lines.size) { !isMenuLabelLine(lines[it].first) }
    val order = lines.indices.sortedBy { lines[it].second.top }
    var changed = true
    while (changed) {
        changed = false
        for (index in order) {
            if (description[index]) continue
            // A line under its own icon ("ⓧ Use item") starts an item: it continues no text above it.
            if (startsItem?.get(index) == true) continue
            val (text, box) = lines[index]
            if (text.none(Char::isLowerCase)) continue
            val above = order.any { other ->
                if (!description[other] || other == index) return@any false
                val previous = lines[other].second
                val line = previous.height
                val gap = box.top - previous.bottom
                (gap >= -line * 0.3f && gap <= line * DESCRIPTION_GAP_LINES &&
                    box.overlapsHorizontally(previous) && sameEdgeOrAxis(previous, box, line) &&
                    box.height in previous.height * 0.7f..previous.height * 1.4f) ||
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

/**
 * A paragraph's next line starts at its left edge, or, in centred text (AC Valhalla's codex), stands on its
 * middle ("off violence and intimidation." under a wider line).
 */
private fun sameEdgeOrAxis(previous: CoverBox, box: CoverBox, line: Float) =
    kotlin.math.abs(box.left - previous.left) <= line * DESCRIPTION_LEFT_LINES ||
        (kotlin.math.abs(box.centerX - previous.centerX) <= line * CENTRED_AXIS_LINES &&
            box.left >= previous.left - line * CENTRED_AXIS_LINES && box.right <= previous.right + line * CENTRED_AXIS_LINES)

/** Centred lines of one paragraph share their middle to within this much (the codex's: 4 px at 1080p). */
private const val CENTRED_AXIS_LINES = 0.35f

/** A paragraph's next line starts at most this far below the last, in line heights. */
private const val DESCRIPTION_GAP_LINES = 0.9f

/** …and this close to its left edge. */
private const val DESCRIPTION_LEFT_LINES = 1.5f

/** Last (or first) words of a place on the map ("Gambit Bay", "Key Lento", "Sunbelt Hwy"). */
private val PLACE_WORDS = setOf(
    "bay", "key", "keys", "island", "islands", "beach", "harbor", "harbour", "lake", "river", "creek", "cove",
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

/** Verbs a mission title starts with ("MEET BRIAN", "HELP KIRK FIND MR. MANGROVE"): no place. */
private val TITLE_VERBS = setOf(
    "meet", "help", "find", "get", "go", "steal", "rob", "follow", "kill", "deliver", "bring", "take", "earn",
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
    if (words.size !in 2..4 || isUiCommand(text)) return false
    if (!words.all { word -> word.any(Char::isLetter) && word.all { it.isLetter() || it in "'’-." } }) return false
    if (!words.drop(1).all { it.first().isUpperCase() }) return false
    val first = words.first().trimEnd('.').lowercase()
    val last = words.last().trimEnd('.').lowercase()
    // All capitals is a place card's title ("SUNRISE RV PARK"); never a mission ("MEET BRIAN").
    val letters = words.joinToString("").filter(Char::isLetter)
    if (letters.none(Char::isLowerCase) && first in TITLE_VERBS) return false
    return last in PLACE_WORDS || first in PLACE_FIRST_WORDS
}

/**
 * A place card's title, a shop's name ("LEROY'S", "THE WONDER WHALE", "PAY 'N' SPRAY - PORT GELLHORN"): all
 * capitals, not a mission title (no verb first), with a possessive, "&", "'N'", " - " or a business word.
 * Never translated (as CouchSubs does): the engine translates names word by word.
 */
fun isPlaceTitle(text: String): Boolean {
    val letters = text.filter(Char::isLetter)
    if (letters.length < 3 || letters.any(Char::isLowerCase)) return false
    val words = plainWords(text).map { it.lowercase() }
    if (words.isEmpty() || words.size > 6 || words.first() in TITLE_VERBS) return false
    if (words.any { it == "-" || it == "–" || it == "&" || it == "'n'" || it == "’n’" }) return true
    if (words.any { it.endsWith("'s") || it.endsWith("’s") }) return true
    return words.last() in BUSINESS_WORDS || (words.first() == "the" && words.size in 2..4)
}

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
fun paragraphs(lines: List<Pair<String, CoverBox>>, startsItem: BooleanArray? = null): List<List<Int>> {
    val groups = ArrayList<MutableList<Int>>()
    for (index in lines.indices.sortedBy { lines[it].second.top }) {
        val box = lines[index].second
        // A line under its own icon starts a paragraph of its own (ScreenLegend, withoutLeadingIcon).
        val group = if (startsItem?.get(index) == true) null else groups.lastOrNull { group ->
            val previous = lines[group.last()].second
            val line = previous.height
            val gap = box.top - previous.bottom
            gap >= -line * 0.3f && gap <= line * DESCRIPTION_GAP_LINES && box.overlapsHorizontally(previous) &&
                sameEdgeOrAxis(previous, box, line)
        }
        if (group != null) group += index else groups += mutableListOf(index)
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

    /** Returns whether the menu is up after a read showing [hits] interface words. */
    fun observe(hits: Int, now: Long): Boolean {
        if (hits >= MenuText.MIN_HITS) seenAt = now
        return active(now)
    }

    fun active(now: Long) = now - seenAt <= holdMillis

    /** The menu's page is still on screen: a menu that is up stays up (one read missing its interface words). */
    fun hold(now: Long) {
        if (active(now)) seenAt = now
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
    }
}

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

