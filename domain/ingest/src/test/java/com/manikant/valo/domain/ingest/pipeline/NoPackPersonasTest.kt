package com.manikant.valo.domain.ingest.pipeline

import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.domain.ingest.IngestConfig
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.NO_PACK_CONFIG
import com.manikant.valo.domain.ingest.fixtures.FixtureMessage
import com.manikant.valo.domain.ingest.fixtures.Fixtures
import com.manikant.valo.domain.ingest.llm.FakeLlmExtractor
import com.manikant.valo.domain.ingest.llm.LlmExtractionReader
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The generator v1 personas (4 × 12 months) with **no region pack** (PROJECT §4, "Regions with no
 * pack"): India's formats, sender headers and currency markers are unknown, so nothing may reach
 * the ledger on the generic rules alone. Every transaction must wait for the model or the user;
 * with a model, what it reads must pass the validator, and nothing the model didn't read may be
 * taken as a transaction.
 */
class NoPackPersonasTest {

    private val personas by lazy { Fixtures.PERSONAS.map { Fixtures.persona(it, "v1") } }
    private val config = NO_PACK_CONFIG

    @Test
    fun `without a pack or a model, transactions wait in review and nothing reaches the ledger`() = runBlocking {
        val counts = personas.map { persona ->
            val pipeline = IngestPipeline(config)
            val results = persona.messages.sortedBy { it.raw.receivedAt }.map { it to pipeline.process(it.raw) }
            val transactions = results.filter { it.first.truth.isTxn }
            assertEquals("${persona.name}: accepted", 0, results.count { it.second is IngestResult.Accepted })
            assertEquals("${persona.name}: notices", 0, results.count { it.second is IngestResult.Notice })
            val lost = transactions.filter { it.second !is IngestResult.NeedsReview }
            assertTrue(
                "${persona.name}: transactions not sent to review:\n" +
                    lost.take(MAX_LISTED).joinToString("\n") { "${it.second} ${it.first.raw.body}" },
                lost.isEmpty(),
            )
            val reasons = transactions.flatMap { (it.second as IngestResult.NeedsReview).item.reasons }.toSet()
            assertTrue("${persona.name}: $reasons", reasons.all { it in WAITING_FOR_MODEL })
            Triple(persona.name, transactions.size, results.count { it.second is IngestResult.NeedsReview })
        }
        println(
            "No pack, no model, v1: " +
                counts.joinToString { (name, txns, review) -> "$name $txns transactions, $review messages to review" } +
                "; 0 accepted",
        )
    }

    @Test
    fun `without a pack, the model reads them and every accepted reading is the truth`() = runBlocking {
        val zone = TimeZone.of("Asia/Kolkata")
        val summary = personas.map { persona ->
            val byBody = persona.messages.associateBy { it.raw.id }
            val model = FakeLlmExtractor { request ->
                val message = byBody.getValue(request.message.id)
                if (!message.truth.isTxn) {
                    null
                } else {
                    val receivedOn = message.raw.receivedAt.toLocalDateTime(zone).date
                    LlmExtractionReader.printed(message.raw.body, message.truthExtraction(), receivedOn, emptyList())
                }
            }
            val pipeline = IngestPipeline(
                config,
                llmExtractor = model,
                llmClassifier = { raw -> if (byBody.getValue(raw.id).truth.isTxn) MessageClass.TRANSACTION else null },
            )
            val results = persona.messages.sortedBy { it.raw.receivedAt }.map { it to pipeline.process(it.raw) }
            val accepted = results.filter { it.second is IngestResult.Accepted }
            accepted.forEach { (message, result) -> assertMatchesTruth(message, result as IngestResult.Accepted) }
            val noise = accepted.filter { !it.first.truth.isTxn }
            assertTrue("${persona.name}: noise accepted: ${noise.map { it.first.raw.body }}", noise.isEmpty())
            val reasons = results.mapNotNull { (it.second as? IngestResult.NeedsReview)?.item?.reasons }.flatten()
                .groupingBy { it }.eachCount().toSortedMap()
            "${persona.name} ${accepted.size}/${results.count { it.first.truth.isTxn }} accepted, review $reasons"
        }
        println("No pack, model reading the truth, v1: ${summary.joinToString()}; every accepted reading correct")
    }

    private fun assertMatchesTruth(message: FixtureMessage, result: IngestResult.Accepted) {
        val read = result.captured.extraction
        val truth = message.truth
        assertEquals(message.raw.body, truth.amount, read.amount)
        assertEquals(message.raw.body, truth.direction, read.direction)
        assertEquals(message.raw.body, truth.balance, read.balance)
    }

    private companion object {
        /** A message the generic rules can't read waits for the model, or for the user without one. */
        val WAITING_FOR_MODEL = setOf(ReviewReason.UNCLASSIFIED, ReviewReason.NO_PARSER)

        const val MAX_LISTED = 8
    }
}
