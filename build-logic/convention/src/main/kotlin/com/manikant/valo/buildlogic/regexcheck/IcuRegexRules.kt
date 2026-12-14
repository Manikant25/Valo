package com.manikant.valo.buildlogic.regexcheck

/**
 * Finds regular expressions that Android rejects although the JVM accepts them (issue #89).
 *
 * On Android, `java.util.regex` (and so Kotlin's `Regex`) runs on ICU, which needs every literal
 * `{` and `}` escaped. The JVM's engine lets an unescaped `}` through, so a JVM or Robolectric unit
 * test compiles such a pattern happily and the app crashes on the phone. ICU4J has no regex engine,
 * so the patterns can't be compiled the Android way off the device; instead this reads them as ICU
 * would and reports every brace that isn't escaped, a quantifier (`{2}`, `{1,3}`, `{4,}`) or part of
 * `\p{..}`, `\P{..}`, `\N{..}`, `\x{..}` or `\Q..\E`. Inside a character class a brace must be
 * escaped too: escaped braces mean the same to both engines, bare ones don't.
 *
 * Pure logic over source text, so it is unit-tested without Gradle; [CheckIcuRegexTask] runs it on
 * each module's Kotlin sources.
 */
object IcuRegexRules {

    private val QUANTIFIER = Regex("""\{\d+(?:,\d*)?\}""")
    private val ESCAPE_WITH_BRACES = setOf('p', 'P', 'N', 'x')

    /** One message per brace ICU would reject in [pattern]; empty when ICU accepts its braces. */
    fun braceProblems(pattern: String): List<String> {
        val problems = mutableListOf<String>()
        var index = 0
        var classDepth = 0
        while (index < pattern.length) {
            val char = pattern[index]
            val quantifier = if (char == '{' && classDepth == 0) quantifierAt(pattern, index) else null
            when {
                char == '[' -> classDepth++

                char == ']' && classDepth > 0 -> classDepth--

                (char == '{' && quantifier == null) || char == '}' -> {
                    val where = if (classDepth > 0) " in a character class" else ""
                    problems += "unescaped '$char' at index $index$where (write \\$char)"
                }
            }
            index = when {
                char == '\\' -> afterEscape(pattern, index)
                quantifier != null -> index + quantifier.length
                else -> index + 1
            }
        }
        return problems
    }

    /**
     * Problems in one Kotlin source file, as `line N: …`, for every pattern [RegexSources] finds.
     * An interpolated value from elsewhere is read as a plain letter.
     */
    fun check(source: String): List<String> = RegexSources.patterns(KotlinLexer(source).tokens()).flatMap { literal ->
        val text = RegexSources.text(literal)
        braceProblems(text).map { "line ${literal.line}: $it in \"$text\"" }
    }

    private fun quantifierAt(pattern: String, index: Int): String? =
        QUANTIFIER.find(pattern, index)?.takeIf { it.range.first == index }?.value

    private fun afterEscape(pattern: String, index: Int): Int {
        val next = pattern.getOrNull(index + 1)
        return when {
            next == 'Q' -> pattern.indexOf("\\E", index + 2).let { if (it < 0) pattern.length else it + 2 }

            next in ESCAPE_WITH_BRACES && pattern.getOrNull(index + 2) == '{' ->
                pattern.indexOf('}', index + 2).let { if (it < 0) pattern.length else it + 1 }

            else -> index + 2
        }
    }
}
