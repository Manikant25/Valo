package com.manikant.valo.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.manikant.valo.core.database.dao.BudgetDao
import com.manikant.valo.core.database.dao.CardCycleDao
import com.manikant.valo.core.database.dao.ChatMessageDao
import com.manikant.valo.core.database.dao.CoolingOffDao
import com.manikant.valo.core.database.dao.FxRateDao
import com.manikant.valo.core.database.dao.GoalDao
import com.manikant.valo.core.database.dao.InstrumentChoiceDao
import com.manikant.valo.core.database.dao.InstrumentDao
import com.manikant.valo.core.database.dao.LearnedTemplateDao
import com.manikant.valo.core.database.dao.LedgerInputDao
import com.manikant.valo.core.database.dao.LedgerResetDao
import com.manikant.valo.core.database.dao.MerchantDao
import com.manikant.valo.core.database.dao.ModelAnswerDao
import com.manikant.valo.core.database.dao.ReceiptPhotoDao
import com.manikant.valo.core.database.dao.RuleDao
import com.manikant.valo.core.database.dao.TransactionDao
import com.manikant.valo.core.database.dao.TransactionEditDao
import com.manikant.valo.core.database.dao.UserNoteDao
import com.manikant.valo.core.database.dao.UserProfileDao
import com.manikant.valo.core.database.entity.BudgetEntity
import com.manikant.valo.core.database.entity.CardCycleEntity
import com.manikant.valo.core.database.entity.ChatConversationEntity
import com.manikant.valo.core.database.entity.ChatMessageEntity
import com.manikant.valo.core.database.entity.CoolingOffItemEntity
import com.manikant.valo.core.database.entity.FxRateEntity
import com.manikant.valo.core.database.entity.GoalContributionEntity
import com.manikant.valo.core.database.entity.GoalEntity
import com.manikant.valo.core.database.entity.InstrumentChoiceEntity
import com.manikant.valo.core.database.entity.InstrumentEntity
import com.manikant.valo.core.database.entity.LearnedTemplateEntity
import com.manikant.valo.core.database.entity.LedgerInputEntity
import com.manikant.valo.core.database.entity.MerchantEntity
import com.manikant.valo.core.database.entity.ModelAnswerEntity
import com.manikant.valo.core.database.entity.ReceiptPhotoEntity
import com.manikant.valo.core.database.entity.RuleEntity
import com.manikant.valo.core.database.entity.TransactionEditEntity
import com.manikant.valo.core.database.entity.TransactionEntity
import com.manikant.valo.core.database.entity.TxnLinkEntity
import com.manikant.valo.core.database.entity.TxnSourceEntity
import com.manikant.valo.core.database.entity.UserNoteEntity
import com.manikant.valo.core.database.entity.UserProfileEntity

/**
 * The ledger database. Every version's schema is exported to `core/database/schemas/` and checked
 * in; bumping [version] needs a migration and a case in the migration test.
 */
@Database(
    version = ValoDatabase.VERSION,
    exportSchema = true,
    entities = [
        InstrumentEntity::class,
        TransactionEntity::class,
        TxnSourceEntity::class,
        TxnLinkEntity::class,
        CardCycleEntity::class,
        MerchantEntity::class,
        RuleEntity::class,
        LearnedTemplateEntity::class,
        GoalEntity::class,
        BudgetEntity::class,
        GoalContributionEntity::class,
        CoolingOffItemEntity::class,
        UserNoteEntity::class,
        InstrumentChoiceEntity::class,
        UserProfileEntity::class,

        ModelAnswerEntity::class,
        ChatMessageEntity::class,
        ChatConversationEntity::class,
        LedgerInputEntity::class,
        FxRateEntity::class,
        TransactionEditEntity::class,
        ReceiptPhotoEntity::class,
    ],
)
@Suppress("TooManyFunctions") // One DAO accessor per table group, as Room needs.
abstract class ValoDatabase : RoomDatabase() {
    abstract fun instrumentDao(): InstrumentDao

    abstract fun transactionDao(): TransactionDao

    abstract fun cardCycleDao(): CardCycleDao

    abstract fun merchantDao(): MerchantDao

    abstract fun ruleDao(): RuleDao

    abstract fun learnedTemplateDao(): LearnedTemplateDao

    abstract fun goalDao(): GoalDao

    abstract fun budgetDao(): BudgetDao

    abstract fun coolingOffDao(): CoolingOffDao

    abstract fun userNoteDao(): UserNoteDao

    abstract fun userProfileDao(): UserProfileDao

    abstract fun instrumentChoiceDao(): InstrumentChoiceDao

    abstract fun modelAnswerDao(): ModelAnswerDao

    abstract fun chatMessageDao(): ChatMessageDao

    abstract fun ledgerInputDao(): LedgerInputDao

    abstract fun fxRateDao(): FxRateDao

    abstract fun transactionEditDao(): TransactionEditDao

    abstract fun receiptPhotoDao(): ReceiptPhotoDao

    abstract fun ledgerResetDao(): LedgerResetDao

    companion object {
        const val VERSION = 12
        const val FILE_NAME = "valo.db"
    }
}
