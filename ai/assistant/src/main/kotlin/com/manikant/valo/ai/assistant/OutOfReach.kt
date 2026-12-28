package com.manikant.valo.ai.assistant

/**
 * Questions Valo can't answer yet, with a fixed, kind answer that says so plainly and offers the
 * nearest thing it can do (#270 item 4): budgets, month-end projections, credit-limit use, net
 * worth, duplicate charges, when a loan is paid off, and a balance on a past date. Answered before
 * the model: the model has no tool for them, and given the question anyway it answered with the
 * nearest figure as if it were the one asked for.
 *
 * English only for now; the words are matched as whole words, case ignored.
 */
object OutOfReach {

    /** The fixed answer for [question], or null when it isn't one of these. */
    fun answer(question: String): String? {
        val text = question.lowercase().replace('’', '\'')
        return RULES.firstOrNull { (pattern, _) -> pattern.containsMatchIn(text) }?.second
    }

    private val RULES: List<Pair<Regex, String>> = listOf(
        Regex("""\bbudgets?\b""") to
            "I can't keep track of budgets yet, so I can't say how much of one is left or whether you're on track. " +
            "What I can do is tell you what you've spent on it so far this month: " +
            "try \"how much on groceries this month?\"",
        Regex(
            """\b(by (the )?(month[- ]?end|end of (the )?month)|at this (rate|pace)|at (the )?current pace|""" +
                """projected|projection|forecast|on pace)\b""",
        ) to
            "I can't predict what you'll spend by the end of the month: I only see what has already happened. " +
            "I can tell you what you've spent so far this month, or your average per day.",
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
        Regex("""\bbalance (on|as of|as on) (the )?\d""") to
            "I can't look up a balance on a past date yet. I can tell you what your accounts hold now, or why a " +
            "balance changed over a period.",
    )
}
