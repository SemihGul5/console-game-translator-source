package com.abrebostudio.consolegametranslator

import org.json.JSONException
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

// Türkçe seslendirme (dublaj), ilk aşama: çeviri telefonun kendi Türkçe sesiyle
// (TextToSpeech) okunur. Ses atama kuralları ve ad listesi CouchSubs'tan
// uyarlandı (https://github.com/yorulmazsinan/couchsubs, AGPL-3.0-only;
// couchsubs-android core/Dubbing.kt). Bkz. THIRD_PARTY_NOTICES.md.

/**
 * Türkçe seslendirme kullanılabilir mi. İlk aşama: yalnız debug derlemede; yayın
 * derlemesi kayıtlı değer açık olsa da okumaz. Yayınlanacağı güncellemede bu ve
 * Flutter'daki `turkishVoiceAvailable` (lib/models/subtitle_settings.dart)
 * birlikte açılır.
 */
internal val TURKISH_VOICE_AVAILABLE = BuildConfig.DEBUG

/** Bir karakter sesi: telefonun tek Türkçe sesi ton ve hızla ayrılır. */
internal enum class DubbingVoice(val id: String, val female: Boolean, val pitch: Float, val rate: Float) {
    FEMALE_1("female_1", true, 1.55f, 1.1f),
    FEMALE_2("female_2", true, 1.4f, 1.0f),
    FEMALE_3("female_3", true, 1.48f, 1.05f),
    MALE_1("male_1", false, 0.85f, 0.95f),
    MALE_2("male_2", false, 1.05f, 1.15f),
    MALE_3("male_3", false, 0.95f, 1.05f);

    companion object {
        fun of(id: String?): DubbingVoice? = entries.firstOrNull { it.id == id }
    }
}

/** Okunacak bir cümle; [speaker] oyunun yazdığı ad ("Lucia"), [newTurn] tireyle başlayan karşılık. */
internal data class DubLine(val text: String, val speaker: String? = null, val newTurn: Boolean = false)

/**
 * Karakterlere ses dağıtır: her ad kalıcı olarak bir sese bağlanır; adsız
 * satırlar anlatıcı sesiyle, tireyle değişen konuşmalar anlatıcı ile ikinci
 * ses arasında sırayla okunur. Adından cinsiyeti anlaşılmayan karakter
 * [unknownFemale] cinsiyetindeki en az kullanılan sesi alır.
 */
internal class VoiceCast(
    assignments: Map<String, DubbingVoice> = emptyMap(),
    var narrator: DubbingVoice = DubbingVoice.MALE_1,
    var partner: DubbingVoice = DubbingVoice.MALE_2,
    unknownFemale: Boolean = false,
) {
    private val map = LinkedHashMap(assignments)
    private var lastWasPartner = false

    var unknownFemale: Boolean = unknownFemale
        private set

    val assignments: Map<String, DubbingVoice> get() = map.toMap()

    fun voiceFor(line: DubLine): DubbingVoice {
        line.speaker?.takeIf { it.isNotBlank() }?.let { speaker ->
            lastWasPartner = false
            val key = key(speaker)
            map[key]?.let { return it }
            return pick(NameGender.guess(speaker) ?: unknownFemale).also { map[key] = it }
        }
        if (line.newTurn) lastWasPartner = !lastWasPartner
        return if (lastWasPartner) partner else narrator
    }

    /** "Tanınmayan karakterlerin sesi"; anlatıcı ve ikinci ses de bu cinsiyete geçer. */
    fun setUnknownGender(female: Boolean) {
        unknownFemale = female
        val voices = DubbingVoice.entries.filter { it.female == female }
        if (narrator.female != female) narrator = voices[0]
        if (partner.female != female) partner = voices.first { it != narrator }
        // Adından cinsiyeti anlaşılmayan karakterlere eski cinsiyetle verilmiş sesler yeniden seçilir.
        val wrong = map.filter { (name, voice) -> NameGender.guess(name) == null && voice.female != female }.keys.toList()
        for (name in wrong) map.remove(name)
        for (name in wrong) map[name] = pick(female)
    }

    /** Bu cinsiyetin en az kullanılan sesi; anlatıcı sesi en sona kalır. */
    private fun pick(female: Boolean): DubbingVoice {
        val uses = HashMap<DubbingVoice, Int>()
        for (voice in map.values) uses[voice] = (uses[voice] ?: 0) + 1
        uses[narrator] = (uses[narrator] ?: 0) + 1
        return DubbingVoice.entries.filter { it.female == female }
            .minWith(compareBy<DubbingVoice> { uses[it] ?: 0 }.thenBy { it.ordinal })
    }

    fun toJson(): String = JSONObject()
        .put("narrator", narrator.id).put("partner", partner.id)
        .put("unknownGender", if (unknownFemale) "female" else "male")
        .put("assignments", JSONObject().apply { map.forEach { (name, voice) -> put(name, voice.id) } })
        .toString()

    companion object {
        fun key(name: String): String = name.trim().uppercase(Locale.US)

        fun fromJson(text: String?, unknownFemale: Boolean): VoiceCast {
            val cast = try {
                if (text.isNullOrBlank()) VoiceCast() else {
                    val json = JSONObject(text)
                    val assigned = json.optJSONObject("assignments")
                    val map = LinkedHashMap<String, DubbingVoice>()
                    assigned?.keys()?.forEach { name -> DubbingVoice.of(assigned.optString(name))?.let { map[name] = it } }
                    VoiceCast(map, DubbingVoice.of(json.optString("narrator")) ?: DubbingVoice.MALE_1,
                        DubbingVoice.of(json.optString("partner")) ?: DubbingVoice.MALE_2,
                        json.optString("unknownGender") == "female")
                }
            } catch (_: JSONException) {
                VoiceCast()
            }
            if (cast.unknownFemale != unknownFemale) cast.setUnknownGender(unknownFemale)
            return cast
        }
    }
}

