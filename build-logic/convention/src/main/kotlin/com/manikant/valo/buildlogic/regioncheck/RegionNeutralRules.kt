package com.manikant.valo.buildlogic.regioncheck

import com.manikant.valo.buildlogic.regexcheck.KotlinLexer
import com.manikant.valo.buildlogic.regexcheck.Part
import com.manikant.valo.buildlogic.regexcheck.Token

/**
 * One deliberate exception to [RegionNeutralRules], with the reason and the milestone that removes it.
 * An allowance covers files whose path starts with one of [paths] (relative to the root, `/`
 * separated; empty means every checked file) and only the listed [identifiers] (whole code
 * identifiers, `Currency.INR` for a qualified one), [literals] (whole string literals or template
 * parts) or [words] (any identifier or literal word in those files).
 */
data class Allowance(
    val reason: String,
    val paths: List<String> = emptyList(),
    val identifiers: Set<String> = emptySet(),
    val literals: Set<String> = emptySet(),
    val words: Set<String> = emptySet(),
) {
    fun coversFile(path: String): Boolean = paths.isEmpty() || paths.any { path.startsWith(it) }
}

/**
 * The region-neutral core (PROJECT §4): nothing in `core:*` or `domain:*` main code may name an
 * India-only rail, bank, unit, currency or sender scheme. Those live in `:packs:india`. Comments
 * are free to give examples; identifiers and string literals are checked, case-insensitively,
 * word by word (`UPI_LITE`, `upiLite` and `"UPI Lite"` all contain the word `UPI`).
 *
 * Pure logic over source text, unit-tested without Gradle; [CheckRegionNeutralTask] runs it.
 */
object RegionNeutralRules {

    /** India-only words. Compared case-insensitively with whole words of identifiers and literals. */
    val INDIA_WORDS: Set<String> = setOf(
        "upi", "neft", "imps", "rtgs", "nach", "dlt", "umrn", "utr", "rrn", "rupay", "bhim", "npci",
        "hdfc", "hdfcbk", "icici", "icicib", "sbi", "kotak", "axisbk", "paytm", "phonepe",
        "paise", "paisa", "lakh", "lakhs", "crore", "crores", "inr", "rs", "kolkata", "fastag", "sebi", "aadhaar",
    )

    /** Symbols checked anywhere in a literal, not as words. */
    val INDIA_SYMBOLS: Set<String> = setOf("₹", "₨", "रु")

    /**
     * The explicit exceptions. Each says why it is still in the core and what removes it; keep
     * this list short.
     */
    val ALLOWLIST: List<Allowance> = listOf(
        Allowance(
            reason = "Money types and numbering styles: currencies (SG1) and lakh/crore grouping (SG5) " +
                "move into ISO 4217 and CLDR data.",
            paths = listOf("core/common/src/main/java/com/manikant/valo/core/common/money/"),
            words = setOf("inr", "rs", "paise", "paisa", "lakh", "crore"),
            literals = setOf("₹", "₨"),
        ),
        Allowance(
            reason = "The home currency and zone defaults until the profile holds them (SG1).",
            identifiers = setOf("Currency.INR"),
            literals = setOf("Asia/Kolkata"),
        ),
        Allowance(
            reason = "Persisted instrument types and ids: the generic PAYMENT_HANDLE / STORED_VALUE types " +
                "need a database migration (SG2 follow-up).",
            identifiers = setOf("UPI_HANDLE", "UPI_LITE", "UPI_LITE_WALLET"),
            literals = setOf("i-upi-"),
        ),
        Allowance(
            reason = "Design-system and money-UI previews and the UPI channel colour and label: the " +
                "\"instant\" channel with the pack's label replaces them (SG2 follow-up, SG5).",
            paths = listOf("core/designsystem/src/main/", "core/ui/src/main/"),
            words = setOf("upi", "inr"),
            literals = setOf("₹46,800", "+₹2,000", "₹"),
        ),
        Allowance(
            reason = "Generator v1 fixture files name their amounts `*_paise`; v2 writes minor units (SG1).",
            paths = listOf("core/data/src/main/java/com/manikant/valo/core/data/fixture/"),
            words = setOf("paise"),
        ),
        Allowance(
            reason = "Template answer text, until answers take rail names from the packs (S4).",
            paths = listOf("domain/engines/src/main/java/com/manikant/valo/domain/engines/TemplateAnswers.kt"),
            words = setOf("upi"),
        ),
    )

    private val WORD = Regex("""[\p{L}\p{N}]+""")
    private val CAMEL = Regex("""(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])""")

    /** Problems in one file, as `line N: …`; [path] is relative to the root, `/`-separated. */
    fun check(path: String, source: String, allowlist: List<Allowance> = ALLOWLIST): List<String> {
        val allowances = allowlist.filter { it.coversFile(path) }
        val tokens = KotlinLexer(source).tokens()
        return tokens.flatMapIndexed { index, token ->
            when (token) {
                is Token.Word -> identifierProblems(token, qualified(tokens, index), allowances)
                is Token.Str -> literalProblems(token, allowances)
                is Token.Sym -> emptyList()
            }
        }
    }

    private fun identifierProblems(word: Token.Word, qualified: String, allowances: List<Allowance>): List<String> {
        if (allowances.any { word.text in it.identifiers || qualified in it.identifiers }) return emptyList()
        val found = indiaWords(word.text.replace('_', ' ').split(CAMEL).joinToString(" "), allowances)
        return found.map { "line ${word.line}: identifier `${word.text}` names India-only `$it`" }
    }

    private fun literalProblems(literal: Token.Str, allowances: List<Allowance>): List<String> =
        literal.parts.filterIsInstance<Part.Text>().map { it.text }.flatMap { text ->
            val allowed = allowances.flatMap { it.literals }.filter { it in text }
            var rest = text
            allowed.sortedByDescending { it.length }.forEach { rest = rest.replace(it, " ") }
            val symbols = INDIA_SYMBOLS.filter { it in rest }
            (symbols + indiaWords(rest, allowances)).map {
                "line ${literal.line}: string \"${text.take(MAX_SHOWN)}\" names India-only `$it`"
            }
        }

    private fun indiaWords(text: String, allowances: List<Allowance>): List<String> =
        WORD.findAll(text).map { it.value.lowercase() }
            .filter { it in INDIA_WORDS && allowances.none { allowance -> it in allowance.words } }
            .distinct()
            .toList()

    /** `Currency.INR` for the word `INR` after `Currency.`; the word alone otherwise. */
    private fun qualified(tokens: List<Token>, index: Int): String {
        val dot = tokens.getOrNull(index - 1)
        val owner = tokens.getOrNull(index - 2)
        val word = (tokens[index] as Token.Word).text
        return if (dot is Token.Sym && dot.char == '.' && owner is Token.Word) "${owner.text}.$word" else word
    }

    private const val MAX_SHOWN = 60
}
