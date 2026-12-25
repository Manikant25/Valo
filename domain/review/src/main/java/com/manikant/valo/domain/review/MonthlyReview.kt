package com.manikant.valo.domain.review

import com.manikant.valo.domain.engines.DateRange

/** What a fact is about, in the order the review tells them. */
enum class FactKind {
    /** Total spent, against the month before. */
    TOTAL,

    /** The three categories that took the most. */
    TOP_CATEGORIES,

    /** The category whose spending moved the most since the month before. */
    BIGGEST_CHANGE,

    /** Recurring payments made in the month, new ones and price rises. */
    RECURRING,

    /** Progress of the user's goals. */
    GOALS,

    /** Failed payments still waiting for their money to come back. */
    REFUNDS_PENDING,

    /** Safe-to-spend on the month's first day and the next month's. */
    SAFE_TO_SPEND,
}

/** How a fact's pill reads: good news, worth a look, or a plain note. Never an error. */
enum class FactTone {
    GOOD,
    WATCH,
    NOTE,
}

/** One row of a fact card: a label and its figure, both display strings. */
data class FactLine(val label: String, val value: String)

/**
 * One fact of the review. Every string is final display text: amounts, percentages and dates are
 * written once here, with the tools' formatting, and the model's rewrite may use only them.
 */
data class ReviewFact(
    val kind: FactKind,
    /** The card's title: "Spent in November". */
    val title: String,
    /** The figure the eye goes to: "₹42,300", or a name ("Food delivery"). */
    val headline: String,
    /** The line under it: "12% less than October (₹48,100)". */
    val caption: String,
    /** The figures behind it, as rows. */
    val lines: List<FactLine> = emptyList(),
    /** A short status for the pill ("12% less", "On track"); `null` for none. */
    val pill: String? = null,
    val tone: FactTone = FactTone.NOTE,
    /** The fact as one plain sentence: the template's part, and what the model rewrites. */
    val sentence: String,
) {
    /** Every string of the fact, for the grounding check. */
    val texts: List<String>
        get() = listOfNotNull(title, headline, caption, pill, sentence) + lines.flatMap { listOf(it.label, it.value) }
}

/**
 * The monthly review of [month]: 4 to 6 facts for a month with enough history, fewer for a new
 * user, none for a month with nothing recorded ([isEmpty]).
 */
data class MonthlyReview(
    val month: DateRange,
    /** "November", or "December 2026" when it isn't the current year. */
    val monthName: String,
    /** The month before, written the same way. */
    val previousMonthName: String,
    val facts: List<ReviewFact>,
) {
    val isEmpty: Boolean get() = facts.isEmpty()

    /**
     * The deterministic paragraph: each fact's sentence in order. Shown in lite mode, while the
     * model writes, and whenever its rewrite fails a check.
     */
    val template: String
        get() = if (isEmpty) {
            "Nothing was recorded in $monthName, so there's nothing to review yet."
        } else {
            facts.joinToString(" ") { it.sentence }
        }

    /** What the model's rewrite may take numbers and names from: the facts and the month's names. */
    val sources: List<String>
        get() = listOf(monthName, previousMonthName, "${month.start.year}") + facts.flatMap { it.texts }
}
