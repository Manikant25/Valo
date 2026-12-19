package com.manikant.valo.domain.ingest.validation

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.domain.ingest.INDIA_CONFIG
import com.manikant.valo.domain.ingest.IngestConfig
import com.manikant.valo.domain.ingest.fixtures.FixtureMessage
import com.manikant.valo.domain.ingest.fixtures.Fixtures
import com.manikant.valo.domain.ingest.review.ReviewReason
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The validator against generator v1's transaction messages: the true reading of every message
 * passes the text checks, and corrupted readings (as a model might produce) are caught. Each
 * inbox is replayed in arrival order; corrupted readings are checked against the balance chains
 * the true readings built so far, and never recorded.
 */
class ValidatorFixtureTest {

    private val llmConfidence = IngestConfig.fraction(IngestConfig().llmConfidencePercent)

    private fun ExtractedTransaction.asLlm() = copy(parsedBy = ParsedBy.LLM, confidence = llmConfidence)

    /** Corruptions; `null` where one doesn't apply to the message. */
    private val corruptions: Map<String, (ExtractedTransaction) -> ExtractedTransaction?> = mapOf(
        "amount off by one rupee" to { it.copy(amount = it.amount + Money.ofMajor(1, it.amount.currency)) },
        "amount ten times" to { it.copy(amount = it.amount * TEN) },
        "date a day later" to { e -> e.date?.let { e.copy(date = it.plus(1, DateTimeUnit.DAY)) } },
        "balance off by one rupee" to { e -> e.balance?.let { e.copy(balance = it - Money.ofMajor(1, it.currency)) } },
        "account digits changed" to
            { e -> e.accountLast4?.let { e.copy(accountLast4 = it.reversed().takeIf { r -> r != it } ?: "0000") } },
        "merchant invented" to { it.copy(merchant = "QUICKMART ONLINE") },
        "reference changed" to
            { e -> e.refNo?.let { e.copy(refNo = it.dropLast(1) + if (it.last() == '9') '0' else '9') } },
        SWAP_CREDIT to { e -> e.takeIf { it.direction == Direction.CREDIT }?.let(::swapped) },
        SWAP_DEBIT to { e -> e.takeIf { it.direction == Direction.DEBIT }?.let(::swapped) },
    )

    private fun swapped(e: ExtractedTransaction): ExtractedTransaction? =
        e.balance?.takeIf { it != e.amount }?.let { e.copy(amount = it, balance = e.amount) }

    private class Tally(var applied: Int = 0, var caught: Int = 0)

    @Test
    fun `true readings pass, corrupted readings are caught`() {
        val falseRejects = mutableListOf<String>()
        val chainChecks = mutableMapOf<BalanceCheck, Int>()
        val tallies = corruptions.keys.associateWith { Tally() }
        Fixtures.PERSONAS.forEach { name ->
            val validator = ExtractionValidator(INDIA_CONFIG)
            transactionMessages(name).forEach { message ->
                val truth = message.truthExtraction().asLlm()
                corruptions.forEach { (label, corrupt) ->
                    val corrupted = corrupt(truth) ?: return@forEach
                    val tally = tallies.getValue(label)
                    tally.applied++
                    if (!validator.validate(message.raw, corrupted).accepted) tally.caught++
                }
                val validation = validator.validate(message.raw, truth)
                chainChecks.merge(validation.balance, 1, Int::plus)
                val textProblems = validation.reasons - SOFT_REASONS
                if (textProblems.isNotEmpty()) falseRejects += "$textProblems ${message.raw.body}"
                validator.record(message.raw, truth)
            }
        }
        println("Validator, v1 true readings: text checks rejected ${falseRejects.size}; balance chains $chainChecks")
        tallies.forEach { (label, tally) -> println("  corrupted ($label): caught ${tally.caught}/${tally.applied}") }
        assertEquals(falseRejects.joinToString("\n"), emptyList<String>(), falseRejects)
        tallies.filterKeys { it != SWAP_CREDIT && it != SWAP_DEBIT }.forEach { (label, tally) ->
            assertEquals(label, tally.applied, tally.caught)
        }
        // On a credit, previous + amount = balance tells the two apart. On a debit, previous =
        // amount + balance either way: only the next message's check can expose the swap.
        val credit = tallies.getValue(SWAP_CREDIT)
        assertTrue("credit swaps caught ${credit.caught}/${credit.applied}", credit.caught * 100 >= credit.applied * 95)
    }

    private fun transactionMessages(persona: String): List<FixtureMessage> =
        Fixtures.persona(persona, "v1").messages.filter { it.truth.isTxn }.sortedBy { it.raw.receivedAt }

    private companion object {
        const val TEN = 10
        const val SWAP_CREDIT = "amount and balance swapped, credit"
        const val SWAP_DEBIT = "amount and balance swapped, debit"
        val SOFT_REASONS = setOf(ReviewReason.LOW_CONFIDENCE, ReviewReason.BALANCE_DOES_NOT_ADD_UP)
    }
}
