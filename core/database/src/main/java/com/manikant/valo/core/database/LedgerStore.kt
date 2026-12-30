package com.manikant.valo.core.database

import androidx.room.withTransaction
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.database.entity.FxRateEntity
import com.manikant.valo.core.database.entity.LedgerInputEntity
import com.manikant.valo.core.database.mapper.toEntity
import com.manikant.valo.core.database.mapper.toModel
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** A whole reconciled ledger as the database holds it. */
data class StoredLedger(
    val instruments: List<Instrument>,
    val transactions: List<Transaction>,
    val sources: List<TxnSource>,
    val links: List<TxnLink>,
    val cycles: List<CardCycle>,
    /** Rates the user's cards billed spends abroad at, worked out with the ledger. */
    val billedRates: List<FxRate> = emptyList(),
) {
    companion object {
        val EMPTY = StoredLedger(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}

/**
 * The ledger as one unit, for the data layer: the reconciler rebuilds the whole ledger from what
 * was captured, so it is written back as a whole, in one database transaction, and readers never
 * see half of it. Learned templates, rules and the user's instrument choices are kept across
 * rebuilds.
 */
@Suppress("TooManyFunctions") // One read and one write per group of what the ledger keeps.
interface LedgerStore {

    /**
     * Opens the database (reads its key, opens the file, runs migrations) unless that has been
     * done already, so whatever starts the process can read the ledger without waiting for the
     * splash. Throws when the database can't be opened yet; safe to call again.
     */
    suspend fun open()

    /** Replaces every instrument, transaction, source, link and card cycle with [ledger]. */
    suspend fun replaceLedger(ledger: StoredLedger)

    suspend fun loadLedger(): StoredLedger

    suspend fun learnedTemplates(): List<LearnedTemplate>

    suspend fun saveLearnedTemplate(template: LearnedTemplate)

    suspend fun rules(): List<Rule>

    suspend fun replaceRules(rules: List<Rule>)

    /** What the user decided about instruments, for every rebuild to apply. */
    suspend fun instrumentChoices(): List<InstrumentChoice>

    /** Saves [choice], replacing any earlier one for the same instrument. */
    suspend fun saveInstrumentChoice(choice: InstrumentChoice)

    /** Forgets what the user decided about [instrumentId]: it is a discovered instrument again. */
    suspend fun deleteInstrumentChoice(instrumentId: String)

    /** Exchange rates the user set ("Set a rate"), one per currency pair and day. */
    suspend fun manualRates(): List<FxRate>

    /** Saves [rate], replacing the one the user set for the same pair and day (either way round). */
    suspend fun saveManualRate(rate: FxRate)

    /** Forgets the rate the user set for [from] → [to] on [day] (either way round). */
    suspend fun deleteManualRate(from: Currency, to: Currency, day: LocalDate)

    /** What the user changed about transactions, by transaction id. */
    suspend fun transactionEdits(): List<TransactionEdit>

    /** Saves [edit], replacing the transaction's earlier one. */
    suspend fun saveTransactionEdit(edit: TransactionEdit)

    suspend fun deleteTransactionEdit(transactionId: String)

    /** The stored inputs a rebuild needs that the phone can't read again (see [StoredInput]). */
    suspend fun ledgerInputs(): List<StoredInput>

    /** Saves [inputs], replacing any stored under the same id. */
    suspend fun saveLedgerInputs(inputs: List<StoredInput>)

    /**
     * Deletes the ledger and everything it is built from: its stored inputs, learned templates,
     * rules, instrument choices and stored model answers. What the user set up stays: goals,
     * budgets, cooling-off items, notes, the profile, chats and downloaded rates.
     */
    suspend fun clearLedger()

    /**
     * Deletes everything in the database: the ledger and its stored inputs, learned templates,
     * rules, instrument choices, goals, budgets and notes.
     */
    suspend fun clearAll()
}

/**
 * One input the ledger is rebuilt from that the phone can't read again after a restart: a
 * captured notification or an imported statement ([kind]), as JSON ([body]). Never message text.
 */
data class StoredInput(val id: String, val kind: String, val body: String)

/**
 * [LedgerStore] on the encrypted Room database. [database] is asked for only on [ioDispatcher],
 * so the first use never opens the database (or reads the Keystore) on the main thread.
 */
@Suppress("TooManyFunctions") // Implements LedgerStore, one method each.
class RoomLedgerStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    LedgerStore {

    override suspend fun open() = withContext(ioDispatcher) {
        database().openHelper.writableDatabase
        Unit
    }

    override suspend fun replaceLedger(ledger: StoredLedger) = withContext(ioDispatcher) {
        val db = database()
        db.withTransaction {
            // Sources and links cascade with their transactions, cycles with their instruments.
            db.transactionDao().deleteAll()
            db.cardCycleDao().deleteAll()
            db.instrumentDao().deleteAll()
            db.instrumentDao().upsertAll(ledger.instruments.map { it.toEntity() })
            db.transactionDao().upsertAll(ledger.transactions.map { it.toEntity() })
            db.transactionDao().upsertSources(ledger.sources.map { it.toEntity() })
            db.transactionDao().upsertLinks(ledger.links.map { it.toEntity() })
            ledger.cycles.forEach { db.cardCycleDao().upsert(it.toEntity()) }
            db.fxRateDao().deleteOrigin(FxRateEntity.BILLED)
            db.fxRateDao().upsertAll(ledger.billedRates.map { it.toEntity(FxRateEntity.BILLED) })
        }
    }

    override suspend fun loadLedger(): StoredLedger = withContext(ioDispatcher) {
        val db = database()
        db.withTransaction {
            val rows = db.transactionDao().getAllWithSources()
            StoredLedger(
                instruments = db.instrumentDao().getAll().map { it.toModel() },
                transactions = rows.map { it.transaction.toModel() },
                sources = rows.flatMap { row -> row.sources.map { it.toModel() } },
                links = db.transactionDao().getAllLinks().map { it.toModel() },
                cycles = db.cardCycleDao().getAll().map { it.toModel() },
                billedRates = db.fxRateDao().byOrigin(FxRateEntity.BILLED).map { it.toModel() },
            )
        }
    }

    override suspend fun learnedTemplates(): List<LearnedTemplate> = withContext(ioDispatcher) {
        database().learnedTemplateDao().getAll().map { it.toModel() }
    }

    override suspend fun saveLearnedTemplate(template: LearnedTemplate) = withContext(ioDispatcher) {
        database().learnedTemplateDao().upsert(template.toEntity())
    }

    override suspend fun rules(): List<Rule> = withContext(ioDispatcher) {
        database().ruleDao().getAll().map { it.toModel() }
    }

    override suspend fun replaceRules(rules: List<Rule>) = withContext(ioDispatcher) {
        val db = database()
        db.withTransaction {
            db.ruleDao().deleteAll()
            rules.forEach { db.ruleDao().upsert(it.toEntity()) }
        }
    }

    override suspend fun instrumentChoices(): List<InstrumentChoice> = withContext(ioDispatcher) {
        database().instrumentChoiceDao().getAll().map { it.toModel() }
    }

    override suspend fun saveInstrumentChoice(choice: InstrumentChoice) = withContext(ioDispatcher) {
        database().instrumentChoiceDao().upsert(choice.toEntity())
    }

    override suspend fun deleteInstrumentChoice(instrumentId: String) = withContext(ioDispatcher) {
        database().instrumentChoiceDao().delete(instrumentId)
    }

    override suspend fun manualRates(): List<FxRate> = withContext(ioDispatcher) {
        database().fxRateDao().byOrigin(FxRateEntity.MANUAL).map { it.toModel() }
    }

    override suspend fun saveManualRate(rate: FxRate) = withContext(ioDispatcher) {
        val dao = database().fxRateDao()
        dao.delete(FxRateEntity.MANUAL, rate.to.code, rate.from.code, rate.date.toString())
        dao.upsertAll(listOf(rate.toEntity(FxRateEntity.MANUAL)))
    }

    override suspend fun deleteManualRate(from: Currency, to: Currency, day: LocalDate) = withContext(ioDispatcher) {
        val dao = database().fxRateDao()
        dao.delete(FxRateEntity.MANUAL, from.code, to.code, day.toString())
        dao.delete(FxRateEntity.MANUAL, to.code, from.code, day.toString())
    }

    override suspend fun transactionEdits(): List<TransactionEdit> = withContext(ioDispatcher) {
        database().transactionEditDao().getAll().map { it.toModel() }
    }

    override suspend fun saveTransactionEdit(edit: TransactionEdit) = withContext(ioDispatcher) {
        database().transactionEditDao().upsert(edit.toEntity())
    }

    override suspend fun deleteTransactionEdit(transactionId: String) = withContext(ioDispatcher) {
        database().transactionEditDao().delete(transactionId)
    }

    override suspend fun ledgerInputs(): List<StoredInput> = withContext(ioDispatcher) {
        database().ledgerInputDao().getAll().map { StoredInput(it.id, it.kind, it.body) }
    }

    override suspend fun saveLedgerInputs(inputs: List<StoredInput>) = withContext(ioDispatcher) {
        if (inputs.isNotEmpty()) {
            database().ledgerInputDao().upsertAll(inputs.map { LedgerInputEntity(it.id, it.kind, it.body) })
        }
    }

    override suspend fun clearLedger() = withContext(ioDispatcher) { database().ledgerResetDao().clearLedger() }

    override suspend fun clearAll() = withContext(ioDispatcher) { database().clearAllTables() }
}
