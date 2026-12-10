package com.manikant.valo.domain.ingest.fixtures

import com.manikant.valo.core.model.ExtractedTransaction

/**
 * The fields a parser is scored on, as in the S1 template spike: everything but the kind, which
 * the ledger's KindClassifier settles from structure. A parse with any wrong field is wrong.
 */
object FieldCheck {

    /** The names of the fields of [parsed] that differ from [truth]; empty when the parse is right. */
    fun wrongFields(parsed: ExtractedTransaction, truth: Truth): List<String> = buildList {
        if (parsed.amount != truth.amount) add("amount")
        if (parsed.direction != truth.direction) add("direction")
        if (parsed.accountLast4 != truth.accountLast4) add("account_last4")
        if (parsed.merchant != truth.merchant) add("merchant")
        if (parsed.refNo != truth.refNo) add("ref_no")
        if (parsed.balance != truth.balance) add("balance")
        if (parsed.date != truth.date) add("date")
    }
}

/** Hits and correct parses per format. */
class FormatTally {
    private class Row(var messages: Int = 0, var parsed: Int = 0, var correct: Int = 0)

    private val rows = sortedMapOf<String, Row>()

    fun seen(formatId: String) {
        rows.getOrPut(formatId, ::Row).messages++
    }

    fun parsed(formatId: String, correct: Boolean) {
        val row = rows.getOrPut(formatId, ::Row)
        row.parsed++
        if (correct) row.correct++
    }

    val messages: Int get() = rows.values.sumOf { it.messages }
    val parsed: Int get() = rows.values.sumOf { it.parsed }
    val correct: Int get() = rows.values.sumOf { it.correct }

    fun print(title: String) {
        println("$title: coverage $parsed/$messages, precision $correct/$parsed")
        rows.forEach { (format, row) ->
            println("  $format: coverage ${row.parsed}/${row.messages}, precision ${row.correct}/${row.parsed}")
        }
    }
}
