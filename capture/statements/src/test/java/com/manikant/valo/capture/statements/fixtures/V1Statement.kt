package com.manikant.valo.capture.statements.fixtures

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.StatementImportOptions
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File

/**
 * One monthly statement of the v1 generator (`evals/fixtures/v1/<persona>/statements.json`): the
 * CSV a user would download, and the numbers it must import to. Synthetic data, fictional issuers.
 */
data class V1Statement(
    val persona: String,
    val id: String,
    /** `BANK_ACCOUNT`, `CREDIT_CARD` or `BNPL`. */
    val type: String,
    val issuerName: String,
    val last4: String?,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val semantics: BalanceSemantics,
    /** As printed: held for bank accounts, owed for cards and BNPL. */
    val openingPaise: Long,
    val closingPaise: Long,
    val debitsPaise: Long,
    val creditsPaise: Long,
    val lineCount: Int,
    val csv: String,
) {
    val options: StatementImportOptions
        get() = StatementImportOptions(instrumentLast4 = last4, balanceSemantics = semantics)

    /** [openingPaise] as money held, which is what an imported statement carries. */
    val heldOpeningPaise: Long get() = if (semantics == BalanceSemantics.OWED) -openingPaise else openingPaise
    val heldClosingPaise: Long get() = if (semantics == BalanceSemantics.OWED) -closingPaise else closingPaise

    override fun toString(): String = id

    companion object {
        private val PERSONAS = listOf("salaried", "freelancer", "student", "family")
        private val json = Json { ignoreUnknownKeys = true }

        /** Every v1 statement of every persona, in a stable order. */
        val all: List<V1Statement> by lazy { PERSONAS.flatMap(::load) }

        private fun root(): File = System.getProperty("valo.fixtures.v1")?.let(::File)
            ?: generateSequence(File("").absoluteFile) { it.parentFile }
                .map { File(it, "evals/fixtures/v1") }
                .first { it.isDirectory }

        private fun load(persona: String): List<V1Statement> {
            val dir = File(root(), persona)
            val index = json.parseToJsonElement(File(dir, "statements.json").readText()).jsonObject
            return index.getValue("statements").jsonArray.map { statement(persona, dir, it.jsonObject) }
        }

        private fun statement(persona: String, dir: File, row: JsonObject): V1Statement {
            fun text(key: String) = row.getValue(key).jsonPrimitive.content
            fun paise(key: String) = row.getValue(key).jsonPrimitive.long
            return V1Statement(
                persona = persona,
                id = text("id"),
                type = text("type"),
                issuerName = text("issuer_name"),
                last4 = row["last4"]?.jsonPrimitive?.contentOrNull,
                periodStart = LocalDate.parse(text("period_start")),
                periodEnd = LocalDate.parse(text("period_end")),
                semantics = if (text("balance_semantics") == "owed") BalanceSemantics.OWED else BalanceSemantics.HELD,
                openingPaise = paise("opening_balance_paise"),
                closingPaise = paise("closing_balance_paise"),
                debitsPaise = paise("total_debits_paise"),
                creditsPaise = paise("total_credits_paise"),
                lineCount = row.getValue("ledger_ids").jsonArray.size,
                csv = File(dir, text("file")).readText(),
            )
        }
    }
}
