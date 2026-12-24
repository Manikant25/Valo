package com.manikant.valo.ai.assistant

/**
 * Reads the answer out of a reply written as `{"answer": "…"}` while it is still arriving, so it
 * can stream (#169). On the phone the model writes its answers this way after a tool result too,
 * not only in the constrained tool-pick turn: LiteRT-LM did on every answer turn measured, so
 * [ToolCallParser.mayBeCall] held each one back until the turn ended and the user saw nothing
 * until the whole answer was done.
 *
 * Only the string's characters are returned: the escapes decoded once they are complete, and
 * nothing from its closing quote on. Whatever this returns for a reply is a prefix of what it
 * returns once more of the reply has arrived, so the difference can be sent as the next piece.
 */
internal object JsonAnswerStream {

    private val OPENING = Regex("""^\s*\{\s*"${ReplySchema.ANSWER}"\s*:\s*"""")

    private const val UNICODE_DIGITS = 4
    private const val HEX = 16

    /**
     * The answer so far in [reply], without its leading spaces; null when [reply] doesn't start
     * as an answer object (yet).
     */
    fun valueSoFar(reply: CharSequence): String? {
        val opening = OPENING.find(reply) ?: return null
        val value = StringBuilder()
        var i = opening.range.last + 1
        while (i < reply.length && reply[i] != '"') {
            if (reply[i] == '\\') {
                val escape = escape(reply, i) ?: break
                value.append(escape.char)
                i += escape.length
            } else {
                value.append(reply[i])
                i++
            }
        }
        // Half of a surrogate pair waits for its other half.
        if (value.isNotEmpty() && value.last().isHighSurrogate()) value.setLength(value.length - 1)
        return value.toString().trimStart()
    }

    private class Escape(val char: Char, val length: Int)

    /** The escape starting at [start] (a backslash) in [reply]; null when it hasn't all arrived. */
    private fun escape(reply: CharSequence, start: Int): Escape? = when (val code = reply.getOrNull(start + 1)) {
        null -> null
        'u' -> unicode(reply, start)
        else -> Escape(simple(code), 2)
    }

    /** A `\uXXXX` escape at [start]; null until its four digits are there. */
    private fun unicode(reply: CharSequence, start: Int): Escape? {
        val end = start + 2 + UNICODE_DIGITS
        if (end > reply.length) return null
        val char = reply.subSequence(start + 2, end).toString().toIntOrNull(HEX)?.toChar() ?: '?'
        return Escape(char, end - start)
    }

    private fun simple(code: Char): Char = when (code) {
        'n' -> '\n'
        't' -> '\t'
        'r' -> '\r'
        'b' -> '\b'
        'f' -> '\u000C'
        else -> code // \" \\ \/ and anything unknown: the character itself.
    }
}
