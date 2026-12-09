package com.manikant.valo.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.manikant.valo.core.database.entity.BudgetEntity
import com.manikant.valo.core.database.entity.CardCycleEntity
import com.manikant.valo.core.database.entity.GoalEntity
import com.manikant.valo.core.database.entity.InstrumentEntity
import com.manikant.valo.core.database.entity.LearnedTemplateEntity
import com.manikant.valo.core.database.entity.MerchantEntity
import com.manikant.valo.core.database.entity.RuleEntity
import com.manikant.valo.core.database.entity.TransactionEntity
import com.manikant.valo.core.database.entity.TxnLinkEntity
import com.manikant.valo.core.database.entity.TxnSourceEntity
import com.manikant.valo.core.database.entity.UserNoteEntity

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
        UserNoteEntity::class,
    ],
)
abstract class ValoDatabase : RoomDatabase() {

    companion object {
        const val VERSION = 1
        const val FILE_NAME = "valo.db"
    }
}
