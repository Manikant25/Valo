package com.manikant.valo.buildlogic.regexcheck

/**
 * Where [IcuRegexRules] finds the patterns in one file's tokens: the string literals passed to
 * `Regex(…)`, `Pattern.compile(…)`, `"…".toRegex()` and this file's helper functions that turn a
 * `String` parameter into a `Regex`, plus the same-file `val`s those literals interpolate.
 */
internal object RegexSources {

    private const val PLACEHOLDER = "x"

    /** Every literal that ends up in a pattern, each once, in the order found. */
    fun patterns(tokens: List<Token>): Set<Token.Str> {
        val values = literalValues(tokens)
        val pending = ArrayDeque(patternLiterals(tokens, regexHelpers(tokens)))
        val seen = LinkedHashSet<Token.Str>()
        while (pending.isNotEmpty()) {
            val literal = pending.removeFirst()
            if (seen.add(literal)) {
                literal.parts.filterIsInstance<Part.Ref>().forEach { ref -> values[ref.name]?.let(pending::addAll) }
            }
        }
        return seen
    }

    /** A literal's text; any interpolated value reads as a plain letter. */
    fun text(literal: Token.Str) = literal.parts.joinToString("") {
        when (it) {
            is Part.Text -> it.text
            is Part.Ref -> PLACEHOLDER
        }
    }

    /** `val NAME = "…" + "…"`: the literals of every value written as string literals only. */
    private fun literalValues(tokens: List<Token>): Map<String, List<Token.Str>> {
        val values = mutableMapOf<String, List<Token.Str>>()
        tokens.forEachIndexed { index, token ->
            val name = (tokens.getOrNull(index + 1) as? Token.Word)?.text
            if (token.isWord("val") && name != null) {
                var at = index + 2
                if (tokens.getOrNull(at).isSym(':')) at += 2
                if (tokens.getOrNull(at).isSym('=')) {
                    literalChain(tokens, at + 1).takeIf { it.isNotEmpty() }?.let { values[name] = it }
                }
            }
        }
        return values
    }

    private fun literalChain(tokens: List<Token>, start: Int): List<Token.Str> {
        val chain = mutableListOf<Token.Str>()
        var at = start
        var literal = tokens.getOrNull(at) as? Token.Str
        while (literal != null) {
            chain += literal
            literal = if (tokens.getOrNull(at + 1).isSym('+')) tokens.getOrNull(at + 2) as? Token.Str else null
            at += 2
        }
        return chain
    }

    /** `fun words(pattern: String) = Regex("…$pattern…")`: calls to `words` pass a pattern too. */
    private fun regexHelpers(tokens: List<Token>): Set<String> = tokens.indices.mapNotNull { index ->
        val name = (tokens.getOrNull(index + 1) as? Token.Word)?.text
        val parameter = (tokens.getOrNull(index + 3) as? Token.Word)?.text
        val isHelper = tokens[index].isWord("fun") && tokens.getOrNull(index + 2).isSym('(') &&
            tokens.getOrNull(index + 4).isSym(':') && tokens.getOrNull(index + 5).isWord("String")
        if (!isHelper || name == null || parameter == null) return@mapNotNull null
        val end = (index + 1 until tokens.size).firstOrNull { tokens[it].isWord("fun") } ?: tokens.size
        val body = tokens.subList(index, end)
        name.takeIf {
            patternLiterals(body, emptySet()).any { literal -> literal.parts.any { it == Part.Ref(parameter) } }
        }
    }.toSet()

    private fun patternLiterals(tokens: List<Token>, helpers: Set<String>): List<Token.Str> {
        val literals = mutableListOf<Token.Str>()
        tokens.forEachIndexed { index, token ->
            val previous = tokens.getOrNull(index - 1)
            val opensCall = tokens.getOrNull(index + 1).isSym('(') && !previous.isWord("fun")
            val isPatternCall = (token.isWord("Regex") && !previous.isSym('.')) ||
                (token.isWord("compile") && previous.isSym('.') && tokens.getOrNull(index - 2).isWord("Pattern")) ||
                (token is Token.Word && token.text in helpers)
            when {
                opensCall && isPatternCall -> literals += arguments(tokens, index + 1)

                token.isWord("toRegex") && previous.isSym('.') -> (tokens.getOrNull(index - 2) as? Token.Str)
                    ?.let(literals::add)
            }
        }
        return literals
    }

    /** The string literals between the parenthesis at [open] and the one that closes it. */
    private fun arguments(tokens: List<Token>, open: Int): List<Token.Str> {
        var depth = 0
        val literals = mutableListOf<Token.Str>()
        for (token in tokens.subList(open, tokens.size)) {
            when {
                token.isSym('(') -> depth++
                token.isSym(')') -> depth--
                token is Token.Str -> literals += token
            }
            if (depth == 0) break
        }
        return literals
    }

    private fun Token?.isWord(text: String) = this is Token.Word && this.text == text

    private fun Token?.isSym(char: Char) = this is Token.Sym && this.char == char
}
