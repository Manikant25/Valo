package com.manikant.valo.core.data.assistant

import com.manikant.valo.domain.tools.GroupBy
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolExecutor
import com.manikant.valo.domain.tools.ToolLedger
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Valo Lite's answers (#243 QA-23, decision D4): with no model on the phone, a few plain questions
 * are answered by the app itself. [LiteRouter] picks the question's kind, the tools run directly,
 * and [LiteWriter] writes the answer from the result's own display strings, so every figure in it
 * is the tools' (grounded by construction, like the chat's template answer).
 *
 * The kinds: what was spent this month or last month, the top categories or payees of either, what
 * is due this month, and what's safe to spend. A question in any other words is left alone, and the
 * chat says honestly that it needs the model. A wrong total is worse than "I can't answer that yet".
 */
internal object LiteAnswers {

    /** A Lite answer: [text] for the chat, and the tool run it was written from. */
    data class Answer(val text: String, val run: ToolOutcome.Done)

    /** The answer to [question] over [ledger], or null when Lite can't answer it. */
    fun answer(question: String, ledger: ToolLedger): Answer? {
        val ask = LiteRouter.route(question) ?: return null
        val outcome = ToolExecutor(ledger).execute(ask.call) as? ToolOutcome.Done
        return outcome?.let { done -> LiteWriter.write(ask, done.json)?.let { Answer(it, done) } }
    }

    /** What the question asks, or null when it isn't one of Lite's kinds in words Lite knows. */
    fun route(question: String): Ask? = LiteRouter.route(question)

    enum class Kind { SPENT, TOP_CATEGORIES, TOP_PAYEES, DUES, SAFE }

    /** One of Lite's questions: its [kind], over this month or last month ([month], a range's wire name). */
    data class Ask(val kind: Kind, val month: String) {
        val call: ToolCall
            get() = when (kind) {
                Kind.SPENT -> spend(null)
                Kind.TOP_CATEGORIES -> spend(GroupBy.CATEGORY)
                Kind.TOP_PAYEES -> spend(GroupBy.MERCHANT)
                Kind.DUES -> ToolCall(ToolSchemas.GET_UPCOMING_DUES, args(listOf("range" to month)))
                Kind.SAFE -> ToolCall(ToolSchemas.GET_SAFE_TO_SPEND)
            }

        /** "this month" or "last month", as the answer says it. */
        val span: String get() = month.replace('_', ' ')

        private fun spend(group: GroupBy?): ToolCall {
            val pairs = listOfNotNull("range" to month, "view" to "spent", group?.let { "group_by" to it.wire })
            return ToolCall(ToolSchemas.GET_TOTAL_SPEND, args(pairs))
        }

        private fun args(pairs: List<Pair<String, String>>) =
            JsonObject(pairs.associate { (key, value) -> key to JsonPrimitive(value) })
    }
}
