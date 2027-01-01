package com.manikant.valo.domain.engines.golden

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import kotlin.time.Instant

/**
 * What generator v1's `ledger.json` says beyond [PersonaFixture]: the AutoPay and NACH mandates,
 * which debits each mandate made, card EMI installments, the balance after every transaction,
 * which cycle each bill payment paid, and what was still pending when the fixture ended.
 */
class FixtureMoney(
    val mandates: List<Mandate>,
    val pendingAtEnd: List<Pending>,
    /** Truth transaction id → its extra fields. */
    val extras: Map<String, Extra>,
) {
    data class Mandate(
        val id: String,
        val merchantKey: String,
        val instrumentId: String,
        val dayOfMonth: Int,
        /** Each price and the day it applies from, oldest first. */
        val amounts: List<Pair<LocalDate, Money>>,
        /** What each debit is: a purchase, an EMI, or money into a fund (a SIP, #294). */
        val kind: TxnKind,
    )

    data class Pending(val type: String, val forTxnId: String, val amount: Money)

    data class Extra(
        val at: Instant,
        val balanceAfter: Money?,
        val mandateId: String?,
        /** "3/9": the third of nine installments. */
        val emiInstallment: String?,
        /** The cycle a bill payment credit paid. */
        val paysCycle: String?,
        /** The failed debit a reversal cancels. */
        val reverses: String?,
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun load(persona: String, root: File): FixtureMoney {
            val ledger = json.parseToJsonElement(File(File(root, persona), "ledger.json").readText()).jsonObject
            return FixtureMoney(
                mandates = ledger.array("mandates").map { m ->
                    Mandate(
                        id = m.string("id")!!,
                        merchantKey = m.string("merchant_key")!!,
                        instrumentId = m.string("instrument_id")!!,
                        dayOfMonth = m.getValue("day_of_month").jsonPrimitive.int,
                        amounts = m.array("amounts").map {
                            LocalDate.parse(it.string("from")!!) to PersonaFixture.inr(it.long("amount_paise")!!)
                        },
                        kind = TxnKind.valueOf(m.string("kind")!!),
                    )
                },
                pendingAtEnd = ledger.array("pending_at_end").map {
                    Pending(
                        it.string("type")!!,
                        it.string("for_txn_id")!!,
                        PersonaFixture.inr(it.long("amount_paise")!!),
                    )
                },
                extras = ledger.array("transactions").associate { t ->
                    val links = t.array("links")
                    t.string("id")!! to Extra(
                        at = Instant.parse(t.string("at")!!),
                        balanceAfter = t.long("balance_after_paise")?.let(PersonaFixture::inr),
                        mandateId = t.string("mandate_id"),
                        emiInstallment = t.string("emi_installment"),
                        paysCycle = links.firstOrNull { it.string("type") == "PAYS_CYCLE" }?.string("to"),
                        reverses = links.firstOrNull { it.string("type") == "REVERSAL_OF" }?.string("to"),
                    )
                },
            )
        }

        private fun JsonObject.array(key: String): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

        private fun JsonObject.string(key: String): String? =
            get(key)?.takeUnless { it is JsonNull }?.jsonPrimitive?.content

        private fun JsonObject.long(key: String): Long? = get(key)?.takeUnless { it is JsonNull }?.jsonPrimitive?.long
    }
}
