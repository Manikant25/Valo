package com.manikant.valo.domain.tools

import com.manikant.valo.core.model.Goal

/**
 * A goal a question names ("If I cut dining out by 20%, what happens to the emergency fund?").
 * [QuestionTerms.apply] gives its id to a call that takes a goal and names none.
 *
 * The model knows the ids from the snapshot and uses them for "how is the laptop fund doing", but
 * on a what-if cut it left `goal_id` out (#165): the bank's examples can't carry goal ids (they
 * differ per user), and it copied the examples it was shown. Saying so in the tool list, in the
 * rules or as a resolved term didn't change that.
 */
data class GoalMention(val id: String, val name: String) {

    companion object {
        /** Words a goal's name shares with too many questions to tell it apart: "New laptop" is the laptop. */
        private val GENERIC = setOf("new", "my", "our", "the", "a", "an", "for", "fund", "goal", "savings", "saving")
        private val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")
        private const val PLURAL_MIN = 3

        /**
         * The one goal of [goals] whose name [question] names: every word of the name but the
         * [GENERIC] ones is in it, singular or plural. Null when none or more than one is named.
         */
        fun find(question: String, goals: List<Goal>): GoalMention? {
            val asked = words(question).toSet()
            return goals.filter { goal ->
                val own = words(goal.name).filterNot { it in GENERIC }
                own.isNotEmpty() && own.all { it in asked }
            }.singleOrNull()?.let { GoalMention(it.id, it.name) }
        }

        /** Lower-case words with a plural "s" taken off, so "repair" and "repairs" match. */
        private fun words(text: String): List<String> = WORD.findAll(text.lowercase()).map {
            val word = it.value
            if (word.length > PLURAL_MIN && word.endsWith('s') && !word.endsWith("ss")) word.dropLast(1) else word
        }.toList()
    }
}
