package com.manikant.valo.core.data.profile

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CommitmentKind
import com.manikant.valo.core.model.ConfirmedCommitment
import com.manikant.valo.core.model.ConfirmedPayday
import com.manikant.valo.core.model.HelpPriority
import com.manikant.valo.core.model.HomeSituation
import com.manikant.valo.core.model.Household
import com.manikant.valo.core.model.IncomeType
import com.manikant.valo.core.model.MoneyMonth
import com.manikant.valo.core.model.NudgeFrequency
import com.manikant.valo.core.model.NudgeSettings
import com.manikant.valo.core.model.NudgeStyle
import com.manikant.valo.core.model.UserProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The profile to and from the JSON the [com.manikant.valo.core.database.ProfileStore] keeps.
 * Enums are stored by their own keys, never by constant names, which R8 may rename. A value this
 * build doesn't know (written by a newer one) reads as unanswered rather than failing the profile;
 * JSON that can't be read at all gives the empty profile.
 */
@Suppress("TooManyFunctions") // A writer and a reader per nested shape.
internal object UserProfileJson {

    fun encode(profile: UserProfile): String = buildJsonObject {
        profile.displayName?.let { put("name", it) }
        put("countries", JsonArray(profile.bankingCountries.map(::JsonPrimitive)))
        profile.incomeType?.let { put("income", it.key) }
        profile.moneyMonth?.let { put("moneyMonth", it.key) }
        profile.household?.let { put("household", it.key) }
        profile.home?.let { put("home", it.key) }
        put("help", JsonArray(profile.helpPriorities.map { JsonPrimitive(it.key) }))
        put("watch", JsonArray(profile.watchedCategories.sorted().map(::JsonPrimitive)))
        profile.safetyBuffer?.let { put("buffer", money(it)) }
        put("nudges", nudges(profile.nudges))
        profile.payday?.let { put("payday", payday(it)) }
        put("commitments", JsonArray(profile.commitments.map(::commitment)))
        put("dismissed", JsonArray(profile.dismissedFacts.sorted().map(::JsonPrimitive)))
        put("ownNames", JsonArray(profile.ownNames.sorted().map(::JsonPrimitive)))
        put("notOwnNames", JsonArray(profile.notOwnNames.sorted().map(::JsonPrimitive)))
    }.toString()

    fun decode(json: String): UserProfile = runCatching { decode(Json.parseToJsonElement(json).jsonObject) }
        .getOrDefault(UserProfile.EMPTY)

    private fun decode(obj: JsonObject): UserProfile = UserProfile(
        displayName = obj.string("name"),
        bankingCountries = obj.strings("countries"),
        incomeType = IncomeType.entries.byKey(obj.string("income")) { it.key },
        moneyMonth = MoneyMonth.entries.byKey(obj.string("moneyMonth")) { it.key },
        household = Household.entries.byKey(obj.string("household")) { it.key },
        home = HomeSituation.entries.byKey(obj.string("home")) { it.key },
        helpPriorities = obj.strings("help").mapNotNullTo(linkedSetOf()) { k ->
            HelpPriority.entries.byKey(k) { it.key }
        },
        watchedCategories = obj.strings("watch").toSet(),
        safetyBuffer = (obj["buffer"] as? JsonObject)?.let(::money),
        nudges = (obj["nudges"] as? JsonObject)?.let(::nudges) ?: NudgeSettings(),
        payday = (obj["payday"] as? JsonObject)?.let(::payday),
        commitments = (obj["commitments"] as? JsonArray).orEmpty().mapNotNull {
            (it as? JsonObject)?.let(::commitment)
        },
        dismissedFacts = obj.strings("dismissed").toSet(),
        ownNames = obj.strings("ownNames").toSet(),
        notOwnNames = obj.strings("notOwnNames").toSet(),
    )

    private fun money(value: Money) = buildJsonObject {
        put("minor", value.minor)
        put("currency", value.currency.code)
    }

    private fun money(obj: JsonObject): Money? {
        val minor = obj["minor"]?.jsonPrimitive?.longOrNull
        val currency = obj.string("currency")?.let(Currency::forCode)
        return if (minor != null && currency != null) Money(minor, currency) else null
    }

    private fun nudges(value: NudgeSettings) = buildJsonObject {
        put("style", value.style.key)
        put("frequency", value.frequency.key)
        put("quietFrom", value.quietFromMinute)
        put("quietTo", value.quietToMinute)
    }

