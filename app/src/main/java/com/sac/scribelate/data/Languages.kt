package com.sac.scribelate.data

/** Languages offered for transcription and translation (name to ISO code). */
object Languages {
    val targets: List<Pair<String, String>> = listOf(
        "English" to "en",
        "Spanish" to "es",
        "French" to "fr",
        "German" to "de",
        "Hindi" to "hi",
        "Arabic" to "ar",
        "Chinese" to "zh",
        "Japanese" to "ja",
        "Korean" to "ko",
        "Portuguese" to "pt",
        "Russian" to "ru",
        "Italian" to "it",
        "Dutch" to "nl",
        "Turkish" to "tr",
    )

    fun names(): List<String> = targets.map { it.first }

    fun indexOfCode(code: String?): Int {
        val index = targets.indexOfFirst { it.second == code }
        return if (index >= 0) index else 0
    }

    fun codeAt(index: Int): String = targets.getOrElse(index) { targets[0] }.second

    fun nameForCode(code: String?): String = targets[indexOfCode(code)].first

    /** Options for optional spoken-audio language selection (first entry = auto-detect). */
    fun sourceOptions(autoLabel: String): List<Pair<String, String>> =
        listOf(autoLabel to "") + targets
}