/**
 * Hangi satırların yeni olduğunu bulur: OCR aynı altyazıyı defalarca gönderir,
 * yazı tanıma bir iki harf oynatır, uzun satır parça parça büyür. Okunmuş
 * satır tekrar okunmaz; büyüyen satırın yalnız yeni kısmı okunur. Aynı satır
 * [repeatAfterMs] boyunca hiç görünmezse yeniden okunabilir (karakter aynı
 * sözü bir daha söylediğinde).
 */
internal class DubbingLineTracker(
    private val now: () -> Long,
    private val repeatAfterMs: Long = 20_000L,
) {
    private class Seen(var key: String, var at: Long)
    private val seen = HashMap<Int, ArrayDeque<Seen>>()

    fun reset() = seen.clear()

    /** [text]: alanda gösterilen çeviri (satır başında "Ad: " olabilir); [speaker]: olayın konuşan adı. */
    fun newLines(region: Int, text: String, speaker: String? = null): List<DubLine> {
        val time = now()
        val recent = seen.getOrPut(region) { ArrayDeque() }
        recent.removeAll { time - it.at > repeatAfterMs }
        val rows = text.split('\n').map { it.trim() }.filter { row -> row.count(Char::isLetter) >= 2 }
        val out = ArrayList<DubLine>()
        for (row in rows) {
            val dash = row.first() in "-–—"
            val clean = if (dash) row.drop(1).trim() else row
            val labelled = splitSpeakerLabel(clean)
            val name = labelled.label ?: speaker?.takeIf { rows.size == 1 && !dash }
            val body = labelled.body.trim()
            val key = normalize(body)
            if (key.count(Char::isLetter) < 2) continue
            val match = recent.firstOrNull { same(it.key, key) || (key.length >= MIN_PREFIX && it.key.startsWith(key)) }
            if (match != null) { match.at = time; continue }
            val grown = recent.firstOrNull { key.startsWith(it.key) && it.key.length >= MIN_PREFIX }
            if (grown != null) {
                val rest = body.substring(prefixLength(body, grown.key)).trimStart(' ', ',', '.', '…', '-', '—', ';', ':')
                grown.key = key
                grown.at = time
                if (rest.count(Char::isLetter) >= 2) out += DubLine(rest, name, false)
                continue
            }
            recent.addLast(Seen(key, time))
            while (recent.size > MAX_RECENT) recent.removeFirst()
            out += DubLine(body, name, dash)
        }
        return out
    }

    private fun same(a: String, b: String): Boolean {
        if (a == b) return true
        val limit = maxOf(100, minOf(a.length, b.length) * 100 / 12)
        return ocrTextDistance(a, b, limit) <= limit
    }

    /** [body] içinde, küçük harfe çevrilip boşlukları toplanmış hali [key] olan başlangıcın uzunluğu. */
    private fun prefixLength(body: String, key: String): Int {
        var at = 0
        var matched = 0
        var lastSpace = false
        while (at < body.length && matched < key.length) {
            val c = body[at]
            if (c.isWhitespace()) {
                if (!lastSpace && matched > 0 && key[matched] == ' ') matched++
                lastSpace = true
            } else {
                matched++
                lastSpace = false
            }
            at++
        }
        return at
    }

    companion object {
        private const val MAX_RECENT = 8
        private const val MIN_PREFIX = 6

        fun normalize(value: String): String = value.trim().lowercase(Locale.forLanguageTag("tr")).replace(SPACES, " ")
        private val SPACES = Regex("\\s+")
    }
}

