package com.manikant.valo.buildlogic.regexcheck

/** A token of Kotlin source, as far as [IcuRegexRules] needs one. */
internal sealed interface Token {
    val line: Int

    data class Word(val text: String, override val line: Int) : Token

    data class Sym(val char: Char, override val line: Int) : Token

    /** A string literal, with its escapes resolved; [line] is where it starts. */
    class Str(val parts: List<Part>, override val line: Int) : Token
}

/** A piece of a string literal. */
internal sealed interface Part {
    data class Text(val text: String) : Part

    /** A template: `$name` or `${name}` gives the name; any other `${…}` expression gives `null`. */
    data class Ref(val name: String?) : Part
}

/**
 * Splits Kotlin source into words, symbols and string literals, skipping comments and character
 * literals, so a `Regex(` or a quote inside either is never mistaken for code. Raw strings
 * (`"""…"""`), escapes and string templates (including nested strings inside `${…}`) are read the
 * way the compiler reads them.
 */
@Suppress("TooManyFunctions") // One small function per kind of token reads better than a few long ones.
internal class KotlinLexer(private val source: String) {

    private var position = 0
    private var line = 1

    fun tokens(): List<Token> {
        val tokens = mutableListOf<Token>()
        while (position < source.length) next()?.let(tokens::add)
        return tokens
    }

    private fun next(): Token? {
        val char = source[position]
        return when {
            source.startsWith("//", position) -> skipUntil("\n").let { null }

            source.startsWith("/*", position) -> skipBlockComment().let { null }

            source.startsWith("\"\"\"", position) -> rawString()

            char == '"' -> string()

            char == '\'' -> skipCharLiteral().let { null }

            char == '`' -> Token.Word(quotedName(), line)

            char.isJavaIdentifierStart() -> Token.Word(identifier(), line)

            else -> {
                advance()
                if (char.isWhitespace()) null else Token.Sym(char, line)
            }
        }
    }

    private fun advance(count: Int = 1) {
        repeat(count) {
            if (position < source.length && source[position] == '\n') line++
            position++
        }
    }

    private fun skipUntil(end: String) {
        while (position < source.length && !source.startsWith(end, position)) advance()
    }

    /** Kotlin block comments nest. */
    private fun skipBlockComment() {
        var depth = 0
        do {
            when {
                source.startsWith("/*", position) -> depth++.also { advance(2) }
                source.startsWith("*/", position) -> depth--.also { advance(2) }
                else -> advance()
            }
        } while (depth > 0 && position < source.length)
    }

    private fun skipCharLiteral() {
        advance()
        if (source.getOrNull(position) == '\\') advance()
        advance()
        skipUntil("'")
        advance()
    }

    private fun identifier(): String {
        val start = position
        while (position < source.length && source[position].isJavaIdentifierPart()) advance()
        return source.substring(start, position)
    }

    private fun quotedName(): String {
        advance()
        val start = position
        skipUntil("`")
        return source.substring(start, position).also { advance() }
    }

    private fun rawString(): Token.Str {
        val startLine = line
        val parts = Parts()
        advance(RAW_QUOTES)
        while (position < source.length) {
            if (source.startsWith("\"\"\"", position)) {
                // `""""` ends with the last three quotes; any before them are text.
                while (source.getOrNull(position + RAW_QUOTES) == '"') parts.text('"').also { advance() }
                advance(RAW_QUOTES)
                break
            }
            if (!template(parts)) parts.text(source[position]).also { advance() }
        }
        return Token.Str(parts.build(), startLine)
    }

    private fun string(): Token.Str {
        val startLine = line
        val parts = Parts()
        advance()
        while (position < source.length && source[position] != '"') {
            when {
                source[position] == '\\' -> parts.text(escape())
                !template(parts) -> parts.text(source[position]).also { advance() }
            }
        }
        advance()
        return Token.Str(parts.build(), startLine)
    }

    private fun escape(): Char {
        val char = source.getOrNull(position + 1) ?: '\\'
        if (char == 'u') {
            val code = source.substring(position + 2, (position + UNICODE_ESCAPE).coerceAtMost(source.length))
            advance(UNICODE_ESCAPE)
            return code.toIntOrNull(HEX)?.toChar() ?: '?'
        }
        advance(2)
        return ESCAPES[char] ?: char
    }

    /** Reads a `$name` or `${…}` template at the current position; `false` when there is none. */
    private fun template(parts: Parts): Boolean {
        val next = source.getOrNull(position + 1)
        val ref = when {
            source[position] != '$' -> null
            next == '{' -> advance(2).let { expression() }
            next != null && (next.isLetter() || next == '_') -> advance().let { identifier() }
            else -> null
        }
        ref?.let { parts.ref(it.takeIf { name -> name.isNotEmpty() && name.all(Char::isJavaIdentifierPart) }) }
        return ref != null
    }

    /** The text of a `${…}` expression, after its `${`; nested braces and strings are skipped. */
    private fun expression(): String {
        val start = position
        var depth = 1
        while (position < source.length) {
            when {
                source.startsWith("\"\"\"", position) -> rawString()
                source[position] == '"' -> string()
                source[position] == '{' -> depth++.also { advance() }
                source[position] == '}' -> depth--.also { advance() }
                else -> advance()
            }
            if (depth == 0) break
        }
        return source.substring(start, position - 1).trim()
    }

    private class Parts {
        private val parts = mutableListOf<Part>()
        private val text = StringBuilder()

        fun text(char: Char) {
            text.append(char)
        }

        fun ref(name: String?) {
            flush()
            parts += Part.Ref(name)
        }

        fun build(): List<Part> = flush().let { parts.toList() }

        private fun flush() {
            if (text.isNotEmpty()) parts += Part.Text(text.toString())
            text.clear()
        }
    }

    private companion object {
        const val RAW_QUOTES = 3
        const val UNICODE_ESCAPE = 6
        const val HEX = 16
        val ESCAPES = mapOf('n' to '\n', 't' to '\t', 'r' to '\r', 'b' to '\b')
    }
}
