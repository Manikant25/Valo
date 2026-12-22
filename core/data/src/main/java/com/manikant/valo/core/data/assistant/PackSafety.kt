package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.AdvicePhrases
import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.SafetyGate
import com.manikant.valo.ai.assistant.ScamCheck
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.ingest.ScamDetector
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The safety gate for the active packs, the scam help to show when it stops a message, and the
 * packs' scam detector on its own ([scams]) for K-03, which judges a whole message, never a question.
 */
class Safety(val gate: SafetyGate, val help: ScamText, val scams: ScamCheck = ScamCheck.NONE)

/** Where the runtime gets its [Safety]: [PackSafety] in the app. */
fun interface SafetySource {
    suspend fun current(): Safety

    companion object {
        /** No pack: the generic scam rules, English declines and the generic scam help. */
        val CORE: SafetySource = PackSafety.safety(ActiveRegions.NONE).let { core -> SafetySource { core } }
    }
}

/**
 * The gate over the active packs' scam rules (the classifier's, through [ScamDetector]) and
 * advice phrases, with their scam help; made again when the packs change.
 */
class PackSafety(private val regions: RegionPackSource) : SafetySource {

    private val lock = Mutex()
    private var current: Pair<Set<String>, Safety>? = null

    override suspend fun current(): Safety {
        val active = regions.activeRegions()
        return lock.withLock {
            current?.takeIf { it.first == active.ids }?.second ?: safety(active).also { current = active.ids to it }
        }
    }

    companion object {
        fun safety(active: ActiveRegions): Safety {
            val detector = ScamDetector(active)
            val advice = active.packs.flatMap { pack ->
                pack.adviceQuestions.map { AdvicePhrases(AdviceTopic.of(it.topic), it.phrases) }
            }
            val help = active.scamHelp
            val scams = ScamCheck { detector.rule(it) }
            return Safety(
                gate = SafetyGate(scams, advice, active.packs.flatMap { it.scamQuestions }),
                help = ScamText(help.textKey, help.helpline, help.reportSite),
                scams = scams,
            )
        }
    }
}
