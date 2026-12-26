package com.abrebostudio.consolegametranslator

// Türkçe seslendirmenin satır izleyicisi, Android (PhoneDubber) ve iOS (VoicePackPlayer.swift) için ortak.
// Android uygulamasındaki TurkishDubbing.kt'den davranışı değiştirilmeden taşındı; tek ek [DubLine.grown].

/**
 * Okunacak bir cümle; [speaker] oyunun yazdığı ad ("Lucia"), [newTurn] tireyle başlayan karşılık,
 * [grown] büyüyen bir satırın yalnız yeni kısmı (başı daha önce okundu); [start] bu kısmın satırdaki
 * başlangıcı (0..1).
 */
data class DubLine(val text: String, val speaker: String? = null, val newTurn: Boolean = false, val grown: Boolean = false,
    val start: Double = 0.0)

/**
 * Hangi satırların yeni olduğunu bulur: OCR aynı altyazıyı defalarca gönderir,
 * yazı tanıma bir iki harf oynatır, uzun satır parça parça büyür. Okunmuş
 * satır tekrar okunmaz; büyüyen satırın yalnız yeni kısmı okunur. Aynı satır
 * [repeatAfterMs] boyunca hiç görünmezse yeniden okunabilir (karakter aynı
 * sözü bir daha söylediğinde).
 */
class DubbingLineTracker(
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
                if (rest.count(Char::isLetter) >= 2) out += DubLine(rest, name, false, grown = true,
                    start = 1.0 - rest.length.toDouble() / body.length)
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

        fun normalize(value: String): String = value.trim().lowercaseIn(TURKISH).replace(SPACES, " ")
        private val TURKISH = localeForTag("tr")
        private val SPACES = Regex("\\s+")
    }
}
