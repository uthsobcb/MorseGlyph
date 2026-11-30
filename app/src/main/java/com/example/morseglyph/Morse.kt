package com.example.morseglyph

/**
 * Text -> Morse code, as a list of timed light steps.
 *
 * International Morse timing (everything is a multiple of one "unit"):
 *   dot = 1 unit on, dash = 3 units on, gap inside a letter = 1 unit off,
 *   gap between letters = 3 units off, gap between words = 7 units off.
 */
object Morse {

    private val TABLE: Map<Char, String> = mapOf(
        'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..", 'E' to ".",
        'F' to "..-.", 'G' to "--.", 'H' to "....", 'I' to "..", 'J' to ".---",
        'K' to "-.-", 'L' to ".-..", 'M' to "--", 'N' to "-.", 'O' to "---",
        'P' to ".--.", 'Q' to "--.-", 'R' to ".-.", 'S' to "...", 'T' to "-",
        'U' to "..-", 'V' to "...-", 'W' to ".--", 'X' to "-..-", 'Y' to "-.--",
        'Z' to "--..",
        '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--", '4' to "....-",
        '5' to ".....", '6' to "-....", '7' to "--...", '8' to "---..", '9' to "----.",
        '.' to ".-.-.-", ',' to "--..--", '?' to "..--..", '\'' to ".----.", '!' to "-.-.--",
        '/' to "-..-.", '(' to "-.--.", ')' to "-.--.-", '&' to ".-...", ':' to "---...",
        ';' to "-.-.-.", '=' to "-...-", '+' to ".-.-.", '-' to "-....-", '_' to "..--.-",
        '"' to ".-..-.", '$' to "...-..-", '@' to ".--.-.",
    )

    private val REVERSE: Map<String, Char> = TABLE.entries.associate { it.value to it.key }

    /** ".-" -> 'A', or null if it is not a known code. */
    fun decode(code: String): Char? = REVERSE[code]

    /** One step of the light: on or off for [units] units. */
    class Step(
        val on: Boolean,
        val units: Int,
        /** For "on" steps: position of this dot/dash inside [Encoded.display]. Otherwise -1. */
        val displayIndex: Int,
        /** For "on" steps: the character this signal belongs to. */
        val letter: Char = ' ',
    )

    class Encoded(
        /** Readable Morse, e.g. ".... .. / - .... . .-. ." (letters split by a space, words by " / "). */
        val display: String,
        val steps: List<Step>,
        /** Characters that have no Morse code and were left out. */
        val skipped: String,
    ) {
        val totalUnits: Int get() = steps.sumOf { it.units }
    }

    fun encode(text: String): Encoded {
        val display = StringBuilder()
        val steps = ArrayList<Step>()
        val skipped = StringBuilder()
        var wordsWritten = 0

        for (word in text.trim().split(Regex("\\s+"))) {
            val letters = ArrayList<String>()
            val chars = ArrayList<Char>()
            for (ch in word.uppercase()) {
                val code = TABLE[ch]
                if (code != null) { letters += code; chars += ch }
                else if (ch !in skipped) skipped.append(ch)
            }
            if (letters.isEmpty()) continue

            if (wordsWritten > 0) {
                display.append(" / ")
                steps += Step(on = false, units = 7, displayIndex = -1)
            }
            wordsWritten++

            letters.forEachIndexed { letterIndex, code ->
                if (letterIndex > 0) {
                    display.append(' ')
                    steps += Step(on = false, units = 3, displayIndex = -1)
                }
                code.forEachIndexed { symbolIndex, symbol ->
                    if (symbolIndex > 0) steps += Step(on = false, units = 1, displayIndex = -1)
                    display.append(symbol)
                    steps += Step(on = true, units = if (symbol == '-') 3 else 1, displayIndex = display.length - 1, letter = chars[letterIndex])
                }
            }
        }
        return Encoded(display.toString(), steps, skipped.toString())
    }

    /** Milliseconds per unit for a speed in words per minute (the standard "PARIS" formula). */
    fun unitMs(wpm: Int): Long = 1200L / wpm.coerceAtLeast(1)
}
