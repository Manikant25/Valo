package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind

/**
 * Merges observations of the same movement into one [Draft]: the bank's SMS and the UPI app's
 * notification for one payment become one transaction with two sources.
 *
 * Two observations describe the same movement when they agree on amount, direction and
 * instrument (or, for a notification that prints no number, on the instrument type), neither is
 * a failed debit unless both are, and either
 * - both print a reference and it is the same, within [LedgerConfig.sameReferenceWindow]; or
 * - at least one prints none, they come from different source types (a channel never repeats
 *   itself for one payment) and they arrive within [LedgerConfig.duplicateWindow].
 *
 * Different references never merge. Among several fits, a shared reference wins, then the
 * closest in time.
 */
internal class DuplicateMerger(private val config: LedgerConfig) {

    private data class Key(val minor: Long, val currency: String, val direction: Direction)

    /** [observations] must be in arrival order; drafts take the id of their first observation. */
    fun merge(observations: List<Observation>): List<Draft> {
        val drafts = mutableListOf<Draft>()
        val index = mutableMapOf<Key, MutableList<Draft>>()
        observations.forEach { observation ->
            val key = Key(observation.amount.minor, observation.amount.currency.code, observation.direction)
            val bucket = index.getOrPut(key) { mutableListOf() }
            val match = bucket.filter { fits(it, observation) }
                .minWithOrNull(compareBy({ !sameReference(it.refNo, observation.refNo) }, { it.gapTo(observation) }))
            if (match != null) {
                match.add(observation)
            } else {
                val draft = Draft("t-${observation.rawRef}", observation)
                bucket += draft
                drafts += draft
            }
        }
        return drafts
    }

    private fun fits(draft: Draft, observation: Observation): Boolean {
        val bothFailed = (draft.kindHint == TxnKind.FAILED) == (observation.kindHint == TxnKind.FAILED)
        val bothReferenced = draft.refNo != null && observation.refNo != null
        if (!bothFailed || !sameInstrument(draft, observation, bothReferenced)) return false
        val gap = draft.gapTo(observation)
        return if (bothReferenced) {
            sameReference(draft.refNo, observation.refNo) && gap <= config.sameReferenceWindow
        } else {
            observation.sourceType !in draft.sourceTypes && gap <= config.duplicateWindow
        }
    }

    /**
     * Same id, else the same instrument type. A source that names no instrument at all ("AutoPay
     * payment successful, UPI Ref …") can still merge, but only on a shared reference.
     */
    private fun sameInstrument(draft: Draft, observation: Observation, bothReferenced: Boolean): Boolean {
        val mine = draft.instrumentId
        val theirs = observation.instrument.instrumentId
        val myType = draft.instrumentType
        val theirType = observation.instrument.type
        return when {
            mine != null && theirs != null -> mine == theirs
            myType != null && theirType != null -> myType == theirType
            else -> bothReferenced
        }
    }
}
