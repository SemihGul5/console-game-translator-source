package com.abrebostudio.consolegametranslator

/** Shared output contract for the mobile overlay and TV subtitle forwarding. */
fun subtitleTextEvent(
    regionIndex: Int,
    translatedText: String,
    engine: String,
    match: GameTranslationMatch? = null,
    speakerColor: (String) -> Int? = { null },
): Map<String, Any?> {
    val speaker = match?.speaker?.trim()?.takeIf(String::isNotEmpty)
    val displayText = if (speaker == null || translatedText.trimStart().startsWith("$speaker:", ignoreCase = true)) {
        translatedText
    } else {
        "$speaker: $translatedText"
    }
    return buildMap {
        put("type", "subtitleText")
        put("text", displayText)
        put("regionIndex", regionIndex)
        put("translationEngine", if (match == null) engine else "game_memory")
        if (speaker != null) put("speaker", speaker)
        // The speaker's name in the game's colour (start, end, RGB), for receivers that paint it.
        speakerColorSpans(displayText, speakerColor).takeIf { it.isNotEmpty() }?.let { put("speakerColors", it) }
        if (match != null) put("translationMemory", buildMap {
            put("gameId", match.gameId)
            put("id", match.entryId)
            put("score", match.score)
            put("matchType", match.matchType)
            put("speaker", speaker)
            put("source", match.source)
            // For the voice pack (VoicePack.kt): a row shown in parts plays its recording once, on the first
            // part. Only set for such rows, so every other event stays as it was.
            match.segmentIndex?.let { put("segmentIndex", it) }
            match.segmentCount?.let { put("segmentCount", it) }
            // The part's stretch of the row's recording (shares of 0..1): only that stretch is played.
            match.segmentFrom?.let { put("segmentFrom", it) }
            match.segmentTo?.let { put("segmentTo", it) }
            match.segmentCuts?.takeIf { match.segmentFrom != null }?.let { put("segmentCuts", it) }
            // Several speakers together: each one's recording is chosen on its own.
            match.turns?.let { put("turns", it) }
        })
    }
}
