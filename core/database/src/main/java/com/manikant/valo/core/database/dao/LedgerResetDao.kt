package com.manikant.valo.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.manikant.valo.core.database.entity.FxRateEntity

/**
 * Deletes the ledger and what it is built from, nothing the user set up: goals, budgets, cooling-off
 * items, notes, the profile, chats and downloaded reference rates stay.
 */
@Dao
interface LedgerResetDao {

    /** One transaction: readers see the old ledger or none, never half of it. */
    @Transaction
    suspend fun clearLedger() {
        deleteSources()
        deleteLinks()
        deleteTransactions()
        deleteCardCycles()
        deleteInstruments()
        deleteMerchants()
        deleteRules()
        deleteLearnedTemplates()
        deleteInstrumentChoices()
        deleteTransactionEdits()
        deleteModelAnswers()
        deleteLedgerInputs()
        deleteRates(FxRateEntity.BILLED)
    }

    @Query("DELETE FROM txn_sources")
    suspend fun deleteSources()

    @Query("DELETE FROM txn_links")
    suspend fun deleteLinks()

    @Query("DELETE FROM card_cycles")
    suspend fun deleteCardCycles()

    @Query("DELETE FROM transactions")
    suspend fun deleteTransactions()

    @Query("DELETE FROM instruments")
    suspend fun deleteInstruments()

    @Query("DELETE FROM merchants")
    suspend fun deleteMerchants()

    @Query("DELETE FROM rules")
    suspend fun deleteRules()

    @Query("DELETE FROM learned_templates")
    suspend fun deleteLearnedTemplates()

    @Query("DELETE FROM instrument_choices")
    suspend fun deleteInstrumentChoices()

    @Query("DELETE FROM transaction_edits")
    suspend fun deleteTransactionEdits()

    @Query("DELETE FROM model_answers")
    suspend fun deleteModelAnswers()

    @Query("DELETE FROM ledger_inputs")
    suspend fun deleteLedgerInputs()

    @Query("DELETE FROM fx_rates WHERE origin = :origin")
    suspend fun deleteRates(origin: String)
}
