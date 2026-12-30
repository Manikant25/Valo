package com.manikant.valo.core.data.portability

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.database.ValoDatabase
import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The real schema in memory, without SQLCipher (its native library doesn't load on the JVM). */
internal fun inMemoryDatabase(): ValoDatabase =
    Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ValoDatabase::class.java)
        .allowMainThreadQueries()
        .build()

/**
 * A synthetic ledger: two accounts in different currencies, [transactions] made-up transactions
 * (merchant names include formula-like text, as a crafted message could), a goal, a note with an
 * embedding and a chat. No real data.
 */
@Suppress("LongMethod") // One synthetic row per table, spelled out.
internal fun ValoDatabase.fillSynthetic(transactions: Int = 50) {
    val sql = openHelper.writableDatabase
    sql.beginTransaction()
    try {
        sql.execSQL(
            "INSERT INTO instruments " +
                "(id, type, issuer, last4, label, funded_by, statement_day, due_day, confirmed_by_user) " +
                "VALUES ('acct:a', 'BANK_ACCOUNT', 'Example Bank', '0042', 'Everyday', NULL, NULL, NULL, 1), " +
                "('card:b', 'CREDIT_CARD', 'Sample Card Co', '9001', 'Travel card', NULL, 12, 2, 0)",
        )
        sql.execSQL(
            "INSERT INTO merchants (id, display_name, aliases, category_id) " +
                "VALUES ('m:grocer', 'Corner Grocer', '[]', 'groceries')",
        )
        val statement = sql.compileStatement(
            "INSERT INTO transactions (id, instrument_id, kind, amount_minor, currency, direction, occurred_at, " +
                "merchant_id, counterparty, category_id, ref_no, balance_after_minor, confidence, note) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        val counterparties = listOf(
            "=HYPERLINK(\"http://x\")",
            "+1 Cafe",
            "-Refund desk",
            "@Shop",
            "Plain, \"quoted\" name",
            "Café Ünïcode",
        )
        repeat(transactions) { i ->
            val card = i % 3 == 0
            statement.bindString(1, "t$i")
            statement.bindString(2, if (card) "card:b" else "acct:a")
            statement.bindString(3, if (i % 10 == 0) "INCOME" else "PURCHASE")
            statement.bindLong(4, 100L + i * 37L)
            statement.bindString(5, if (card) "USD" else "JPY")
            statement.bindString(6, if (i % 10 == 0) "CREDIT" else "DEBIT")
            statement.bindLong(7, BASE_TIME + i * 3_600_000L)
            if (i % 4 == 0) statement.bindString(8, "m:grocer") else statement.bindNull(8)
            statement.bindString(9, counterparties[i % counterparties.size])
            statement.bindString(10, "groceries")
            statement.bindNull(11)
            statement.bindNull(12)
            statement.bindDouble(13, 0.9)
            if (i % 7 == 0) statement.bindString(14, "note $i") else statement.bindNull(14)
            statement.executeInsert()
            statement.clearBindings()
        }
        statement.close()
        sql.execSQL(
            "INSERT INTO goals (id, name, target_minor, currency, target_date, tracking, priority) " +
                "VALUES ('g1', 'Trip', 250000, 'EUR', 21000, 'VIRTUAL_ENVELOPE', 'HIGH')",
        )
        sql.execSQL(
            "INSERT INTO user_notes (id, text, embedding, created_at) VALUES (?, ?, ?, ?)",
            arrayOf("n1", "Rent is due on the 5th", byteArrayOf(0, 1, 2, -1), 1_700_000_000_000L),
        )
        // A kept receipt photo (#304): its image travels as a blob.
        sql.execSQL(
            "INSERT INTO receipt_photos (raw_ref, saved_at, merchant, amount_minor, currency, day, image) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)",
            arrayOf(
                "raw-receipt-1",
                1_766_000_000_000L,
                "Kestrel Mart",
                23_625L,
                "INR",
                "2026-12-28",
                byteArrayOf(82, 73, 70, 70, 9),
            ),
        )
        sql.execSQL("INSERT INTO user_profile (id, body) VALUES (1, ?)", arrayOf("""{"payday":25}"""))
        sql.execSQL("INSERT INTO chat_conversations (id, title, created_at, updated_at) VALUES (1, 'Spend', 1, 2)")
        sql.execSQL("INSERT INTO chat_messages (id, body, conversation_id, text) VALUES (1, '{}', 1, 'How much?')")
        sql.setTransactionSuccessful()
    } finally {
        sql.endTransaction()
    }
}

internal const val BASE_TIME = 1_767_225_600_000L // 2026-01-01T00:00:00Z

/** Preferences in memory, writable. */
internal class MemoryPreferences(initial: AppPreferences = AppPreferences()) : AppPreferencesRepository {
    val state = MutableStateFlow(initial)
    override val preferences = state

    override suspend fun setTheme(theme: ThemePreference) = state.update { it.copy(theme = theme) }

    override suspend fun setAppLockEnabled(enabled: Boolean) =
        state.update { it.copy(appLock = it.appLock.copy(enabled = enabled)) }

    override suspend fun setLockTimeout(timeout: LockTimeout) =
        state.update { it.copy(appLock = it.appLock.copy(timeout = timeout)) }

    override suspend fun setBlockScreenshots(enabled: Boolean) =
        state.update { it.copy(appLock = it.appLock.copy(blockScreenshots = enabled)) }

    override suspend fun setPrivacyMode(enabled: Boolean) = state.update { it.copy(privacyMode = enabled) }

    override suspend fun setDailyRates(enabled: Boolean) = state.update { it.copy(dailyRates = enabled) }

    override suspend fun setReadAnswersAloud(enabled: Boolean) = state.update { it.copy(readAnswersAloud = enabled) }

    override suspend fun setNumberingStyle(style: NumberingStyle?) = state.update { it.copy(numberingStyle = style) }

    override suspend fun setRegionPacks(ids: Set<String>?) = state.update { it.copy(regionPacks = ids) }

    override suspend fun setHomeCurrency(currency: Currency?) = state.update { it.copy(homeCurrency = currency) }

    override suspend fun setOnboardingStep(step: OnboardingStep) = Unit

    override suspend fun completeOnboarding() = Unit
}

internal val customisedPreferences = AppPreferences(
    theme = ThemePreference.Dark,
    appLock = AppLockSettings(enabled = true, timeout = LockTimeout.FiveMinutes, blockScreenshots = false),
    privacyMode = true,
    numberingStyle = NumberingStyle.International,
    regionPacks = setOf("pack.a", "pack.b"),
    homeCurrency = Currency.EUR,
)
