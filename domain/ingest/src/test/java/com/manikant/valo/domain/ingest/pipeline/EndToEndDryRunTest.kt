package com.manikant.valo.domain.ingest.pipeline

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.INDIA_CONFIG
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ingest.fixtures.FixtureMessage
import com.manikant.valo.domain.ingest.fixtures.Fixtures
import com.manikant.valo.domain.ingest.fixtures.Persona
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.domain.ingest.text.Senders
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.InstrumentRegistry
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.ledger.Reconciler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The end-to-end dry run without any model: generator v1 inboxes (4 personas × 12 months) →
 * [IngestPipeline] → the ledger's [Reconciler]. Card statement notices become the card cycles.
 *
 * A truth transaction counts as reconstructed when exactly one ledger transaction holds its
 * messages, holds no other transaction's messages, and has its amount, direction and kind (and
 * its account or card digits, where the truth has them). The share over truth transactions that
 * at least one message describes is the LLM-off baseline the PLAN asks for.
 *
 * Second scenario: the user confirms each review item as it appears (simulated with the truth),
 * teaching learned templates; this shows how far confirmations alone go without a model.
 */
class EndToEndDryRunTest {

    private class Outcome(
        val persona: String,
        val described: Int,
        val reconstructed: Int,
        val transferLegs: Int,
        val transferLegsReconstructed: Int,
        val wrong: List<String>,
        val wrongMerges: Int,
        val reviewItems: Int,
        val confirmations: Int,
        val acceptedNoise: List<String>,
    )

    private fun run(persona: Persona, confirmReviews: Boolean): Outcome = runBlocking {
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val byId = persona.messages.associateBy { it.id }
        val captured = mutableListOf<CapturedTransaction>()
        val statements = mutableListOf<Pair<FixtureMessage, MessageNotice.CardStatement>>()
        var reviewItems = 0
        var confirmations = 0
        persona.messages.sortedBy { it.raw.receivedAt }.forEach { message ->
            when (val result = pipeline.process(message.raw)) {
                is IngestResult.Accepted -> captured += result.captured

                is IngestResult.Notice ->
                    (result.notice as? MessageNotice.CardStatement)?.let { statements += message to it }

                is IngestResult.NeedsReview -> {
                    reviewItems++
                    if (confirmReviews && message.truth.isTxn) {
                        confirmations++
                        captured += pipeline.confirm(result.item.id, message.truthExtraction()).captured
                    }
                }

                is IngestResult.Dropped, is IngestResult.Duplicate -> Unit
            }
        }
        val acceptedNoise = captured.map { byId.getValue(it.message.id) }.filter { !it.truth.isTxn }.map { it.raw.body }
        val registry = InstrumentRegistry(regions = INDIA)
        val cycles = statements.map { (message, notice) ->
            val issuer = INDIA.senderCode(message.raw.sender)
            val card = registry.numbered(notice.cardLast4, InstrumentType.CREDIT_CARD, issuer)
            val unpaid = Money.zero(notice.totalDue.currency)
            CardCycle(card.id, notice.statementDate, notice.dueDate, notice.totalDue, notice.minDue, unpaid)
        }
        val ledger = Reconciler(registry).reconcile(captured, cycles = cycles)
        compare(persona, ledger, byId, reviewItems, confirmations, acceptedNoise)
    }

    private fun compare(
        persona: Persona,
        ledger: ReconciledLedger,
        byId: Map<String, FixtureMessage>,
        reviewItems: Int,
        confirmations: Int,
        acceptedNoise: List<String>,
    ): Outcome {
        val described = persona.messages.flatMap { it.ledgerIds }.toSet()
        val truthIdsOf = ledger.sources.groupBy { it.transactionId }
            .mapValues { (_, sources) -> sources.flatMap { byId.getValue(it.rawRef).ledgerIds }.toSet() }
        val instruments = ledger.instruments.associateBy { it.id }
        val wrong = mutableListOf<String>()
        var reconstructed = 0
        var transferLegsReconstructed = 0
        var wrongMerges = 0
        val holders = ledger.transactions.groupBy { truthIdsOf[it.id].orEmpty().singleOrNull() }
        ledger.transactions.filter { truthIdsOf[it.id].orEmpty().size > 1 }.forEach { wrongMerges++ }
        persona.transactions.filter { it.id in described }.forEach { truth ->
            val held = holders[truth.id].orEmpty()
            val txn = held.singleOrNull() ?: return@forEach
            val expectedLast4 = listOfNotNull(truth.instrumentId, truth.via).mapNotNull { persona.instrumentLast4[it] }
            val last4 = instruments[txn.instrumentId]?.last4
            val sameInstrument = expectedLast4.isEmpty() || last4 == null || last4 in expectedLast4
            val sameFields = txn.amount == truth.amount && txn.direction == truth.direction && txn.kind == truth.kind
            if (sameFields && sameInstrument) {
                reconstructed++
                if (truth.kind == TxnKind.INTERNAL_TRANSFER) transferLegsReconstructed++
            } else {
                wrong += "${truth.id}: ${truth.kind} ${truth.direction} ${truth.amount.minor} vs " +
                    "${txn.kind} ${txn.direction} ${txn.amount.minor} ($expectedLast4 vs $last4)"
            }
        }
        return Outcome(
            persona.name,
            described.size,
            reconstructed,
            persona.transactions.count { it.id in described && it.kind == TxnKind.INTERNAL_TRANSFER },
            transferLegsReconstructed,
            wrong,
            wrongMerges,
            reviewItems,
            confirmations,
            acceptedNoise,
        )
    }

