package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import kotlin.time.Instant

/**
 * One money movement after duplicate merging and before its kind is settled: what
 * [KindClassifier] reads.
 */
data class TxnCandidate(
    val id: String,
    val instrumentId: String,
    val amount: Money,
    val direction: Direction,
    val occurredAt: Instant,
    /** UPI RRN, IMPS/NEFT reference or card auth code, when a source printed one. */
    val refNo: String?,
    /** The merchant or payee as each source printed it: a name, a card descriptor or a UPI ID. */
    val counterparties: List<String>,
    /** The kind the parser read from the text. Structure (a matching leg, an own payee) can override it. */
    val kindHint: TxnKind,
    /**
     * [kindHint] came from the model alone, which reads a kind less reliably than a template: a
     * "card bill payment" it reads needs a payee that says so ([KindClassifier]).
     */
    val hintByModel: Boolean = false,
) {
    init {
        require(!amount.isNegative) { "amount is a magnitude; use direction for the sign" }
    }
}

/** The settled kind of every candidate, and the links between them. */
data class Classification(val kinds: Map<String, TxnKind>, val links: List<TxnLink>)

internal val CANDIDATE_ORDER: Comparator<TxnCandidate> = compareBy<TxnCandidate>({ it.occurredAt }, { it.id })

/** References compare without case or surrounding space. */
internal fun sameReference(a: String?, b: String?): Boolean =
    a != null && b != null && a.trim().equals(b.trim(), ignoreCase = true)