    private fun nudges(obj: JsonObject): NudgeSettings {
        val defaults = NudgeSettings()
        return NudgeSettings(
            style = NudgeStyle.entries.byKey(obj.string("style")) { it.key } ?: defaults.style,
            frequency = NudgeFrequency.entries.byKey(obj.string("frequency")) { it.key } ?: defaults.frequency,
            quietFromMinute = obj["quietFrom"]?.jsonPrimitive?.intOrNull ?: defaults.quietFromMinute,
            quietToMinute = obj["quietTo"]?.jsonPrimitive?.intOrNull ?: defaults.quietToMinute,
        )
    }

    private fun payday(value: ConfirmedPayday) = buildJsonObject {
        put("payer", value.payer)
        value.dayOfMonth?.let { put("day", it) }
        put("amount", money(value.typicalAmount))
    }

    private fun payday(obj: JsonObject): ConfirmedPayday? {
        val payer = obj.string("payer")
        val amount = (obj["amount"] as? JsonObject)?.let(::money)
        return if (payer != null && amount != null) {
            ConfirmedPayday(payer, obj["day"]?.jsonPrimitive?.intOrNull, amount)
        } else {
            null
        }
    }

    private fun commitment(value: ConfirmedCommitment): JsonElement = buildJsonObject {
        put("payee", value.payeeId)
        put("name", value.payeeName)
        put("kind", value.kind.key)
        put("amount", money(value.expectedAmount))
    }

    private fun commitment(obj: JsonObject): ConfirmedCommitment? {
        val payee = obj.string("payee")
        val kind = CommitmentKind.entries.byKey(obj.string("kind")) { it.key }
        val amount = (obj["amount"] as? JsonObject)?.let(::money)
        return if (payee != null && kind != null && amount != null) {
            ConfirmedCommitment(payee, obj.string("name") ?: payee, kind, amount)
        } else {
            null
        }
    }

    private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.strings(name: String): List<String> =
        (this[name] as? JsonArray)?.jsonArray.orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    private inline fun <T> List<T>.byKey(key: String?, keyOf: (T) -> String): T? =
        key?.let { k -> firstOrNull { keyOf(it) == k } }

    private val IncomeType.key: String
        get() = when (this) {
            IncomeType.SALARIED -> "salaried"
            IncomeType.IRREGULAR -> "irregular"
            IncomeType.BUSINESS -> "business"
            IncomeType.STUDENT -> "student"
            IncomeType.RETIRED -> "retired"
            IncomeType.OTHER -> "other"
        }

    private val MoneyMonth.key: String
        get() = when (this) {
            MoneyMonth.PAYDAY_TO_PAYDAY -> "payday"
            MoneyMonth.CALENDAR -> "calendar"
        }

    private val Household.key: String
        get() = when (this) {
            Household.JUST_ME -> "me"
            Household.WITH_PARTNER -> "partner"
            Household.FAMILY_WITH_KIDS -> "kids"
            Household.SUPPORTS_PARENTS -> "parents"
        }

    private val HomeSituation.key: String
        get() = when (this) {
            HomeSituation.RENT -> "rent"
            HomeSituation.HOME_LOAN -> "loan"
            HomeSituation.FAMILY_HOME -> "family"
            HomeSituation.OTHER -> "other"
        }

    private val HelpPriority.key: String
        get() = when (this) {
            HelpPriority.SEE_WHERE_MONEY_GOES -> "where"
            HelpPriority.STOP_OVERSPENDING -> "overspending"
            HelpPriority.SAVE_FOR_GOAL -> "goal"
            HelpPriority.NEVER_MISS_BILL -> "bills"
            HelpPriority.CONTROL_CARDS -> "cards"
            HelpPriority.AVOID_SCAMS -> "scams"
        }

    private val NudgeStyle.key: String
        get() = when (this) {
            NudgeStyle.GENTLE -> "gentle"
            NudgeStyle.DIRECT -> "direct"
        }

    private val NudgeFrequency.key: String
        get() = when (this) {
            NudgeFrequency.AS_IT_HAPPENS -> "live"
            NudgeFrequency.DAILY_SUMMARY -> "daily"
            NudgeFrequency.WEEKLY_ONLY -> "weekly"
        }

    private val CommitmentKind.key: String
        get() = when (this) {
            CommitmentKind.RENT -> "rent"
            CommitmentKind.FAMILY -> "family"
            CommitmentKind.EMI -> "emi"
            CommitmentKind.SUBSCRIPTION -> "subscription"
            CommitmentKind.BILL -> "bill"
            CommitmentKind.OTHER -> "other"
        }
}
