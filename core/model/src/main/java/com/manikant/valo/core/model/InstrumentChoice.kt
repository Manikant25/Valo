package com.manikant.valo.core.model

/**
 * What the user decided about one instrument the ledger discovered. Kept apart from the ledger,
 * which is rebuilt whole from what was captured: every rebuild applies the choices again, so the
 * user's labels, types and links survive it.
 *
 * - **Confirmed:** [instrument] as the user corrected it, with `confirmedByUser = true`.
 * - **Merged:** [mergedInto] names the instrument this one is really the same as; its messages and
 *   transactions go there. [instrument] keeps what was discovered, so the merge can be undone.
 * - **Not mine:** [notMine] leaves its messages out of the ledger (a parent's card alerts).
 */
data class InstrumentChoice(val instrument: Instrument, val mergedInto: String? = null, val notMine: Boolean = false) {
    val instrumentId: String get() = instrument.id

    init {
        require(mergedInto != instrument.id) { "an instrument can't be merged into itself" }
        require(mergedInto == null || !notMine) { "a merged instrument is the user's, so it can't be not mine" }
    }
}
