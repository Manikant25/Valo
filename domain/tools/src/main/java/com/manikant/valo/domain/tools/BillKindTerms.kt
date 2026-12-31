package com.manikant.valo.domain.tools

/**
 * A kind-of-bill term ("electricity", [FilterTerm.BILL_CONCEPT]) as [ledger]'s payees of that kind
 * ([ToolLedger.billKinds]), or, when it has none, a term with no filter marked
 * [ResolvedTerm.noneOfKind], so the tools say none was found instead of answering with other bills
 * (#270). Other terms are returned as they are.
 */
internal fun ResolvedTerm.ofKind(ledger: ToolLedger): ResolvedTerm {
    if (!concept.startsWith(FilterTerm.BILL_CONCEPT)) return this
    val kind = concept.removePrefix(FilterTerm.BILL_CONCEPT)
    val payees = ledger.billKinds.filterValues { it == kind }.keys.map { ledger.names[it] ?: it }.distinct().sorted()
    return if (payees.isEmpty()) {
        copy(categories = emptyList(), merchants = emptyList(), noneOfKind = kind)
    } else {
        copy(categories = emptyList(), merchants = payees)
    }
}
