package com.abrebostudio.consolegametranslator

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The last technical lines of this run, kept in memory only. They leave the phone when the user sends a problem report
 * ([ProblemReports]), and then without addresses, e-mails and anything that looks like a key ([clean]). Never put
 * subtitles, tokens or names of people here. Who agreed to crash reports ([UsageStatistics]) also sends the last lines
 * with a crash.
 */
internal object SessionLog {
    const val MAX_LINES = 900
    private const val MAX_LINE = 600
    private val lines = ArrayDeque<String>()
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)

    fun add(source: String, text: String) {
        val line = clean(text).take(MAX_LINE)
        runCatching { Log.i("GameTranslateSession", "$source: $line") }
        synchronized(lines) {
            if (lines.size >= MAX_LINES) lines.removeFirst()
            lines.addLast("${time.format(Date())} $source: $line")
        }
        UsageStatistics.crashStep("$source: $line")
    }

    /** The newest lines that fit in [maxChars], oldest first. */
    fun text(maxChars: Int): String = synchronized(lines) {
        var size = 0
        lines.reversed().takeWhile { size += it.length + 1; size <= maxChars }.reversed().joinToString("\n")
    }

    fun clear() = synchronized(lines) { lines.clear() }

    private val EMAIL = Regex("""[\w.+-]+@[\w-]+\.[\w.-]+""")
    private val IPV4 = Regex("""\b(\d{1,3})\.(\d{1,3})\.\d{1,3}\.\d{1,3}\b""")
    private val IPV6 = Regex("""\b(?:[0-9a-fA-F]{1,4}:){3,7}[0-9a-fA-F]{0,4}\b""")
    private val SECRET = Regex("""[A-Za-z0-9_+=-]{32,}|[A-Za-z0-9_+=/.-]{100,}""")

    fun clean(text: String): String = text.replace(Regex("\\s+"), " ")
        .replace(EMAIL, "<e-posta>")
        .replace(IPV4) { match ->
            val (a, b) = match.destructured
            // Whether the address is a home network's is what helps; which device it is stays out.
            if (a == "10" || (a == "192" && b == "168") || (a == "172" && b.toInt() in 16..31)) "$a.$b.x.x" else "<ip>"
        }
        .replace(IPV6, "<ip6>")
        .replace(SECRET, "<gizli>")
}
