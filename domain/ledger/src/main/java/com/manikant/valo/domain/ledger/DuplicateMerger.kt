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
 * - at least one prints none, they arrive within [LedgerConfig.duplicateWindow], and
 *   - both print the balance after it and it is the same: the same alert posted twice, even on
 *     one channel (#243 QA-68); a second charge would have moved the balance; or
 *   - at most one prints a balance and they come from different source types (a channel never
 *     repeats itself for one payment, unless it repeats the alert word for word).
 *
 * Different references never merge, and neither do different balances (#243 §4.7: a real double
 * charge told once by SMS and once by an app notification stays two). Among several fits, a shared
 * reference wins, then the closest in time.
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
            val balances = balancesAgree(draft, observation)
            val otherChannel = observation.sourceType !in draft.sourceTypes
            gap <= config.duplicateWindow && (balances == true || (balances == null && otherChannel))
        }
    }

    /**
     * Whether the balances printed after the movement agree: `null` unless both [draft] and
     * [observation] print one in the same currency.
     */
    private fun balancesAgree(draft: Draft, observation: Observation): Boolean? = observation.balance?.let { theirs ->
        draft.balances.filter { it.currency == theirs.currency }.takeIf { it.isNotEmpty() }?.let { theirs in it }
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