/**
 * Addan cinsiyet tahmini (oyun karakterleri, yaygın İngilizce, İspanyolca ve
 * Türkçe adlar, unvanlar). Ad küçük harfe ve aksansız biçime çevrilir. true:
 * kadın, false: erkek, null: bilinmiyor.
 */
internal object NameGender {
    private val female = setOf(
        "freya", "faye", "angrboda", "sif", "thrud", "ellie", "abby", "dina", "tess", "marlene", "riley", "aloy",
        "elisabet", "beta", "mary", "jane", "mj", "may", "rio", "hailey", "lara", "jill", "claire", "ada", "ashley",
        "tifa", "aerith", "yuffie", "jessie", "yuna", "lulu", "rikku", "ciri", "yennefer", "triss", "kassandra", "aya",
        "evie", "lydia", "anna", "emma", "olivia", "sophia", "isabella", "mia", "amelia", "harper", "evelyn",
        "abigail", "emily", "ella", "elizabeth", "sofia", "avery", "scarlett", "grace", "chloe", "victoria", "lily",
        "hannah", "zoe", "nora", "sarah", "rachel", "rebecca", "laura", "julia", "maria", "kate", "katie", "lucy",
        "alice", "eve", "helen", "linda", "susan", "karen", "nancy", "lisa", "betty", "margaret", "sandra", "kim",
        "mother", "mom", "mum", "queen", "princess", "lady", "girl", "woman", "sister", "aunt", "grandma", "witch",
        "goddess", "daughter", "wife", "lucia", "roxy", "amanda", "tracey", "tracy", "denise", "tanisha", "patricia",
        "molly", "maude", "debra", "tonya", "beverly", "sadie", "tilly", "beth", "edith", "beatrice", "catherine",
        "bonnie", "judy", "panam", "misty", "jessica", "jennifer", "amy", "melissa", "michelle", "stephanie", "nicole",
        "heather", "elena", "natalie", "samantha", "megan", "amber", "brittany", "danielle", "diana", "donna", "carol",
        "ruth", "sharon", "cynthia", "kathleen", "angela", "pamela", "martha", "debbie", "barbara", "dorothy", "ivy",
        "rose", "ruby", "daisy", "stella", "luna", "penelope", "violet", "aurora", "natasha", "nina", "vanessa",
        "monica", "jasmine", "jade", "kara", "clementine", "maya", "leah", "naomi", "tina", "wendy", "ana", "carmen",
        "rosa", "isabel", "valentina", "gabriela", "camila", "paula", "marta", "daniela", "alejandra", "anne", "mrs",
        "ms", "miss", "madam", "ayse", "fatma", "emine", "hatice", "zeynep", "elif", "meryem", "merve", "busra",
        "esra", "ozlem", "selin", "ece", "derya", "gul", "aylin", "ebru", "sevgi", "melek", "asli", "defne", "yasemin",
        "hulya", "sibel", "songul", "filiz", "dilek", "gamze", "tugba", "seda", "pinar", "irem", "buse", "cansu",
        "damla", "ceren", "nazli", "sena", "kubra", "rabia", "hacer", "sevda", "leyla", "nermin", "zehra", "gulsen",
        "hande", "bahar", "didem", "eda", "beren", "nisa", "azra", "ela", "anneanne", "babaanne", "abla", "kiz",
        "kadin", "hanim", "teyze", "hala", "kralice", "prenses",
    )
    private val male = setOf(
        "kratos", "atreus", "mimir", "baldur", "thor", "odin", "brok", "sindri", "tyr", "heimdall", "freyr", "durlin",
        "joel", "tommy", "bill", "henry", "jesse", "lev", "isaac", "owen", "manny", "jerry", "rost", "erend", "varl",
        "sylens", "kotallo", "peter", "miles", "harry", "otto", "kraven", "venom", "norman", "aaron", "ganke", "leon",
        "chris", "albert", "wesker", "ethan", "cloud", "barret", "zack", "sephiroth", "noctis", "tidus", "auron",
        "geralt", "jaskier", "alexios", "bayek", "ezio", "altair", "connor", "edward", "arthur", "dutch", "john",
        "micah", "hosea", "nathan", "nate", "drake", "sully", "jin", "khotun", "deacon", "boozer", "james", "robert",
        "michael", "william", "david", "richard", "joseph", "thomas", "charles", "daniel", "matthew", "anthony",
        "mark", "paul", "steven", "andrew", "kenneth", "kevin", "brian", "george", "jack", "jacob", "luke", "max",
        "father", "dad", "boy", "king", "prince", "lord", "sir", "man", "brother", "uncle", "grandpa", "son",
        "husband", "soldier", "guard", "captain", "commander", "general", "jason", "cal", "boobie", "drequan", "raul",
        "franklin", "trevor", "lamar", "lester", "jimmy", "dave", "steve", "wade", "ron", "chop", "devin", "simeon",
        "floyd", "stretch", "martin", "fabien", "solomon", "josh", "nigel", "gerald", "javier", "lenny", "sean",
        "kieran", "pearson", "swanson", "strauss", "trelawny", "josiah", "leopold", "reverend", "simon", "bronte",
        "colm", "cornwall", "milton", "marston", "johnny", "jackie", "takemura", "kerry", "viktor", "dexter", "goro",
        "saul", "vesemir", "lambert", "eskel", "regis", "justin", "brandon", "ryan", "tyler", "adam", "eric",
        "jonathan", "stephen", "larry", "frank", "scott", "gregory", "raymond", "patrick", "dennis", "walter",
        "harold", "douglas", "carl", "arnold", "roger", "joe", "juan", "carlos", "luis", "jose", "miguel", "antonio",
        "diego", "pablo", "marco", "ricardo", "jorge", "victor", "oscar", "tony", "nick", "mike", "bob", "tom", "ben",
        "dan", "phil", "ray", "rick", "shawn", "leo", "oliver", "noah", "liam", "logan", "lucas", "mason", "elijah",
        "alexander", "sebastian", "benjamin", "samuel", "gabriel", "julian", "carter", "wyatt", "dylan", "hunter",
        "eli", "marcus", "troy", "vince", "vincent", "sergio", "manuel", "rafael", "sal", "salvatore", "nico", "niko",
        "roman", "claude", "cj", "ryder", "mr", "ahmet", "ahmed", "mehmet", "mustafa", "ali", "hasan", "huseyin",
        "ibrahim", "ismail", "osman", "murat", "emre", "burak", "can", "kemal", "yusuf", "omer", "halil", "mahmut",
        "recep", "ramazan", "kadir", "serkan", "cem", "cengiz", "selim", "hakan", "sinan", "yasin", "eren", "efe",
        "arda", "kerem", "baris", "onur", "tolga", "volkan", "ugur", "umut", "furkan", "enes", "oguz", "erkan",
        "fatih", "levent", "tarik", "kaan", "orhan", "erdem", "emir", "berk", "yigit", "suleyman", "abdullah", "bekir",
        "veli", "kenan", "metin", "gokhan", "ozan", "bora", "tayfun", "baba", "dede", "amca", "dayi", "abi", "agabey",
        "oglan", "bey", "efendi", "kral", "prens", "asker", "komutan",
    )

    fun guess(name: String): Boolean? {
        val words = words(name)
        if (words.isEmpty()) return null
        val whole = words.joinToString(" ")
        if (whole in female) return true
        if (whole in male) return false
        for (word in words) {
            if (word in female) return true
            if (word in male) return false
        }
        return null
    }

    fun words(name: String): List<String> {
        val folded = Normalizer.normalize(name.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(MARKS, "").replace('ı', 'i')
        return folded.split(NON_LETTERS).filter { it.isNotEmpty() }
    }

    private val MARKS = Regex("[\\p{M}'’]")
    private val NON_LETTERS = Regex("[^\\p{L}]+")
}
