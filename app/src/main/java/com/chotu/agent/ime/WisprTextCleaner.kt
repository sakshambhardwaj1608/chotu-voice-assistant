package com.chotu.agent.ime

/**
 * Wispr-Flow style fast offline dictation post-processor.
 * Cleans filler words, handles spoken punctuation, fixes spacing and capitalization
 * in under 1ms on any Android device.
 */
object WisprTextCleaner {

    private val fillerRegex = Regex(
        """\b(uh+|um+|uhh+|umm+|er+|ah+|you know|basically)\b""",
        RegexOption.IGNORE_CASE
    )

    private val spokenPunctuation: List<Pair<Regex, String>> = listOf(
        Regex("""\b(new line|next line|nayi line)\b""", RegexOption.IGNORE_CASE) to "\n",
        Regex("""\b(new paragraph)\b""", RegexOption.IGNORE_CASE) to "\n\n",
        Regex("""\b(full stop|period|poorn viram)\b""", RegexOption.IGNORE_CASE) to ".",
        Regex("""\b(question mark|sawal)\b""", RegexOption.IGNORE_CASE) to "?",
        Regex("""\b(exclamation mark|exclamation point)\b""", RegexOption.IGNORE_CASE) to "!",
        Regex("""\b(comma)\b""", RegexOption.IGNORE_CASE) to ",",
        Regex("""\b(colon)\b""", RegexOption.IGNORE_CASE) to ":"
    )

    fun clean(rawText: String, smartCleanup: Boolean = true): String {
        var text = rawText.trim()
        if (text.isEmpty()) return ""
        if (!smartCleanup) return text

        // 1. Replace spoken punctuation commands
        for ((pattern, symbol) in spokenPunctuation) {
            text = text.replace(pattern, symbol)
        }

        // 2. Remove speech disfluencies / filler words
        text = text.replace(fillerRegex, "")

        // 3. Normalize whitespace and punctuation spacing
        text = text.replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex("""\s+([.,?!:])"""), "$1")
            .replace(Regex("""([.,?!:])([^\s\n])"""), "$1 $2")
            .replace(Regex(""" *\n *"""), "\n")
            .trim()

        if (text.isEmpty()) return ""

        // 4. Capitalize start of text and after sentence endings
        val sb = StringBuilder(text.length)
        var capitalizeNext = true
        for (ch in text) {
            if (capitalizeNext && ch.isLetter()) {
                sb.append(ch.uppercaseChar())
                capitalizeNext = false
            } else {
                sb.append(ch)
                if (ch == '.' || ch == '?' || ch == '!' || ch == '\n') {
                    capitalizeNext = true
                } else if (!ch.isWhitespace()) {
                    capitalizeNext = false
                }
            }
        }

        // 5. Auto-add question mark for clear English/Hinglish questions if missing terminal punct
        var result = sb.toString().trim()
        val lower = result.lowercase()
        val lastChar = result.last()
        if (lastChar !in listOf('.', '?', '!', ',', ':')) {
            val isQuestion = lower.startsWith("what ") ||
                lower.startsWith("when ") ||
                lower.startsWith("where ") ||
                lower.startsWith("why ") ||
                lower.startsWith("how ") ||
                lower.startsWith("who ") ||
                lower.startsWith("can you ") ||
                lower.startsWith("kya ") ||
                lower.endsWith(" kya") ||
                lower.endsWith(" hai?")
            if (isQuestion) {
                result += "?"
            }
        }

        return result
    }
}
