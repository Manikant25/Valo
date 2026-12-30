package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.common.money.Currency

/**
 * An answer's Markdown as words worth hearing (#304, read aloud). The answer on screen is
 * Markdown, which a speech engine would read symbol by symbol:
 *
 * - Formatting goes (bold, italics, code, headings, quotes, rules); a link or image keeps its text.
 * - List items, headings and table rows end with a full stop, so the voice pauses between them.
 * - A table reads row by row as "Header: cell, Header: cell."
 * - Amounts say their currency in words, after the number as people say it: "₹1,250" is
 *   "1,250 rupees", "−$12.50" is "minus 12 dollars and 50 cents", "₹1.2L" is "1.2 lakh rupees".
 *   Symbols ("₹", "Rs.", "$", "€", "£"…) and ISO codes ("INR 500", "500 EUR") both count.
 * - "·" pauses, a spaced dash between two values reads "to", and emoji are dropped.
 *
 * English only, like the answers.
 */
internal object SpeakableText {

    fun of(markdown: String): String {
        val sentences = mutableListOf<String>()
        val lines = markdown.replace("\r\n", "\n").lines()
        var index = 0
        while (index < lines.size) {
            val line = lines[index].trim()
            when {
                line.startsWith("|") -> {
                    val table = lines.drop(index).takeWhile { it.trim().startsWith("|") }
                    sentences += tableSentences(table)
                    index += table.size
                    continue
                }

                line.startsWith("```") || line.isEmpty() || RULE.matches(line) -> Unit

                else -> blockSentence(line)?.let { sentences += it }
            }
            index++
        }
        return sentences.joinToString(" ") { words(it) }.replace(SPACES, " ").trim()
    }

    /** A heading, list item or quote loses its marker and ends with a stop; a plain line stays as it is. */
    private fun blockSentence(line: String): String? {
        val marker = BLOCK_MARKER.find(line)
        val text = inline(if (marker != null) line.substring(marker.range.last + 1) else line).trim()
        if (text.isEmpty()) return null
        return if (marker != null) stopped(text) else text
    }

    private fun tableSentences(rows: List<String>): List<String> {
        val cells = rows.map { row -> row.trim().trim('|').split('|').map { inline(it).trim() } }
        val header = cells.first()
        val body = cells.drop(1).filterNot { row -> row.all { it.isEmpty() || TABLE_SEPARATOR.matches(it) } }
        if (body.isEmpty()) return listOf(stopped(header.filter(String::isNotEmpty).joinToString(", ")))
        return body.map { row ->
            val parts = row.mapIndexedNotNull { column, cell ->
                val name = header.getOrNull(column).orEmpty()
                when {
                    cell.isEmpty() -> null
                    name.isEmpty() -> cell
                    else -> "$name: $cell"
                }
            }
            stopped(parts.joinToString(", "))
        }
    }

    /** Inline Markdown removed: links and images keep their text, emphasis and code marks go. */
    private fun inline(text: String): String = text
        .replace(IMAGE_OR_LINK, "$1")
        .replace("**", "")
        .replace("__", "")
        .replace("~~", "")
        .replace("`", "")
        .replace(UNDERSCORE_EMPHASIS, "$1")
        .replace(ASTERISK, "")

    /** Amounts in words and symbols the voice would stumble on. */
    private fun words(sentence: String): String = sentence
        // A marker that isn't a currency ("ATM 500") leaves the text as it was.
        .replace(PREFIXED_AMOUNT) { match ->
            val (sign, marker, number, scale) = match.destructured
            unitFor(marker)?.let { spokenAmount(sign, number, scale, it) } ?: match.value
        }
        .replace(SUFFIXED_AMOUNT) { match ->
            val (sign, number, scale, code) = match.destructured
            unitFor(code)?.let { spokenAmount(sign, number, scale, it) } ?: match.value
        }
        .replace(RANGE_DASH, " to ")
        .replace("—", ", ")
        .replace(" · ", ", ")
        .replace("·", ", ")
        .replace("→", " to ")
        .replace(" & ", " and ")
        .replace("≈", "about ")
        .filterNot(::isEmojiPart)

