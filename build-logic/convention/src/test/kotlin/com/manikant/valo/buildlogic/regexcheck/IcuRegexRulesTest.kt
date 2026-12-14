package com.manikant.valo.buildlogic.regexcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IcuRegexRulesTest {

    private val q = "\"\"\""

    private fun ok(pattern: String) = assertEquals(pattern, emptyList<String>(), IcuRegexRules.braceProblems(pattern))

    private fun rejected(pattern: String, count: Int = 1) =
        assertEquals(pattern, count, IcuRegexRules.braceProblems(pattern).size)

    @Test
    fun `the playground's template pattern from issue 89 is rejected, its escaped form accepted`() {
        // `}}` and the `}` closing `{name}`: the JVM accepts both, ICU neither.
        rejected("""\{\{|}}|\{(\w+)}""", count = 3)
        ok("""\{\{|\}\}|\{(\w+)\}""")
    }

    @Test
    fun `quantifiers and escapes that take braces are fine`() {
        ok("""^[0-9]{4}$""")
        ok("""\d{1,2}(?:,\d{2})*,\d{3}""")
        ok("""[A-Za-z0-9-]{4,}""")
        ok("""[^\p{L}\p{N}&]+""")
        ok("""\P{Lu}\x{20B9}\N{RUPEE SIGN}""")
        ok("""\Q{literal}\E""")
        ok("""\\{2}""")
    }

    @Test
    fun `a brace that is not a quantifier is rejected`() {
        rejected("""\d{a}""", count = 2)
        rejected("""\d{,3}""", count = 2)
        rejected("""^{""")
        rejected("""a}""")
    }

    @Test
    fun `a bare brace inside a character class is rejected`() {
        rejected("""[{}]""", count = 2)
        ok("""[\{\}]""")
        ok("""[\p{L}\d]""")
    }

    @Test
    fun `sources are checked where a Regex is made`() {
        val source = """
            private val GOOD = Regex($q\{\{|\}\}$q)
            private val BAD = Regex($q\{(\w+)}$q, RegexOption.IGNORE_CASE)
            val compiled = java.util.regex.Pattern.compile("a}")
            val converted = "b}".toRegex()
        """.trimIndent()

        val problems = IcuRegexRules.check(source)

        assertEquals(problems.joinToString("\n"), 3, problems.size)
        assertTrue(problems[0].startsWith("line 2: unescaped '}'"))
        assertTrue(problems[1].startsWith("line 3:"))
        assertTrue(problems[2].startsWith("line 4:"))
    }

    @Test
    fun `regular strings are read with their escapes`() {
        assertEquals(emptyList<String>(), IcuRegexRules.check("""val ok = Regex("\\{\\d{2}\\}\"")"""))
        assertEquals(1, IcuRegexRules.check("""val bad = Regex("\\{x}")""").size)
    }

    @Test
    fun `interpolated values and concatenations from the same file are checked`() {
        val source = """
            private const val NUMBER = $q\d{1,2}$q
            private const val TOKEN = $q\{name}$q
            private val A = Regex(${q}x${'$'}NUMBER$q + "(?:${'$'}{TOKEN})")
        """.trimIndent()

        val problems = IcuRegexRules.check(source)

        assertEquals(problems.joinToString("\n"), 1, problems.size)
        assertTrue(problems.single().startsWith("line 2:"))
    }

    @Test
    fun `a helper that turns its String parameter into a Regex has its calls checked`() {
        val source = """
            fun words(pattern: String) = Regex($q(?<![a-z])(?:${'$'}pattern)$q, RegexOption.IGNORE_CASE)
            val GOOD = words("upi|imps")
            val BAD = words("a}")
            fun unrelated(text: String) = text.length
            val ignored = unrelated("{")
        """.trimIndent()

        val problems = IcuRegexRules.check(source)

        assertEquals(problems.joinToString("\n"), 1, problems.size)
        assertTrue(problems.single().startsWith("line 3:"))
    }

    @Test
    fun `strings that are not patterns, comments and char literals are ignored`() {
        val source = """
            // Regex("}")
            /* Regex("}") /* nested */ Regex("}") */
            val template = "Hello {name}"
            val brace = '"'
            val quote = '\''
            val format = String.format("{%s}", "x")
            val after = Regex("ok")
        """.trimIndent()

        assertEquals(emptyList<String>(), IcuRegexRules.check(source))
    }
}
