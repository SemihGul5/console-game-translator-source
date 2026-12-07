package com.abrebostudio.consolegametranslator

/** Curated, literal OCR repairs. No edit-distance guesses, learned names or network requests. */
class OcrCorrectionTable private constructor(private val languages: Map<String, Language>) {
    data class Result(val text: String, val replacements: Int = 0)

    private data class Rule(
        val from: List<String>, val to: String, val caseSensitive: Boolean,
        val previous: Regex?, val next: Regex?,
    ) {
        fun replacement(matched: String): String {
            if (caseSensitive) return to
            val letters = matched.filter(Char::isLetter)
            return when {
                letters.isNotEmpty() && letters.all(Char::isUpperCase) -> to.uppercase()
                matched.firstOrNull()?.isUpperCase() == true -> to.replaceFirstChar { it.titlecaseIn(ROOT_LOCALE) }
                else -> to
            }
        }
    }

    private class Language(val rules: List<Rule>) {
        val exact = mutableMapOf<String, Rule>()
        val folded = mutableMapOf<String, Rule>()
        val pattern: Regex
        init {
            val alternatives = mutableListOf<Pair<String, Boolean>>()
            rules.forEach { rule -> rule.from.forEach { from ->
                require(exact.none { (old, _) -> old.equals(from, !rule.caseSensitive) } &&
                    !folded.containsKey(from.lowercase())) { "Overlapping OCR correction: $from" }
                if (rule.caseSensitive) exact[from] = rule else folded[from.lowercase()] = rule
                alternatives.add(from to rule.caseSensitive)
            } }
            val choices = alternatives.sortedByDescending { it.first.length }.joinToString("|") { (from, sensitive) ->
                if (sensitive) regexLiteral(from) else "(?i:${regexLiteral(from)})"
            }
            // Apostrophes inside contractions are word boundaries only when they quote a word.
            // Otherwise Ill inside I'Ill would turn into I'I'll instead of repairing the whole token.
            pattern = Regex("(?<!$WORD)(?<!$WORD')(?:$choices)(?!$WORD)(?!'$WORD)")
        }
    }

    fun correct(text: String, source: String, gameSelected: Boolean, gameLookupMiss: Boolean = false): Result {
        if ((gameSelected && !gameLookupMiss) || text.isBlank() || text.length > MAX_INPUT) return Result(text)
        val language = languages[source.substringBefore('-').lowercase()] ?: return Result(text)
        // Canonical apostrophes preserve character offsets; untouched text stays byte-for-byte the same.
        val searchable = canonical(text)
        val protected = PROTECTED.findAll(searchable).map { it.range }.toList()
        var cursor = 0
        var changes = 0
        val output = StringBuilder(text.length)
        for (match in language.pattern.findAll(searchable)) {
            if (protected.any { match.range.first <= it.last && match.range.last >= it.first }) continue
            val rule = language.exact[match.value] ?: language.folded[match.value.lowercase()] ?: continue
            if (rule.previous != null && !rule.previous.containsMatchIn(searchable.substring(0, match.range.first))) continue
            if (rule.next != null && !rule.next.containsMatchIn(searchable.substring(match.range.last + 1))) continue
            val replacement = rule.replacement(match.value).let { repaired ->
                // Remove a listed stray apostrophe, while retaining a real paired opening quote.
                if (match.value.startsWith("'") && !repaired.startsWith("'") &&
                    CLOSING_QUOTE.containsMatchIn(searchable.substring(match.range.last + 1))) "'$repaired" else repaired
            }
            output.append(text, cursor, match.range.first).append(replacement)
            cursor = match.range.last + 1
            changes++
        }
        if (changes == 0) return Result(text)
        output.append(text, cursor, text.length)
        return Result(output.toString(), changes)
    }

    companion object {
        const val ASSET_PATH = "ocr/ocr_corrections.v1.json"
        val EMPTY = OcrCorrectionTable(emptyMap())
        private const val MAX_INPUT = 8_192
        private const val WORD = "[\\p{L}\\p{M}\\p{N}_]"
        private val SPACES = Regex("\\s+")
        private val CLOSING_QUOTE = Regex("(?<=\\S)'(?=$|[\\s.,!?…])")
        private val PROTECTED = Regex("(?:https?://|www\\.)\\S+|[\\p{L}\\p{N}_.+%-]+@[\\p{L}\\p{N}.-]+\\.[\\p{L}]{2,}", RegexOption.IGNORE_CASE)
        private fun canonical(text: String) = text.replace('’', '\'').replace('‘', '\'')

        fun parse(json: String): OcrCorrectionTable {
            require(json.length <= 262_144) { "OCR correction table is too large" }
            val root = parseJsonObject(json)
            keys(root, setOf("version", "languages"))
            require(root["version"] == 1) { "Unsupported OCR correction version" }
            val languages = jsonObject(root["languages"])
            require(languages.size in 1..32) { "Invalid OCR correction languages" }
            var total = 0
            val parsed = mutableMapOf<String, Language>()
            languages.keys.forEach { code ->
                require(code.matches(Regex("[a-z]{2,3}"))) { "Use base language codes in the OCR table" }
                val rows = jsonArray(languages[code])
                require(rows.size in 1..512 && total + rows.size <= 512) { "Invalid OCR correction count" }
                total += rows.size
                val ids = mutableSetOf<String>()
                val rules = rows.indices.map { index ->
                    val row = jsonObject(rows[index])
                    keys(row, setOf("id", "from", "to", "caseSensitive", "previous", "next"))
                    val id = string(row["id"])
                    require(id.matches(Regex("[a-z0-9][a-z0-9_-]{0,63}")) && ids.add(id)) { "Invalid or duplicate OCR rule ID" }
                    val from = strings(jsonArray(row["from"])).map(::canonical)
                    val to = string(row["to"])
                    require(from.none { it == canonical(to) }) { "OCR correction must change its input" }
                    val sensitive = if ("caseSensitive" in row) row["caseSensitive"].also {
                        require(it is Boolean) { "caseSensitive must be boolean" }
                    } as Boolean else true
                    fun context(field: String, before: Boolean): Regex? {
                        if (field !in row) return null
                        val choices = strings(jsonArray(row[field])).joinToString("|") { regexLiteral(canonical(it)) }
                        return Regex(if (before) "(?<!$WORD)(?:$choices)\\s+$" else "^\\s+(?:$choices)(?!$WORD)", RegexOption.IGNORE_CASE)
                    }
                    Rule(from, to, sensitive, context("previous", true), context("next", false))
                }
                parsed[code] = Language(rules)
            }
            return OcrCorrectionTable(parsed)
        }

        // org.json's getJSONObject/getJSONArray threw JSONException for a missing or other value.
        @Suppress("UNCHECKED_CAST")
        private fun jsonObject(value: Any?) = value as? Map<String, Any?> ?: throw IllegalArgumentException("Expected a JSON object")
        private fun jsonArray(value: Any?) = value as? List<*> ?: throw IllegalArgumentException("Expected a JSON array")
        private fun keys(value: Map<String, Any?>, allowed: Set<String>) {
            require(value.keys.all { it in allowed }) { "Unknown OCR correction field" }
        }
        private fun strings(values: List<*>): List<String> {
            require(values.size in 1..64) { "Invalid OCR variants/context count" }
            return values.indices.map { string(values[it]) }
        }
        private fun string(value: Any?): String {
            require(value is String && value.length in 1..80 && value == value.trim() &&
                value.none(Char::isISOControl) && SPACES.replace(value, " ") == value) { "Invalid OCR correction text" }
            return value
        }
    }
}
