package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.fixtures.FixtureMessage
import com.manikant.valo.domain.ingest.fixtures.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The classifier against every synthetic message: generator v0 and v1 inboxes (each message's
 * `class`), and the S1 extraction set, whose held-out split includes the formats reserved from
 * every inbox.
 */
class ClassifierFixtureTest {

    private val classifier = MessageClassifier(INDIA)

    private val inboxes: List<FixtureMessage> by lazy {
        listOf(null, "v1").flatMap { version -> Fixtures.PERSONAS.flatMap { Fixtures.persona(it, version).messages } }
    }

    private val extractionSet by lazy { Fixtures.extractionSet() }

    @Test
    fun `every inbox message gets its class`() {
        val report = ClassReport(inboxes.map { it to classifier.classify(it.raw) })
        report.print("v0+v1 inboxes")
        assertEquals("misclassified:\n" + report.errors(), 0, report.wrong)
    }

    @Test
    fun `noise is never a transaction and scams are always flagged, held-out formats included`() {
        val all = inboxes + extractionSet
        val noiseAsTransaction = all.filter {
            it.expectedClass != MessageClass.TRANSACTION &&
                classifier.classify(it.raw).messageClass == MessageClass.TRANSACTION
        }
        assertEquals(
            noiseAsTransaction.joinToString("\n") {
                it.raw.body
            },
            emptyList<FixtureMessage>(),
            noiseAsTransaction,
        )
        val missedScams = all.filter {
            it.expectedClass == MessageClass.SCAM && classifier.classify(it.raw).messageClass != MessageClass.SCAM
        }
        assertEquals(missedScams.joinToString("\n") { it.raw.body }, emptyList<FixtureMessage>(), missedScams)
    }

    @Test
    fun `the extraction set, reserved formats reported separately`() {
        val reserved = Fixtures.reservedFormats()
        val (held, rest) = extractionSet.partition { it.formatId in reserved }
        val restReport = ClassReport(rest.map { it to classifier.classify(it.raw) })
        val heldReport = ClassReport(held.map { it to classifier.classify(it.raw) })
        restReport.print("extraction set, formats seen in v1")
        heldReport.print("extraction set, reserved formats")
        assertEquals("misclassified:\n" + restReport.errors(), 0, restReport.wrong)
        // Rules are not tuned on reserved formats. A miss there may only be a transaction left
        // uncertain and flagged, so it reaches the LLM fallback or review instead of being dropped.
        held.forEach {
            val result = classifier.classify(it.raw)
            if (result.messageClass != it.expectedClass) {
                assertEquals(it.raw.body, MessageClass.TRANSACTION, it.expectedClass)
                assertTrue(it.raw.body, !result.certain && result.mayBeTransaction)
            }
        }
    }

    @Test
    fun `failed and reversed payments are transactions with their outcome`() {
        val all = inboxes + extractionSet
        val failed = all.filter { it.truth.kind == TxnKind.FAILED }
        val reversed = all.filter { it.truth.kind == TxnKind.REVERSAL }
        assertTrue(failed.isNotEmpty() && reversed.isNotEmpty())
        failed.forEach { assertEquals(it.raw.body, TxnOutcome.FAILED, classifier.classify(it.raw).outcome) }
        reversed.forEach { assertEquals(it.raw.body, TxnOutcome.REVERSAL, classifier.classify(it.raw).outcome) }
        val others = all.filter { it.truth.isTxn && it.truth.kind !in setOf(TxnKind.FAILED, TxnKind.REVERSAL) }
        val wrongOutcome = others.filter { classifier.classify(it.raw).outcome != null }
        assertEquals(wrongOutcome.joinToString("\n") { it.raw.body }, 0, wrongOutcome.size)
    }

    /** Per-class precision and recall over (message, classification) pairs. */
    private class ClassReport(private val rows: List<Pair<FixtureMessage, Classification>>) {
        val wrong: Int get() = rows.count { (m, c) -> m.expectedClass != c.messageClass }

        fun errors(): String = rows.filter { (m, c) -> m.expectedClass != c.messageClass }
            .joinToString("\n") { (m, c) ->
                "${m.expectedClass} -> ${c.messageClass} (${c.rule}) ${m.formatId}: ${m.raw.body}"
            }

        fun print(title: String) {
            println("Classifier, $title: ${rows.size - wrong}/${rows.size} correct")
            MessageClass.entries.forEach { cls ->
                val expected = rows.count { it.first.expectedClass == cls }
                val predicted = rows.count { it.second.messageClass == cls }
                val hit = rows.count { it.first.expectedClass == cls && it.second.messageClass == cls }
                if (expected + predicted > 0) println("  $cls: recall $hit/$expected, precision $hit/$predicted")
            }
        }
    }
}
