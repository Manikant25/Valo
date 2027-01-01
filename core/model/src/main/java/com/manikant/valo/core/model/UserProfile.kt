package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money

/**
 * What Valo knows about the user (APP_SPEC §6): the answers from onboarding's "About you" (O-11)
 * and the facts they confirmed in "Valo noticed" (O-10). Every field is optional: each question
 * can be skipped, and an empty profile is a valid one. The engines read the settings (money month,
 * safety buffer, payday); the assistant gets a short block built from the rest.
 *
 * Never holds age, gender, religion, address, ID or tax numbers, credit score, contacts or
 * location: data minimisation is part of the privacy promise.
 */
data class UserProfile(
    /** What Valo calls the user; `null` when they didn't say. */
    val displayName: String? = null,
    /** ISO 3166-1 alpha-2 codes of the countries the user banks in (O-01), upper case, in the order chosen. */
    val bankingCountries: List<String> = emptyList(),
    val incomeType: IncomeType? = null,
    /** `null` until chosen: then [IncomeType.defaultMoneyMonth] applies. */
    val moneyMonth: MoneyMonth? = null,
    val household: Household? = null,
    val home: HomeSituation? = null,
    val helpPriorities: Set<HelpPriority> = emptySet(),
    /** Category ids pace alerts watch. */
    val watchedCategories: Set<String> = emptySet(),
    /** An amount never counted as spendable; `null` is none. */
    val safetyBuffer: Money? = null,
    val nudges: NudgeSettings = NudgeSettings(),
    /** The payday the user confirmed in O-10. */
    val payday: ConfirmedPayday? = null,
    /** Recurring payments the user confirmed and labelled in O-10. */
    val commitments: List<ConfirmedCommitment> = emptyList(),
    /** Ids of noticed facts the user said were wrong, so Valo doesn't ask again. */
    val dismissedFacts: Set<String> = emptySet(),
    /**
     * Payees the user said are themselves (their own account at a bank Valo doesn't read), as
     * printed: a name or a UPI ID. Money sent to them isn't spending (#294).
     */
    val ownNames: Set<String> = emptySet(),
    /** Payees the user said are not themselves, as printed: never taken for the user's own account. */
    val notOwnNames: Set<String> = emptySet(),
) {
    /** The money month in effect: the chosen one, else the income type's default. */
    val effectiveMoneyMonth: MoneyMonth get() = moneyMonth ?: incomeType.defaultMoneyMonth()

    companion object {
        val EMPTY = UserProfile()
    }
}

enum class IncomeType {
    SALARIED,
    IRREGULAR,
    BUSINESS,
    STUDENT,
    RETIRED,
    OTHER,
}

/** Payday to payday for salaried income (APP_SPEC O-11 recommends it); the calendar month otherwise. */
fun IncomeType?.defaultMoneyMonth(): MoneyMonth =
    if (this == IncomeType.SALARIED) MoneyMonth.PAYDAY_TO_PAYDAY else MoneyMonth.CALENDAR

enum class MoneyMonth {
    PAYDAY_TO_PAYDAY,
    CALENDAR,
}

enum class Household {
    JUST_ME,
    WITH_PARTNER,
    FAMILY_WITH_KIDS,
    SUPPORTS_PARENTS,
}

enum class HomeSituation {
    RENT,
    HOME_LOAN,
    FAMILY_HOME,
    OTHER,
}

enum class HelpPriority {
    SEE_WHERE_MONEY_GOES,
    STOP_OVERSPENDING,
    SAVE_FOR_GOAL,
    NEVER_MISS_BILL,
    CONTROL_CARDS,
    AVOID_SCAMS,
}

enum class NudgeStyle {
    GENTLE,
    DIRECT,
}

enum class NudgeFrequency {
    AS_IT_HAPPENS,
    DAILY_SUMMARY,
    WEEKLY_ONLY,
}

/**
 * How Valo nudges (O-11, question 9). Quiet hours are minutes after local midnight; the defaults
 * are 10 pm to 8 am.
 */
data class NudgeSettings(
    val style: NudgeStyle = NudgeStyle.GENTLE,
    val frequency: NudgeFrequency = NudgeFrequency.AS_IT_HAPPENS,
    val quietFromMinute: Int = DEFAULT_QUIET_FROM,
    val quietToMinute: Int = DEFAULT_QUIET_TO,
) {
    companion object {
        const val DEFAULT_QUIET_FROM = 22 * 60
        const val DEFAULT_QUIET_TO = 8 * 60
    }
}

/**
 * The payday the user confirmed: who pays ([payer], the label on the credit), on which day of the
 * month ([dayOfMonth]; `null` is the month's last day), and about how much.
 */
data class ConfirmedPayday(val payer: String, val dayOfMonth: Int?, val typicalAmount: Money)

/** What a confirmed recurring payment is for. */
enum class CommitmentKind {
    RENT,
    FAMILY,
    EMI,
    SUBSCRIPTION,
    BILL,
    OTHER,
}

/** A recurring payment the user confirmed in O-10, with what they said it is for. */
data class ConfirmedCommitment(
    /** The payee's id in the ledger (a merchant id or a payee key). */
    val payeeId: String,
    val payeeName: String,
    val kind: CommitmentKind,
    val expectedAmount: Money,
)