    private fun spokenAmount(sign: String, number: String, scale: String, currency: Currency): String {
        val minus = if (sign.isNotEmpty()) "minus " else ""
        val scaleWord = SCALES[scale.trim()]
        val whole = number.substringBefore('.')
        val fraction = number.substringAfter('.', "")
        val minorUnit = currency.minorUnit
        return when {
            scaleWord != null -> "$minus$number $scaleWord ${currency.majorUnit.plural}"

            fraction.isNotEmpty() && minorUnit != null && fraction.trimEnd('0').isNotEmpty() -> {
                val minor = fraction.padEnd(currency.minorDigits, '0').take(currency.minorDigits).trimStart('0')
                val minorCount = minor.toULongOrNull() ?: 0uL
                "$minus$whole ${currency.majorUnit.forCount(count(whole))} and $minor ${minorUnit.forCount(minorCount)}"
            }

            fraction.isNotEmpty() && fraction.trimEnd('0').isEmpty() ->
                "$minus$whole ${currency.majorUnit.forCount(count(whole))}"

            else -> "$minus$number ${currency.majorUnit.forCount(count(whole))}"
        }
    }

    private fun count(whole: String): ULong = whole.replace(",", "").toULongOrNull() ?: 0uL

    /** The currency a marker names: a symbol from [SYMBOLS], or an ISO code with English names. */
    private fun unitFor(marker: String): Currency? {
        SYMBOLS[marker]?.let { return Currency.forCode(it) }
        return Currency.forCode(marker)?.takeIf { it.majorUnit.plural != it.code }
    }

    private fun stopped(text: String): String = if (text.last() in ".!?:") text else "$text."

    /** Emoji and their joiners and variation selectors; currency symbols are a different type and stay. */
    private fun isEmojiPart(char: Char): Boolean = Character.isSurrogate(char) ||
        Character.getType(char) == Character.OTHER_SYMBOL.toInt() ||
        char == '\u200D' ||
        char == '\uFE0F'

    /**
     * Printed currency symbols and the currency each is read as. A symbol several currencies share
     * reads as its best-known one's unit ("$" is dollars, "£" pounds), which names them all.
     */
    private val SYMBOLS: Map<String, String> = mapOf(
        "₹" to "INR", "Rs." to "INR", "Rs" to "INR", "US$" to "USD", "$" to "USD", "€" to "EUR",
        "£" to "GBP", "¥" to "JPY", "A$" to "AUD", "CA$" to "CAD", "C$" to "CAD", "HK$" to "HKD",
        "S$" to "SGD", "NZ$" to "NZD", "MX$" to "MXN", "R$" to "BRL", "CN¥" to "CNY", "E£" to "EGP",
        "₩" to "KRW", "₦" to "NGN", "₱" to "PHP", "₪" to "ILS", "฿" to "THB", "₺" to "TRY", "₫" to "VND",
        "৳" to "BDT", "zł" to "PLN", "RM" to "MYR", "Rp" to "IDR", "KSh" to "KES",
    )

    private val SCALES = mapOf(
        "L" to "lakh", "lakh" to "lakh", "Cr" to "crore", "crore" to "crore",
        "K" to "thousand", "k" to "thousand", "thousand" to "thousand",
        "M" to "million", "mn" to "million", "million" to "million",
        "B" to "billion", "bn" to "billion", "billion" to "billion",
    )

    private const val NUMBER = """(\d[\d,]*(?:\.\d+)?)"""
    private const val SCALE = """((?:\s?(?:lakh|crore|thousand|million|billion|Cr|L|K|k|M|mn|B|bn))?)(?![\p{L}\p{N}])"""

    /** A minus right against the amount: "−₹500". A spaced dash is a range ("₹500 – ₹900"). */
    private const val SIGN = """([−-]?)"""

    /** Longer symbols first, so "US$" wins over "$"; then any ISO code. */
    private val MARKER = SYMBOLS.keys
        .sortedByDescending { it.length }
        .joinToString("|", postfix = "|[A-Z]{3}") { Regex.escape(it) }

    private val PREFIXED_AMOUNT = Regex("""(?<![\p{L}\p{N}])$SIGN($MARKER)\s?$NUMBER$SCALE""")
    private val SUFFIXED_AMOUNT = Regex("""(?<![\p{L}\p{N}.,])$SIGN$NUMBER$SCALE\s?([A-Z]{3})(?![\p{L}\p{N}])""")

    private val BLOCK_MARKER = Regex("""^(?:#{1,6}\s+|[-*+]\s+|\d+[.)]\s+|>\s*)""")
    private val RULE = Regex("""^(?:-{3,}|\*{3,}|_{3,})$""")
    private val TABLE_SEPARATOR = Regex("""^:?-{2,}:?$""")
    private val IMAGE_OR_LINK = Regex("""!?\[([^\]]*)]\([^)]*\)""")
    private val UNDERSCORE_EMPHASIS = Regex("""(?<![\p{L}\p{N}])_(.+?)_(?![\p{L}\p{N}])""")
    private val ASTERISK = Regex("""\*""")
    private val RANGE_DASH = Regex("""\s[–-]\s""")
    private val SPACES = Regex("""\s+""")
}
