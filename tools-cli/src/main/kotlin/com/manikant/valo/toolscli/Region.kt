package com.manikant.valo.toolscli

import com.manikant.valo.ai.assistant.AdvicePhrases
import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.FewShotBank
import com.manikant.valo.ai.assistant.FewShotExample
import com.manikant.valo.ai.assistant.SafetyGate
import com.manikant.valo.ai.assistant.ScamCheck
import com.manikant.valo.domain.ingest.IngestConfig
import com.manikant.valo.domain.ingest.ScamDetector
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.tools.CoreTerms
import com.manikant.valo.domain.tools.FilterTerm
import com.manikant.valo.packs.india.IndiaPack

/**
 * The active region packs, wired as `:core:data` wires them for the app (`PackSafety`,
 * `PackTermSource`, `PackExampleSelector`), so the evals run what a phone with these packs runs.
 * The generator's personas are Indian, so the default is the India pack.
 */
class Region(val active: ActiveRegions = ActiveRegions(listOf(IndiaPack))) {

    val scams = ScamDetector(active)

    val gate = SafetyGate(
        scams = ScamCheck { scams.rule(it) },
        advice = active.packs.flatMap { pack ->
            pack.adviceQuestions.map { AdvicePhrases(AdviceTopic.of(it.topic), it.phrases) }
        },
        scamQuestions = active.packs.flatMap { it.scamQuestions },
    )

    /** The core's fuzzy terms, then each pack's. */
    val terms: List<FilterTerm> = CoreTerms.ALL + active.packs.flatMap { pack ->
        pack.chatTerms.map { FilterTerm(it.concept, it.phrases, it.categories, it.merchants) }
    }

    /** The few-shot bank: the core examples, then each pack's in pack order. */
    val examples: List<FewShotExample> = FewShotBank.core +
        active.packs.flatMap { pack -> pack.chatExamples.map { FewShotExample(it.question, it.reply) } }

    /**
     * Read as the personas' phone reads them: their rupees for an amount printed without a
     * currency, and India's zone (pinned, so the baselines never depend on the desktop's zone).
     */
    val ingest = IngestConfig(regions = active, homeCurrency = PersonaFixture.CURRENCY, zone = Personas.ZONE)
}
