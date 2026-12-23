package com.manikant.valo.toolscli

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.tools.QuestionTerms
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// How the CLI writes the shared code's results as JSON. Amounts are minor units with a currency
// code, never formatted, so the Python side compares them exactly.

internal fun outcome(outcome: ToolOutcome): JsonObject = buildJsonObject {
    put(
        "status",
        when (outcome) {
            is ToolOutcome.Done -> "done"
            is ToolOutcome.Rejected -> "rejected"
        },
    )
    put("call", outcome.call.toJson())
    put("result", outcome.json)
}

internal fun termsJson(terms: QuestionTerms): JsonArray = JsonArray(
    terms.terms.map { term ->
        buildJsonObject {
            put("concept", term.concept)
            put("phrase", term.phrase)
            putJsonArray("categories") { term.includedCategories.forEach { add(it) } }
            putJsonArray("merchants") { term.includedMerchants.forEach { add(it) } }
        }
    },
)

internal fun extraction(e: ExtractedTransaction): JsonObject = buildJsonObject {
    put("kind", e.kind.name)
    put("direction", e.direction.name)
    put("amount", money(e.amount))
    put("account_last4", e.accountLast4.json())
    put("merchant", e.merchant.json())
    put("ref_no", e.refNo.json())
    put("balance", e.balance?.let(::money) ?: JsonNull)
    put("date", e.date?.toString().json())
    put("parsed_by", e.parsedBy.name)
    put("confidence", e.confidence)
}

internal fun notice(notice: MessageNotice): JsonObject = when (notice) {
    is MessageNotice.CardStatement -> buildJsonObject {
        put("type", "card_statement")
        put("card_last4", notice.cardLast4)
        put("statement_date", notice.statementDate.toString())
        put("total_due", money(notice.totalDue))
        put("min_due", money(notice.minDue))
        put("due_date", notice.dueDate.toString())
    }

    is MessageNotice.UpcomingMandateDebit -> buildJsonObject {
        put("type", "upcoming_mandate_debit")
        put("amount", money(notice.amount))
        put("account_last4", notice.accountLast4)
        put("payee", notice.payee)
        put("debit_on", notice.debitOn.toString())
    }
}

internal fun money(m: Money): JsonObject = buildJsonObject {
    put("minor", m.minor)
    put("currency", m.currency.code)
}

internal val IngestResult.kind: String
    get() = when (this) {
        is IngestResult.Accepted -> "accepted"
        is IngestResult.Notice -> "notice"
        is IngestResult.NeedsReview -> "needs_review"
        is IngestResult.Dropped -> "dropped"
        is IngestResult.Duplicate -> "duplicate"
    }

internal fun String?.json(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull

/** What the pipeline made of one message: its result, class and rule, and the reading or notice. */
internal fun ingestResult(result: IngestResult): JsonObject = buildJsonObject {
    put("result", result.kind)
    when (result) {
        is IngestResult.Accepted -> {
            put("class", result.classification.messageClass.name)
            put("rule", result.classification.rule)
            put("extraction", extraction(result.captured.extraction))
        }

        is IngestResult.Notice -> {
            put("class", result.classification.messageClass.name)
            put("rule", result.classification.rule)
            put("notice", notice(result.notice))
        }

        is IngestResult.NeedsReview -> {
            put("class", result.classification.messageClass.name)
            put("rule", result.classification.rule)
            putJsonArray("reasons") { result.item.reasons.forEach { add(it.name) } }
            result.item.proposal?.let { put("extraction", extraction(it)) }
        }

        is IngestResult.Dropped -> {
            put("class", result.classification.messageClass.name)
            put("rule", result.classification.rule)
        }

        is IngestResult.Duplicate -> Unit
    }
}
