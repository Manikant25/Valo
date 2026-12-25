package com.manikant.valo.domain.review

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.domain.engines.SpentView
import com.manikant.valo.domain.review.ReviewContext.Companion.inline
import com.manikant.valo.domain.review.ReviewContext.Companion.label
import kotlin.math.abs

/** Rules 1 to 3: the total, the top categories and the biggest change, from the Spent views. */
internal object SpendingFacts {

    /** A category's move counts as the biggest change only from this share of last month's total. */
    const val CHANGE_SHARE_PERCENT = 10L

    private const val HUNDRED_PERCENT = 100L
    private const val TOP_CATEGORIES = 3

    fun total(c: ReviewContext): ReviewFact {
        val text = c.text
        val spent = text.money(c.spent.total)
        val before = text.money(c.before.total)
        val change = c.spent.total - c.before.total
        val pct = ReviewText.percent(magnitude(change), c.before.total)?.takeIf { c.comparable }
        val (caption, pill, tone) = when {
            pct == null -> Triple("Nothing was recorded in ${c.previousName} to compare with", null, FactTone.NOTE)
            pct == 0L -> Triple("About the same as ${c.previousName} ($before)", "About the same", FactTone.NOTE)
            change.isNegative -> Triple("$pct% less than ${c.previousName} ($before)", "$pct% less", FactTone.GOOD)
            else -> Triple("$pct% more than ${c.previousName} ($before)", "$pct% more", FactTone.NOTE)
        }
        val comparison = when {
            pct == null -> ""
            pct == 0L -> ", about the same as ${c.previousName}'s $before"
            change.isNegative -> ", $pct% less than ${c.previousName}'s $before"
            else -> ", $pct% more than ${c.previousName}'s $before"
        }
        val unconverted = c.spent.unconverted.size
        val note = if (unconverted == 0) {
            ""
        } else {
            " ${text.count(unconverted, "payment")} in another currency had no exchange rate and isn't counted."
        }
        val transactions = text.count(c.spent.transactionCount, "transaction")
        return ReviewFact(
            kind = FactKind.TOTAL,
            title = "Spent in ${c.name}",
            headline = spent,
            caption = caption,
            lines = listOfNotNull(
                FactLine("Transactions", "${c.spent.transactionCount}"),
                FactLine(c.previousName, before).takeIf { pct != null },
            ),
            pill = pill,
            tone = tone,
            sentence = "In ${c.name} you spent $spent across $transactions$comparison.$note",
        )
    }

    fun topCategories(c: ReviewContext): ReviewFact? {
        val top = positive(c.spent).take(TOP_CATEGORIES)
        if (c.spent.total.minor <= 0L || top.isEmpty()) return null
        val text = c.text
        val (firstId, firstAmount) = top.first()
        val share = ReviewText.percent(firstAmount, c.spent.total)
        val first = label(firstId)
        val rest = top.drop(1).map { (id, amount) -> "${inline(id)} (${text.money(amount)})" }
        val then = if (rest.isEmpty()) "" else ", then ${text.list(rest)}"
        return ReviewFact(
            kind = FactKind.TOP_CATEGORIES,
            title = "Where it went",
            headline = first,
            caption = "${text.money(firstAmount)}, $share% of your spending",
            lines = top.map { (id, amount) -> FactLine(label(id), text.money(amount)) },
            sentence = "$first took the most at ${text.money(firstAmount)} ($share%)$then.",
        )
    }

    fun biggestChange(c: ReviewContext): ReviewFact? {
        val (id, change) = biggestMove(c) ?: return null
        val text = c.text
        val zero = Money.zero(c.home)
        val now = c.spent.byCategory[id]
        val then = c.before.byCategory[id]
        val name = label(id)
        val current = text.money(now ?: zero)
        val earlier = text.money(then ?: zero)
        val moved = text.money(magnitude(change))
        val up = !change.isNegative
        val sentence = when {
            then == null -> "$name is new this month at $current, with nothing in ${c.previousName}."
            now == null -> "$name dropped to nothing, from $earlier in ${c.previousName}."
            up -> "$name rose the most: $current, up $moved from $earlier in ${c.previousName}."
            else -> "$name fell the most: $current, down $moved from $earlier in ${c.previousName}."
        }
        val direction = if (up) "Up" else "Down"
        return ReviewFact(
            kind = FactKind.BIGGEST_CHANGE,
            title = "Biggest change",
            headline = name,
            caption = "$direction $moved on ${c.previousName}",
            lines = listOf(FactLine(c.name, current), FactLine(c.previousName, earlier)),
            pill = "$direction $moved",
            tone = if (up) FactTone.NOTE else FactTone.GOOD,
            sentence = sentence,
        )
    }

    /** The category that moved most (ties by id), if it moved at least [CHANGE_SHARE_PERCENT]% of last month. */
    private fun biggestMove(c: ReviewContext): Pair<String, Money>? {
        val zero = Money.zero(c.home)
        val now = c.spent.byCategory
        val then = c.before.byCategory
        return (now.keys + then.keys)
            .map { id -> id to (now[id] ?: zero) - (then[id] ?: zero) }
            .filter { !it.second.isZero }
            .sortedWith(compareByDescending<Pair<String, Money>> { abs(it.second.minor) }.thenBy { it.first })
            .firstOrNull()
            ?.takeIf { (_, change) ->
                c.comparable && abs(change.minor) * HUNDRED_PERCENT >= c.before.total.minor * CHANGE_SHARE_PERCENT
            }
    }

    /** Categories with spending, largest first, ties by id. */
    private fun positive(view: SpentView): List<Pair<String, Money>> = view.byCategory
        .filterValues { it.minor > 0L }
        .toList()
        .sortedWith(compareByDescending<Pair<String, Money>> { it.second }.thenBy { it.first })

    private fun magnitude(amount: Money): Money = if (amount.isNegative) -amount else amount
}
