package com.manikant.valo.feature.accounts.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.SourceType
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

/** What C-01 shows. */
internal sealed interface AccountsUiState {
    /** The stored ledger hasn't been read yet: skeletons. */
    data object Loading : AccountsUiState

    /** No instrument found yet, and none set aside as not the user's. */
    data object Empty : AccountsUiState

    data class Ready(
        /** Non-empty groups, in [AccountGroup] order: the ones to confirm first. */
        val groups: List<Pair<AccountGroup, List<InstrumentItem>>>,
        /** Instruments the user said aren't theirs, so they can take that back. */
        val notMine: List<Instrument>,
        /**
         * The ledger was read back after a restart and can't be rebuilt until messages are read
         * again: labels and types apply at once, transfer kinds at the next rebuild.
         */
        val restored: Boolean,
        /** A rebuild is running: the actions wait. */
        val busy: Boolean,
    ) : AccountsUiState {

        val items: List<InstrumentItem> get() = groups.flatMap { it.second }

        val toConfirm: Int get() = groups.firstOrNull { it.first == AccountGroup.TO_CONFIRM }?.second?.size ?: 0

        fun item(id: String): InstrumentItem? = items.firstOrNull { it.instrument.id == id }

        fun notMine(id: String): Instrument? = notMine.firstOrNull { it.id == id }

        /**
         * The instruments that can pay for one of [type]: a debit card spends from an account, UPI
         * from an account or a card.
         */
        fun fundingOptions(id: String, type: InstrumentType): List<Instrument> {
            val payers = FUNDED_BY[type].orEmpty()
            return items.map { it.instrument }.filter { it.id != id && it.type in payers }
        }

        /** Every other instrument, those of the same type first: what [id] could be the same as. */
        fun mergeOptions(id: String): List<Instrument> {
            val self = item(id)?.instrument ?: return emptyList()
            return items.map { it.instrument }.filter { it.id != id }
                .sortedWith(compareBy({ it.type != self.type }, { it.label }))
        }

        /**
         * One instrument that looks like the same as [id]: the same type and last-4 digits from
         * another sender, or the placeholder for an account or card no message printed the number of.
         */
        fun mergeSuggestion(id: String): Instrument? {
            val self = item(id)?.instrument?.takeUnless { it.confirmedByUser } ?: return null
            val sameType = items.map { it.instrument }.filter { it.id != id && it.type == self.type }
            return sameType.firstOrNull { self.last4 != null && it.last4 == self.last4 }
                ?: sameType.singleOrNull()?.takeIf { self.isPlaceholder || it.isPlaceholder }
        }

        private val Instrument.isPlaceholder: Boolean get() = last4 == null && id.endsWith(PLACEHOLDER_SUFFIX)
    }

    companion object {
        /** The types each type can be funded by; types missing here are never funded by another. */
        val FUNDED_BY: Map<InstrumentType, Set<InstrumentType>> = mapOf(
            InstrumentType.DEBIT_CARD to setOf(InstrumentType.BANK_ACCOUNT),
            InstrumentType.UPI_HANDLE to setOf(InstrumentType.BANK_ACCOUNT, InstrumentType.CREDIT_CARD),
            InstrumentType.UPI_LITE to setOf(InstrumentType.BANK_ACCOUNT),
            InstrumentType.WALLET to setOf(
                InstrumentType.BANK_ACCOUNT,
                InstrumentType.CREDIT_CARD,
                InstrumentType.DEBIT_CARD,
            ),
        )

        /** Card and pay-later accounts have statement and due days. */
        val BILLED: Set<InstrumentType> = setOf(InstrumentType.CREDIT_CARD, InstrumentType.BNPL)

        /** The ledger's id for an account or card known only by its type. */
        private const val PLACEHOLDER_SUFFIX = "-unknown"
    }
}

/** How C-01 groups instruments (APP_SPEC §8.5). */
internal enum class AccountGroup {
    TO_CONFIRM,
    BANK_ACCOUNTS,
    CARDS,
    UPI,
    WALLETS,
    PAY_LATER,
    CASH,
    ;

    companion object {
        fun of(instrument: Instrument): AccountGroup = when {
            !instrument.confirmedByUser -> TO_CONFIRM

            else -> when (instrument.type) {
                InstrumentType.BANK_ACCOUNT -> BANK_ACCOUNTS
                InstrumentType.CREDIT_CARD, InstrumentType.DEBIT_CARD -> CARDS
                InstrumentType.UPI_HANDLE -> UPI
                InstrumentType.UPI_LITE, InstrumentType.WALLET -> WALLETS
                InstrumentType.BNPL -> PAY_LATER
                InstrumentType.CASH -> CASH
            }
        }
    }
}

/** One instrument with what the ledger saw on it. */
internal data class InstrumentItem(
    val instrument: Instrument,
    /** The label of the instrument that pays for this one. */
    val fundedByLabel: String?,
    /** The currencies of the amounts seen on it, by ISO 4217 code; empty before any transaction. */
    val currencies: List<Currency>,
    val transactions: Int,
    val firstSeen: LocalDate?,
    val lastSeen: LocalDate?,
    /** Where its transactions were read from. */
    val sources: Set<SourceType>,
    /** The last balance a message or statement printed for it. */
    val balance: Money?,
    /** Instruments the user said are this one. */
    val mergedIn: List<Instrument>,
)

/** The screen's state from the pipeline's: every instrument with its evidence, grouped. */
internal fun PipelineState.toAccountsUiState(): AccountsUiState {
    val ledger = ledger
    val notMine = instrumentChoices.filter { it.notMine }.map { it.instrument }.sortedBy { it.label }
    return when {
        activity?.kind == ActivityKind.RESTORING -> AccountsUiState.Loading

        ledger.instruments.isEmpty() && notMine.isEmpty() -> AccountsUiState.Empty

        else -> AccountsUiState.Ready(
            groups = ledger.instruments.map { it.toItem(ledger, instrumentChoices) }
                .groupBy { AccountGroup.of(it.instrument) }
                .toSortedMap()
                .map { (group, items) -> group to items.sortedBy { it.instrument.label.lowercase() } },
            notMine = notMine,
            restored = restored,
            busy = activity != null,
        )
    }
}

private fun Instrument.toItem(ledger: LedgerView, choices: List<InstrumentChoice>): InstrumentItem {
    val own = ledger.transactionsOn(id)
    val zone = ledger.snapshot.zone
    val dates = own.map { it.occurredAt.toLocalDateTime(zone).date }
    return InstrumentItem(
        instrument = this,
        fundedByLabel = fundedBy?.let { ledger.instrument(it)?.label },
        currencies = own.map { it.amount.currency }.distinct().sortedBy { it.code },
        transactions = own.size,
        firstSeen = dates.minOrNull(),
        lastSeen = dates.maxOrNull(),
        sources = own.flatMap { txn -> ledger.sourcesOf(txn.id).map { it.sourceType } }.toSet(),
        balance = own.lastOrNull { it.balanceAfter != null }?.balanceAfter,
        mergedIn = choices.filter { it.mergedInto == id }.map { it.instrument }.sortedBy { it.label },
    )
}