    private fun report(title: String, outcomes: List<Outcome>) {
        val described = outcomes.sumOf { it.described }
        val reconstructed = outcomes.sumOf { it.reconstructed }
        val share = percent(reconstructed, described)
        println("End-to-end, $title: $reconstructed/$described truth transactions reconstructed ($share)")
        println(
            "  internal transfer legs: ${outcomes.sumOf { it.transferLegsReconstructed }}/" +
                "${outcomes.sumOf { it.transferLegs }} reconstructed",
        )
        outcomes.forEach {
            println(
                "  ${it.persona}: ${it.reconstructed}/${it.described} (${percent(it.reconstructed, it.described)}), " +
                    "transfer legs ${it.transferLegsReconstructed}/${it.transferLegs}, " +
                    "not reached ${it.described - it.reconstructed - it.wrong.size}, wrong ${it.wrong.size}, " +
                    "wrong merges ${it.wrongMerges}, review items ${it.reviewItems}, " +
                    "confirmations ${it.confirmations}",
            )
            it.wrong.take(MAX_LISTED).forEach { line -> println("    $line") }
        }
    }

    /** The share reconstructed, in tenths of a percent, is at least [floorPerMille]. */
    private fun assertAtLeast(outcomes: List<Outcome>, floorPerMille: Int) {
        val reconstructed = outcomes.sumOf { it.reconstructed }
        val described = outcomes.sumOf { it.described }
        assertTrue("$reconstructed/$described reconstructed", reconstructed * PER_MILLE >= described * floorPerMille)
    }

    private fun percent(part: Int, whole: Int) = "%.1f%%".format(part * PERCENT.toDouble() / whole)

    private val personas by lazy { Fixtures.PERSONAS.map { Fixtures.persona(it, "v1") } }

    @Test
    fun `templates alone, no model`() {
        val outcomes = personas.map { run(it, confirmReviews = false) }
        report("v1, templates only (LLM-off baseline)", outcomes)
        outcomes.forEach {
            assertEquals(it.acceptedNoise.joinToString("\n"), emptyList<String>(), it.acceptedNoise)
            assertEquals("${it.persona} wrong merges", 0, it.wrongMerges)
            assertEquals("${it.persona} transfer legs", it.transferLegs, it.transferLegsReconstructed)
        }
        assertAtLeast(outcomes, TEMPLATES_ONLY_FLOOR)
    }

    @Test
    fun `generator v0, templates alone`() {
        val outcomes = Fixtures.PERSONAS.map { run(Fixtures.persona(it, null), confirmReviews = false) }
        report("v0 (90 days, seen formats only), templates only", outcomes)
        outcomes.forEach {
            assertEquals(it.acceptedNoise.joinToString("\n"), emptyList<String>(), it.acceptedNoise)
            assertEquals("${it.persona} wrong merges", 0, it.wrongMerges)
        }
        assertAtLeast(outcomes, V0_TEMPLATES_ONLY_FLOOR)
    }

    @Test
    fun `templates plus the user confirming review items`() {
        val outcomes = personas.map { run(it, confirmReviews = true) }
        report("v1, templates + confirmed review items teaching learned templates", outcomes)
        outcomes.forEach {
            assertEquals(it.acceptedNoise.joinToString("\n"), emptyList<String>(), it.acceptedNoise)
            assertEquals("${it.persona} wrong merges", 0, it.wrongMerges)
        }
        assertAtLeast(outcomes, WITH_CONFIRMATIONS_FLOOR)
    }

    @Test
    fun `reserved formats fall through to review, never to the ledger or the bin`() = runBlocking {
        val reserved = Fixtures.reservedFormats()
        val messages = Fixtures.extractionSet().filter { it.formatId in reserved }
        val pipeline = IngestPipeline(INDIA_CONFIG)
        val results = messages.map { it to pipeline.process(it.raw) }
        val transactions = results.filter { it.first.truth.isTxn }
        val toReview = transactions.count { it.second is IngestResult.NeedsReview }
        val accepted = transactions.count { it.second is IngestResult.Accepted }
        val dropped = transactions.filter { it.second is IngestResult.Dropped }
        val reasons = transactions.mapNotNull { (it.second as? IngestResult.NeedsReview)?.item?.reasons }.flatten()
            .groupingBy { it }.eachCount()
        val noise = results.filter { !it.first.truth.isTxn }
        println(
            "Reserved formats (S1 extraction set, ${reserved.size} formats): " +
                "${transactions.size} transaction messages: " +
                "$toReview to review $reasons, $accepted accepted, ${dropped.size} dropped; " +
                "${noise.size} noise messages: ${noise.count { it.second is IngestResult.Dropped }} dropped, " +
                "${noise.count { (it.second as? IngestResult.Dropped)?.isScam == true }} flagged as scams",
        )
        assertEquals(0, accepted)
        assertEquals(dropped.joinToString("\n") { it.first.raw.body }, 0, dropped.size)
        assertEquals(transactions.size, toReview)
        assertTrue(reasons.keys.all { it == ReviewReason.NO_PARSER || it == ReviewReason.UNCLASSIFIED })
        assertTrue(noise.all { it.second is IngestResult.Dropped })
    }

    private companion object {
        const val PERCENT = 100
        const val PER_MILLE = 1000
        const val MAX_LISTED = 5

        /**
         * Floors just under what was measured (v1: 93.0% and 100%; v0: 99.2%), in tenths of a percent: a drop
         * means a template, the validator or the ledger regressed. Templates only, every v1 internal transfer
         * leg pairs: the IMPS debit and NEFT credit templates read the legs that used to wait for review.
         * What is left is not reached: formats without a built-in template, waiting for review.
         */
        const val TEMPLATES_ONLY_FLOOR = 929
        const val WITH_CONFIRMATIONS_FLOOR = 1000
        const val V0_TEMPLATES_ONLY_FLOOR = 990
    }
}
