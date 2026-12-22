package com.chotu.agent.tts

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale

/**
 * Fast offline English Grapheme-to-Phoneme (G2P) converter producing Misaki-compatible IPA
 * token IDs for Chotu-TTS v0.3.
 */
class EnglishG2p(context: Context) {

    private val vocab: Map<Char, Int>
    private val dict: HashMap<String, String>

    init {
        val vocabJson = context.assets.open("chotu_tts/vocab.json").bufferedReader().use { it.readText() }
        val jsonObj = JSONObject(vocabJson)
        val vMap = HashMap<Char, Int>(jsonObj.length())
        val keys = jsonObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.length == 1) {
                vMap[k[0]] = jsonObj.getInt(k)
            }
        }
        vocab = vMap

        val dMap = HashMap<String, String>(90000)
        context.assets.open("chotu_tts/en_ipa_dict.tsv").use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    val tab = line.indexOf('\t')
                    if (tab > 0 && tab + 1 < line.length) {
                        dMap[line.substring(0, tab)] = line.substring(tab + 1)
                    }
                    line = reader.readLine()
                }
            }
        }
        dict = dMap
    }

    fun textToPhonemeIds(rawText: String): LongArray {
        val text = normalizeText(rawText)
        if (text.isEmpty()) return longArrayOf(0L, 0L)

        val ipaBuilder = StringBuilder()
        val tokens = Regex("""[a-zA-Z']+|[0-9]+|[.,!?;:]""").findAll(text)

        for (match in tokens) {
            val tok = match.value
            when {
                tok.length == 1 && tok[0] in charArrayOf('.', ',', '!', '?', ';', ':') -> {
                    ipaBuilder.append(tok)
                }
                tok[0].isDigit() -> {
                    val spoken = numberToWords(tok)
                    for (word in spoken.split(' ')) {
                        if (word.isNotEmpty()) {
                            if (ipaBuilder.isNotEmpty() && ipaBuilder.last() != ' ') ipaBuilder.append(' ')
                            ipaBuilder.append(wordToIpa(word))
                        }
                    }
                }
                else -> {
                    if (ipaBuilder.isNotEmpty() && ipaBuilder.last() != ' ') ipaBuilder.append(' ')
                    ipaBuilder.append(wordToIpa(tok))
                }
            }
        }

        val ids = ArrayList<Long>(ipaBuilder.length + 2)
        ids.add(0L) // BOS
        for (i in 0 until ipaBuilder.length) {
            val ch = ipaBuilder[i]
            val id = vocab[ch]
            if (id != null) {
                ids.add(id.toLong())
            }
        }
        ids.add(0L) // EOS
        return ids.toLongArray()
    }

    private fun wordToIpa(word: String): String {
        val lower = word.lowercase(Locale.ROOT)
        dict[lower]?.let { return it }

        // Strip plural / possessive / past suffix and try root lookup
        if (lower.endsWith("'s") && lower.length > 2) {
            dict[lower.dropLast(2)]?.let { return "${it}z" }
        }
        if (lower.endsWith("s") && lower.length > 3) {
            dict[lower.dropLast(1)]?.let { return "${it}z" }
        }
        if (lower.endsWith("ed") && lower.length > 4) {
            dict[lower.dropLast(2)]?.let { return "${it}d" }
        }
        if (lower.endsWith("ing") && lower.length > 5) {
            dict[lower.dropLast(3)]?.let { return "${it}ɪŋ" }
        }

        return fallbackPhonemize(lower)
    }

    /**
     * Lightweight rule-based English/Hinglish G2P fallback for unseen names & words.
     */
    private fun fallbackPhonemize(w: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < w.length) {
            val rem = w.substring(i)
            when {
                rem.startsWith("sh") -> { sb.append("ʃ"); i += 2 }
                rem.startsWith("ch") -> { sb.append("ʧ"); i += 2 }
                rem.startsWith("th") -> { sb.append("θ"); i += 2 }
                rem.startsWith("ph") -> { sb.append("f"); i += 2 }
                rem.startsWith("ng") -> { sb.append("ŋ"); i += 2 }
                rem.startsWith("oo") -> { sb.append("u"); i += 2 }
                rem.startsWith("ee") -> { sb.append("i"); i += 2 }
                rem.startsWith("ai") -> { sb.append("A"); i += 2 }
                rem.startsWith("ay") -> { sb.append("A"); i += 2 }
                rem.startsWith("ou") -> { sb.append("W"); i += 2 }
                rem.startsWith("ow") -> { sb.append("W"); i += 2 }
                else -> {
                    val mapped = when (w[i]) {
                        'a' -> "ɑ"
                        'b' -> "b"
                        'c' -> "k"
                        'd' -> "d"
                        'e' -> "ɛ"
                        'f' -> "f"
                        'g' -> "ɡ"
                        'h' -> "h"
                        'i' -> "ɪ"
                        'j' -> "ʤ"
                        'k' -> "k"
                        'l' -> "l"
                        'm' -> "m"
                        'n' -> "n"
                        'o' -> "O"
                        'p' -> "p"
                        'q' -> "k"
                        'r' -> "ɹ"
                        's' -> "s"
                        't' -> "t"
                        'u' -> "u"
                        'v' -> "v"
                        'w' -> "w"
                        'x' -> "ks"
                        'y' -> "j"
                        'z' -> "z"
                        else -> ""
                    }
                    sb.append(mapped)
                    i += 1
                }
            }
        }
        return sb.toString()
    }

    private fun normalizeText(raw: String): String {
        return raw
            .replace("&", " and ")
            .replace("%", " percent ")
            .replace("@", " at ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun numberToWords(numStr: String): String {
        val n = numStr.toIntOrNull() ?: return numStr.map { digitWord(it) }.joinToString(" ")
        if (n < 0 || n > 9999) return numStr.map { digitWord(it) }.joinToString(" ")
        if (n == 0) return "zero"

        val ones = arrayOf(
            "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
            "seventeen", "eighteen", "nineteen"
        )
        val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

        val parts = ArrayList<String>()
        var rem = n
        if (rem >= 1000) {
            parts.add(ones[rem / 1000])
            parts.add("thousand")
            rem %= 1000
        }
        if (rem >= 100) {
            parts.add(ones[rem / 100])
            parts.add("hundred")
            rem %= 100
        }
        if (rem >= 20) {
            parts.add(tens[rem / 10])
            if (rem % 10 != 0) parts.add(ones[rem % 10])
        } else if (rem > 0) {
            parts.add(ones[rem])
        }
        return parts.joinToString(" ")
    }

    private fun digitWord(c: Char): String = when (c) {
        '0' -> "zero"
        '1' -> "one"
        '2' -> "two"
        '3' -> "three"
        '4' -> "four"
        '5' -> "five"
        '6' -> "six"
        '7' -> "seven"
        '8' -> "eight"
        '9' -> "nine"
        else -> ""
    }
}
