package com.manikant.valo.ai.assistant

/**
 * The grounding check while an answer streams (#274), so a long answer isn't shown, read and then
 * wiped. Each number is checked as soon as it is written: until then the stream holds back at its
 * first digit, and a number from nowhere stops the stream there. The answer is then what came
 * before that number's sentence ([keepBefore]) when there is any; only a miss in the first
 * sentence retracts it and asks again, as the finished-answer check always did.
 */
internal class StreamCheck(sources: List<String>) {

    private val allowed = GroundingChecker.allowed(sources)

    /** How much of [text] (the answer so far) can be shown, and where a number from nowhere starts. */
    fun inspect(text: String, complete: Boolean): Inspection {
        val stop = GroundingChecker.found(text).asSequence()
            .filterNot { listMarker(text, it.range) }
            .firstOrNull { (!complete && stillWriting(text, it.range)) || it.values.none { value -> value in allowed } }
            ?: return Inspection(text.length, bad = null)
        val bad = complete || !stillWriting(text, stop.range)
        return Inspection(stop.range.first, bad = if (bad) stop.range.first else null)
    }

    /** A number at the very end, or followed only by a separator, may still grow: "₹4" may become "₹4,024". */
    private fun stillWriting(text: String, range: IntRange): Boolean {
        val rest = text.substring(range.last + 1)
        return rest.isEmpty() || (rest.length == 1 && rest[0] in SEPARATORS)
    }

    /** A numbered list's "4." at the start of a line: not a figure. */
    private fun listMarker(text: String, range: IntRange): Boolean {
        val lineStart = text.lastIndexOf('\n', range.first - 1) + 1
        val after = text.getOrNull(range.last + 1)
        val then = text.getOrNull(range.last + 2)
        val markerEnd = (after == '.' || after == ')') && (then == null || then.isWhitespace())
        return markerEnd && text.substring(lineStart, range.first).isBlank()
    }

    companion object {
        private const val SEPARATORS = ".,'’  "

        /**
         * [text] before the sentence that holds [bad], or null when nothing whole comes before it
         * (the miss is in the first sentence). A sentence ends at `.`, `!` or `?` before a space, or
         * at a line break (a list item, a table row).
         */
        fun keepBefore(text: String, bad: Int): String? {
            var boundary = 0
            for (i in 0 until bad) if (endsSentence(text, i)) boundary = i + 1
            return text.substring(0, boundary).trim().takeIf { kept -> kept.any(Char::isLetter) }
        }

        /**
         * [text] cut back to its last whole sentence, for an answer that hit the token ceiling
         * mid-sentence. An answer that already ends a sentence, a list item or a table row is kept.
         */
        fun wholeSentences(text: String): String {
            val trimmed = text.trimEnd()
            if (trimmed.isEmpty() || endsCleanly(trimmed)) return trimmed
            return keepBefore(trimmed, trimmed.length) ?: trimmed
        }

        private fun endsSentence(text: String, i: Int): Boolean =
            text[i] == '\n' || (text[i] in ".!?" && text.getOrNull(i + 1)?.isWhitespace() == true)

        private fun endsCleanly(text: String): Boolean {
            val last = text.lines().last().trim()
            return text.last() in ".!?…)\"'*|`" || LIST_ITEM.matches(last)
        }

        private val LIST_ITEM = Regex("""^(?:[-*+]|\d{1,3}[.)])\s.*""")
    }
}

/** What [StreamCheck.inspect] found: show up to [showable]; [bad] is where a number from nowhere starts. */
internal data class Inspection(val showable: Int, val bad: Int?)
