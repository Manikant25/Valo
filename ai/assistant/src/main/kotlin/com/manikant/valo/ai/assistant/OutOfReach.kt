package com.manikant.valo.ai.assistant

/**
 * Questions Valo can't answer yet, with a fixed, kind answer that says so plainly and offers the
 * nearest thing it can do (#270 item 4): budgets, month-end projections, credit-limit use, net
 * worth, duplicate charges, unusual spikes, when a loan is paid off, and a balance on a past date. Answered before
 * the model: the model has no tool for them, and given the question anyway it answered with the
 * nearest figure as if it were the one asked for.
 *
 * English only for now; the words are matched as whole words, case ignored.
 */
object OutOfReach {

    /** The fixed answer for [question], or null when it isn't one of these. */
    fun answer(question: String): String? {
        val text = question.lowercase().replace('’', '\'')
        return when {
            BUDGET.containsMatchIn(text) -> BUDGET_ANSWER
            forecast(text) -> FORECAST_ANSWER
            else -> RULES.firstOrNull { (pattern, _) -> pattern.containsMatchIn(text) }?.second
        }
    }

    /**
     * A question about spending still to come: "how much will I spend by the end of this month",
     * "projected spend", "am I on track to spend more". Words that only look ahead ("will I
     * spend", "forecast", "at this rate") are enough; a month's end alone counts only in a
     * question about spending that isn't in the past tense ("what did I spend at the end of
     * November"), isn't about bills due ("anything due by month end" is what's coming up) and
     * isn't about what may still be spent ("how much can I spend till month end" is safe to spend).
     */
    private fun forecast(text: String): Boolean {
        val monthEnd = MONTH_END.containsMatchIn(text) && SPEND.containsMatchIn(text) &&
            !PAST.containsMatchIn(text) && !DUES.containsMatchIn(text) && !ALLOWED.containsMatchIn(text)
        // "I'm going to spend 5,000 on a phone, can I afford it?" is a plan Valo checks, and "will I reach my
        // goal at the current rate" is the goal's own projection, not spending still to come.
        return !PLAN.containsMatchIn(text) && !GOAL.containsMatchIn(text) && (AHEAD.containsMatchIn(text) || monthEnd)
    }

    private val BUDGET = Regex("""\bbudgets?\b""")

    private const val BUDGET_ANSWER =
        "I can't keep track of budgets yet, so I can't say how much of one is left or whether you're on track. " +
            "What I can do is tell you what you've spent on it so far this month: " +
            "try \"how much on groceries this month?\""

    /** Words that only ask about what is still to come. */
    private val AHEAD = Regex(
        """\b(will (i|we)|am i going to|are we going to|going to|gonna|expected to|likely to|""" +
            """on (track|pace|course) to)( (end up|be|have))? (spend|spending|spent)\b|""" +
            """\b(projected|projection|forecast|forecasts|predict|prediction|on pace|""" +
            """at this (rate|pace)|at (the )?current (rate|pace))\b""",
    )

    private val MONTH_END = Regex(
        """\b(by|till|until|before|at) (the )?(month[- ]?end|end of (the |this )?month)\b""",
    )
    private val SPEND = Regex("""\b(spend|spending|spent|expenses?|outgoings?)\b""")
    private val PAST = Regex("""\b(did|was|were|had|last month|previous month)\b""")
    private val PLAN = Regex("""\b(afford|what if|if i)\b""")
    private val GOAL = Regex("""\bgoals?\b""")

    /** "How much can I spend till month end" is what's safe to spend, which Valo works out. */
    private val ALLOWED = Regex("""\b(can|could|safe|safely|afford|allowed|left)\b""")
    private val DUES = Regex("""\b(due|dues|bills?|emis?|owe|pay|payments?)\b""")

    private const val FORECAST_ANSWER =
        "I can't predict what you'll spend by the end of the month yet, because I only see what has already " +
            "happened. What I can do is tell you what you've spent so far this month, or your average per day."

    private val RULES: List<Pair<Regex, String>> = listOf(
        Regex("""\b(credit limit|card limit|limits? (am i|i'm|i am) using|utili[sz]ation)\b""") to
            "I don't know your card limits yet, so I can't work out how much of a limit you're using. " +
            "I can tell you what you owe on each card right now.",
        Regex("""\bnet ?worth\b""") to
            "I can't work out your net worth: I only see the accounts and cards that send me messages, not " +
            "investments, property or what's left on loans. I can tell you what your accounts hold right now.",
        Regex("""\b(duplicate|charged twice|double charged|double charge)\b""") to
            "I can't check for duplicate charges yet. I can list this month's payments so you can spot one " +
            "that went through twice.",
        Regex("""\b(paid off|pay off|payoff|months until|years until)\b""") to
            "I can't work out when a loan will be paid off yet: I don't know what's left on it or its rate. " +
            "I can show what you've paid in EMIs this year.",
        Regex("""\b(spikes?|unusual|anomal\w*|outliers?)\b""") to
            "I can't spot unusual spikes yet: I'd only be guessing which payments stand out. I can show your " +
            "spending month by month, or your biggest payments in a period.",
        Regex("""\bbalance (on|as of|as on) (the )?\d""") to
            "I can't look up a balance on a past date yet. I can tell you what your accounts hold now, or why a " +
            "balance changed over a period.",
    )
}
