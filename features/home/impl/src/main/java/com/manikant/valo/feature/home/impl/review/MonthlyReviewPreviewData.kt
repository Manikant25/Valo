package com.manikant.valo.feature.home.impl.review

import com.manikant.valo.domain.review.FactKind
import com.manikant.valo.domain.review.FactLine
import com.manikant.valo.domain.review.FactTone
import com.manikant.valo.domain.review.ReviewFact

/** Synthetic reviews for the previews and screenshot tests: no real person's numbers. */
internal object MonthlyReviewPreviewData {

    private val facts = listOf(
        ReviewFact(
            kind = FactKind.TOTAL,
            title = "Spent in November",
            headline = "₹42,300",
            caption = "12% less than October (₹48,070)",
            lines = listOf(FactLine("Transactions", "58"), FactLine("October", "₹48,070")),
            pill = "12% less",
            tone = FactTone.GOOD,
            sentence = "In November you spent ₹42,300 across 58 transactions, 12% less than October's ₹48,070.",
        ),
        ReviewFact(
            kind = FactKind.TOP_CATEGORIES,
            title = "Where it went",
            headline = "Rent",
            caption = "₹15,000, 35% of your spending",
            lines = listOf(
                FactLine("Rent", "₹15,000"),
                FactLine("Groceries", "₹7,240"),
                FactLine("Food delivery", "₹4,180"),
            ),
            sentence = "Rent took the most at ₹15,000 (35%), then groceries (₹7,240) and food delivery (₹4,180).",
        ),
        ReviewFact(
            kind = FactKind.BIGGEST_CHANGE,
            title = "Biggest change",
            headline = "Shopping",
            caption = "Down ₹5,600 on October",
            lines = listOf(FactLine("November", "₹2,150"), FactLine("October", "₹7,750")),
            pill = "Down ₹5,600",
            tone = FactTone.GOOD,
            sentence = "Shopping fell the most: ₹2,150, down ₹5,600 from ₹7,750 in October.",
        ),
        ReviewFact(
            kind = FactKind.RECURRING,
            title = "Recurring payments",
            headline = "₹2,047",
            caption = "4 payments, 2 subscriptions",
            lines = listOf(
                FactLine("City Power Board", "₹1,250"),
                FactLine("MobiTel Recharge", "₹499"),
                FactLine("Streamly", "₹199"),
                FactLine("TuneBox", "₹99"),
            ),
            pill = "Price went up",
            tone = FactTone.WATCH,
            sentence = "Recurring payments came to ₹2,047 across 4 payments. Streamly went up from ₹149 to ₹199.",
        ),
        ReviewFact(
            kind = FactKind.GOALS,
            title = "Goals",
            headline = "Emergency fund",
            caption = "₹60,000 of ₹1,00,000 saved (60%)",
            lines = listOf(FactLine("Emergency fund", "₹60,000 of ₹1,00,000"), FactLine("Added in November", "₹5,000")),
            pill = "On track",
            tone = FactTone.GOOD,
            sentence = "Your Emergency fund goal has ₹60,000 of ₹1,00,000 (60%), with ₹5,000 added in November.",
        ),
        ReviewFact(
            kind = FactKind.SAFE_TO_SPEND,
            title = "Safe to spend",
            headline = "₹1,180 a day",
            caption = "On 1 Dec, from ₹1,020 a day on 1 Nov",
            lines = listOf(FactLine("1 Nov", "₹1,020"), FactLine("1 Dec", "₹1,180")),
            pill = "Up",
            tone = FactTone.GOOD,
            sentence = "Safe to spend went from ₹1,020 a day on 1 Nov to ₹1,180 a day on 1 Dec.",
        ),
    )

    val byValo = MonthlyReviewUiState.Ready(
        month = "November",
        paragraph = "November was calmer: you spent ₹42,300, 12% less than October's ₹48,070. Rent took the " +
            "most at ₹15,000, and shopping fell by ₹5,600. Your recurring payments came to ₹2,047, though " +
            "Streamly went up from ₹149 to ₹199. Your Emergency fund is at ₹60,000 of ₹1,00,000, with ₹5,000 " +
            "added this month.",
        byValo = true,
        writing = false,
        facts = facts,
    )

    val writing = MonthlyReviewUiState.Ready(
        month = "November",
        paragraph = facts.take(2).joinToString(" ") { it.sentence },
        byValo = false,
        writing = true,
        facts = facts.take(2),
    )
}
