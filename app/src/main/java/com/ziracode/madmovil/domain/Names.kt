package com.ziracode.madmovil.domain

import java.util.Locale

/**
 * Place names as people write them. The sources send many destinations in
 * capitals ("BARRIO DE LA PAZ"): shouting on a small screen. In mixed-case
 * text only long words in capitals change ("MADRID (Av. de América)"):
 * short ones may be acronyms ("EMT", "IFEMA").
 */
object Names {

    private val SPANISH = Locale.forLanguageTag("es")
    private val SMALL = setOf("de", "del", "la", "las", "el", "los", "y", "e", "a", "al", "en", "por", "con")
    private val ROMAN = Regex("^[IVXL]{1,4}$")

    fun tidy(text: String): String {
        if (text.none { it.isLetter() }) return text
        if (text.any { it.isLowerCase() }) return tidyShoutedWords(text)
        var first = true
        return text.split(' ').joinToString(" ") { word ->
            val out = when {
                word.isEmpty() -> word
                ROMAN.matches(word) -> word
                // Initials such as "C.C." or "S.A." stay as they are.
                word.contains('.') && word.count { it.isLetter() } <= 2 && word.length > 2 -> word
                !first && word.lowercase(SPANISH) in SMALL -> word.lowercase(SPANISH)
                else -> capitalizeParts(word)
            }
            if (word.isNotEmpty()) first = false
            out
        }
    }

    /** A run of 6+ capitals that is a whole word or part of one ("ALCOBENDAS-Hospital"). */
    private val SHOUTED = Regex("(?<!\\p{L})\\p{Lu}{6,}(?!\\p{L})")

    private fun tidyShoutedWords(text: String): String =
        SHOUTED.replace(text) { capitalizeParts(it.value) }

    /** "ALCALÁ-MECO" → "Alcalá-Meco", "C/MAYOR" → "C/Mayor", "CTRA.A2" → "Ctra.A2". */
    private fun capitalizeParts(word: String): String {
        val sb = StringBuilder(word.length)
        var start = true
        for (c in word) {
            if (c.isLetter()) {
                sb.append(if (start) c.titlecaseChar() else c.lowercaseChar())
                start = false
            } else {
                sb.append(c)
                start = c == '-' || c == '/' || c == '(' || c == '"' || c == '.'
            }
        }
        return sb.toString()
    }
}
