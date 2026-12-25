package com.manikant.valo.domain.ingest.learned

import com.manikant.valo.domain.ingest.INDIA
import com.manikant.valo.domain.ingest.INDIA_CURRENCIES
import com.manikant.valo.domain.ingest.fixtures.FieldCheck
import com.manikant.valo.domain.ingest.fixtures.FixtureMessage
import com.manikant.valo.domain.ingest.fixtures.Fixtures
import com.manikant.valo.domain.ingest.fixtures.FormatTally
import com.manikant.valo.domain.ingest.templates.TemplateParser
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How far one confirmation goes: replays each generator v1 inbox (12 months) in arrival order.
 * A transaction message no learned template reads is "confirmed" by the user (simulated with the
 * ground truth) and teaches a template; every later message a learned template reads is scored
 * on all fields but the kind. Learning only from confirmations is the S1 "confirmed" mode, which
 * reached 100% precision on v0.
 */
class LearnedTemplateReplayTest {

    private val zone = TimeZone.of("Asia/Kolkata")
    private val builtIn = TemplateParser(INDIA)

    private class Replay(val tally: FormatTally, val confirmations: Int, val templates: Int, val wrong: List<String>)

    private fun replay(messages: List<FixtureMessage>, include: (FixtureMessage) -> Boolean): Replay {
        val learned = LearnedTemplates(currencies = INDIA_CURRENCIES, regions = INDIA)
        val tally = FormatTally()
        val wrong = mutableListOf<String>()
        var confirmations = 0
        messages.filter { it.truth.isTxn && include(it) }.sortedBy { it.raw.receivedAt }.forEach { message ->
            val day = message.raw.receivedAt.toLocalDateTime(zone).date
            tally.seen(message.formatId)
            val match = learned.parse(message.raw, day)
            if (match == null) {
                confirmations++
                learned.learn(message.raw, message.truthExtraction(), day)
                return@forEach
            }
            val fields = FieldCheck.wrongFields(match.extraction, message.truth)
            tally.parsed(message.formatId, fields.isEmpty())
            if (fields.isNotEmpty()) wrong += "${message.formatId} $fields: ${message.raw.body}"
        }
        return Replay(tally, confirmations, learned.all.size, wrong)
    }

    private fun personas() = Fixtures.PERSONAS.map { Fixtures.persona(it, "v1") }

    @Test
    fun `learned templates read later messages without a wrong field`() {
        val replays = personas().map { replay(it.messages) { true } }
        report("all transaction formats, built-in templates off", replays)
        val wrong = replays.flatMap { it.wrong }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
        val parsed = replays.sumOf { it.tally.parsed }
        val total = replays.sumOf { it.tally.messages }
        assertTrue("coverage $parsed/$total", parsed * 100 >= total * MIN_COVERAGE_PERCENT)
    }

    @Test
    fun `on the formats no built-in template knows`() {
        val replays = personas().map { persona ->
            replay(persona.messages) { it.formatId !in builtIn.formatIds }
        }
        report("formats without a built-in template", replays)
        val wrong = replays.flatMap { it.wrong }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    private fun report(title: String, replays: List<Replay>) {
        println(
            "Learned templates, v1, $title: ${replays.sumOf { it.confirmations }} confirmations taught " +
                "${replays.sumOf { it.templates }} templates",
        )
        replays.forEachIndexed { i, replay ->
            println(
                "  ${Fixtures.PERSONAS[i]}: later messages read ${replay.tally.parsed}/${replay.tally.messages}, " +
                    "correct ${replay.tally.correct}/${replay.tally.parsed}, confirmations ${replay.confirmations}",
            )
        }
    }

    private companion object {
        /** S1 reached 87.1% on v0 in confirmed mode; v1 is longer, so templates are reused more. */
        const val MIN_COVERAGE_PERCENT = 85
    }
}
