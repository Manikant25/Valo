package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice

/**
 * The user's [InstrumentChoice]s, looked up the way the ledger needs them: which instrument a
 * discovered id really is (merges), which instruments aren't the user's, and which instruments
 * the registry starts from before anything is discovered.
 */
class InstrumentChoices(choices: Collection<InstrumentChoice> = emptyList()) {

    private val byId: Map<String, InstrumentChoice> = choices.associateBy { it.instrumentId }

    init {
        require(byId.size == choices.size) { "one choice per instrument" }
    }

    /** Every choice, sorted by instrument id. */
    val all: List<InstrumentChoice> = byId.values.sortedBy { it.instrumentId }

    /**
     * Instruments as the user left them (confirmed, pinned as a merge target, or not theirs), for
     * the registry to start from. Merged-away instruments aren't among them: they live on as the
     * instrument they were merged into.
     */
    val seeds: List<Instrument> = all.filter { it.mergedInto == null }.map { it.instrument }

    fun of(id: String): InstrumentChoice? = byId[id]

    /**
     * The instrument whose transactions [id]'s belong to: the end of its merge chain, or [id]
     * itself. A chain that loops stops before it repeats.
     */
    fun canonicalId(id: String): String {
        var current = id
        val seen = mutableSetOf(id)
        while (true) {
            val next = byId[current]?.mergedInto ?: return current
            if (!seen.add(next)) return current
            current = next
        }
    }

    /** The user said [id] (or the instrument it was merged into) isn't theirs. */
    fun isNotMine(id: String): Boolean = byId[canonicalId(id)]?.notMine == true

    /** Ids merged into [id], directly or through a chain. */
    fun mergedInto(id: String): List<String> =
        all.filter { it.mergedInto != null && it.instrumentId != id && canonicalId(it.instrumentId) == id }
            .map { it.instrumentId }

    /**
     * [instrument] with its funding pointing at the instrument a merge made of it; never at itself
     * or at one that isn't the user's.
     */
    fun withFunding(instrument: Instrument): Instrument {
        val funding = instrument.fundedBy?.let(::canonicalId)?.takeUnless { it == instrument.id || isNotMine(it) }
        return if (funding == instrument.fundedBy) instrument else instrument.copy(fundedBy = funding)
    }

    fun isEmpty(): Boolean = byId.isEmpty()
}
