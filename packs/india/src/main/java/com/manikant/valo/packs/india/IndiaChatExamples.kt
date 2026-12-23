package com.manikant.valo.packs.india

import com.manikant.valo.domain.regions.ChatExample

/**
 * The India pack's chat examples for the assistant's few-shot bank (PLAN S4): Hinglish
 * (`hi-Latn`, Hindi in Latin letters, how most people type it); no Devanagari for now. They show
 * the Indian words for the core tools' ideas (kharcha, baaki, kiraya, UPI Lite). Checked against
 * the tool schemas and kept apart from the eval questions by `:core:data`'s tests.
 */
internal object IndiaChatExamples {
    private const val HINGLISH = "hi-Latn"

    val ALL: List<ChatExample> = listOf(
        ChatExample(
            "Aaj kitna kharcha hua?",
            """{"tool": "get_total_spend", "args": {"range": "today", "view": "spent"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Kal maine kitne paise kharch kiye?",
            """{"tool": "get_total_spend", "args": {"range": "yesterday", "view": "spent"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Is hafte ka kharcha kitna hai?",
            """{"tool": "get_total_spend", "args": {"range": "this_week", "view": "spent"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Pichle hafte ka kharcha kitna tha?",
            """{"tool": "get_total_spend", "args": {"range": "last_week", "view": "spent"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Pichle mahine kitna kharch hua?",
            """{"tool": "get_total_spend", "args": {"range": "last_month", "view": "spent"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Salary aane ke baad se kitna kharch ho gaya?",
            """{"tool": "get_total_spend", "args": {"range": "since_payday", "view": "spent"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Ration pe last month kitna laga?",
            """{"tool": "get_total_spend", "args": {"range": "last_month", "view": "spent", """ +
                """"filter": {"categories": ["groceries"]}}}""",
            HINGLISH,
        ),
        ChatExample(
            "Petrol pe pichle teen mahine mein kitna laga?",
            """{"tool": "get_total_spend", "args": {"range": "last_90_days", "view": "spent", """ +
                """"filter": {"categories": ["fuel"]}}}""",
            HINGLISH,
        ),
        ChatExample(
            "Is mahine Swiggy Zomato pe kitna udaaya?",
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", """ +
                """"filter": {"categories": ["food_delivery"]}}}""",
            HINGLISH,
        ),
        ChatExample(
            "Ghar walon ko is mahine kitna bheja?",
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", """ +
                """"filter": {"categories": ["family_p2p"]}}}""",
            HINGLISH,
        ),
        ChatExample(
            "Is mahine UPI se kitna kharch hua?",
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", """ +
                """"filter": {"channels": ["account"]}}}""",
            HINGLISH,
        ),
        ChatExample(
            "Pichle mahine paise kitne aaye aur kitne gaye?",
            """{"tool": "get_total_spend", "args": {"range": "last_month", "view": "cash_flow"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Kya is hafte pichle hafte se zyada kharcha hua?",
            """{"tool": "compare_periods", "args": {"range_a": "this_week", "range_b": "last_week", """ +
                """"view": "spent"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Card ka bill kitna baaki hai?",
            """{"tool": "get_owed", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "Is hafte kaunse bills bharne hain?",
            """{"tool": "get_upcoming_dues", "args": {"range": "this_week"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Mahine ke end tak aur kya kya bharna hai?",
            """{"tool": "get_upcoming_dues", "args": {"range": "this_month"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Aaj kitna kharch kar sakta hoon?",
            """{"tool": "get_safe_to_spend", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "Salary tak roz ka budget kitna hai?",
            """{"tool": "get_safe_to_spend", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "₹4,000 ka watch le loon kya?",
            """{"tool": "check_affordability", "args": {"amount": 4000}}""",
            HINGLISH,
        ),
        ChatExample(
            "Mera saving goal kahan tak pahuncha?",
            """{"tool": "get_goal_status", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "Bahar khana 25% kam karun toh kitna bachega?",
            """{"tool": "simulate_cut", "args": {"filter": {"categories": ["dining_out"]}, """ +
                """"percent": 25}}""",
            HINGLISH,
        ),
        ChatExample(
            "Har mahine kaunse auto debit hote hain?",
            """{"tool": "get_recurring", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "Failed UPI ka paisa wapas aaya?",
            """{"tool": "get_pending_refunds", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "Is saal late fee ya interest kitna bhara?",
            """{"tool": "get_avoidable_costs", "args": {"range": "this_year"}}""",
            HINGLISH,
        ),
        ChatExample(
            "ATM se nikala cash kahan gaya pata nahi, dikhao",
            """{"tool": "get_unexplained_outflows", "args": {"range": "this_month"}}""",
            HINGLISH,
        ),
        ChatExample(
            "UPI Lite mein daale paise ka hisaab nahi mil raha",
            """{"tool": "get_unexplained_outflows", "args": {"range": "last_30_days"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Account mein paise itne kam kaise ho gaye is hafte?",
            """{"tool": "explain_balance_change", "args": {"range": "this_week"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Aaj ke transactions dikhao",
            """{"tool": "list_transactions", "args": {"range": "today"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Kya maine is mahine kiraya diya?",
            """{"tool": "list_transactions", "args": {"range": "this_month", """ +
                """"filter": {"categories": ["rent"]}, "limit": 3}}""",
            HINGLISH,
        ),
        ChatExample(
            "Mere account se paise kahan chale gaye?",
            """{"tool": "explain_balance_change", "args": {"range": "this_month"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Pichle mahine saare paise kidhar chale gaye?",
            """{"tool": "explain_balance_change", "args": {"range": "last_month"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Salary ke baad account khaali kaise ho gaya?",
            """{"tool": "explain_balance_change", "args": {"range": "since_payday"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Is saal balance mein itni girawat kyun aayi?",
            """{"tool": "explain_balance_change", "args": {"range": "this_year"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Pichle 90 din mein account se paisa kaise nikla, samjha do",
            """{"tool": "explain_balance_change", "args": {"range": "last_90_days"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Mere bank mein itne kam paise kyun bache hain?",
            """{"tool": "explain_balance_change", "args": {"range": "this_month"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Kitna kharcha record mein nahi aaya is mahine?",
            """{"tool": "get_unexplained_outflows", "args": {"range": "this_month"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Is mahine shopping pichle mahine se zyada hui kya?",
            """{"tool": "compare_periods", "args": {"range_a": "this_month", "range_b": "last_month", """ +
                """"view": "spent", "filter": {"categories": ["shopping"]}}}""",
            HINGLISH,
        ),
        ChatExample(
            "Goal poora hone mein kitna time lagega?",
            """{"tool": "get_goal_status", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "Shopping aadhi kar doon toh mahine ka kitna bachega?",
            """{"tool": "simulate_cut", "args": {"filter": {"categories": ["shopping"]}, "percent": 50}}""",
            HINGLISH,
        ),
        ChatExample(
            "Cancel hue order ka refund aaya kya?",
            """{"tool": "get_pending_refunds", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "Is mahine total kitna kharch ho chuka?",
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}""",
            HINGLISH,
        ),
        ChatExample(
            "Mere credit card ka total due kitna bana?",
            """{"tool": "get_owed", "args": {}}""",
            HINGLISH,
        ),
        ChatExample(
            "Aaj ke din aur kitna kharch karna safe hai?",
            """{"tool": "get_safe_to_spend", "args": {}}""",
            HINGLISH,
        ),
    )
}
