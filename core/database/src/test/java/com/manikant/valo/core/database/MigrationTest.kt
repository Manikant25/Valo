package com.manikant.valo.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.mapper.toEntity
import com.manikant.valo.core.database.mapper.toModel
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.ChatConversation
import com.manikant.valo.core.model.ChatRecord
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalPriority
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.ReceiptPhoto
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.UserNote
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

/**
 * Upgrades from every exported schema version to the current one, on the JVM (Robolectric).
 *
 * Adding version n + 1: write `MIGRATION_n_n+1` in [ValoMigrations], then add a `migrateFrom<n>`
 * case below that creates version n, inserts rows with that version's SQL, migrates and reads
 * them back through the DAOs. [everyOlderVersionMigratesToTheCurrentSchema] already covers the
 * schema itself for every version.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ValoDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    private val opened = mutableListOf<ValoDatabase>()

    @After
    fun closeDatabases() = opened.forEach { it.close() }

    @Test
    fun everySchemaVersionIsExported() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val exported = assets.list(ValoDatabase::class.java.name).orEmpty().toSet()
        assertEquals((1..ValoDatabase.VERSION).map { "$it.json" }.toSet(), exported)
    }

    @Test
    fun everyOlderVersionMigratesToTheCurrentSchema() {
        for (version in 1 until ValoDatabase.VERSION) {
            val name = "migrate-from-$version.db"
            helper.createDatabase(name, version).close()
            // Validates every table, column, index and foreign key against the current export.
            helper.runMigrationsAndValidate(name, ValoDatabase.VERSION, true, *ValoMigrations.ALL).close()
        }
    }

    /** Version 1 data, written as raw SQL the way an old app wrote it, read by today's code. */
    @Test
    fun version1DataIsReadableByTheCurrentDatabase() = runTest {
        helper.createDatabase(TEST_DB, 1).apply {
            execSQL(
                "INSERT INTO instruments (id, type, issuer, last4, label, funded_by, statement_day, due_day, " +
                    "confirmed_by_user) VALUES ('savings', 'BANK_ACCOUNT', 'Kestrel Bank', '8535', " +
                    "'Kestrel ••8535', NULL, NULL, NULL, 1)",
            )
            execSQL(
                "INSERT INTO transactions (id, instrument_id, kind, amount_minor, currency, direction, " +
                    "occurred_at, merchant_id, counterparty, category_id, ref_no, balance_after_minor, " +
                    "confidence, note) VALUES ('t1', 'savings', 'PURCHASE', 148050, 'INR', 'DEBIT', " +
                    "1772323200000, NULL, NULL, 'groceries', '412345678901', NULL, 0.9, NULL)",
            )
            execSQL(
                "INSERT INTO txn_sources (transaction_id, source_type, raw_ref, parsed_by) " +
                    "VALUES ('t1', 'SMS', 'raw-1', 'TEMPLATE')",
            )
            close()
        }

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val stored = database.transactionDao().getWithSources("t1")!!
        assertEquals(148_050L, stored.transaction.toModel().amount.minor)
        assertEquals("groceries", stored.transaction.categoryId)
        assertEquals(listOf("raw-1"), stored.sources.map { it.rawRef })
        assertEquals("8535", database.instrumentDao().getById("savings")!!.toModel().last4)
    }

    /** Version 2 had no instrument choices: the table starts empty and takes the user's first decision. */
    @Test
    fun version2GainsAnEmptyInstrumentChoicesTable() = runTest {
        helper.createDatabase(TEST_DB, 2).apply {
            execSQL(
                "INSERT INTO instruments (id, type, issuer, last4, label, funded_by, statement_day, due_day, " +
                    "confirmed_by_user) VALUES ('i-1049', 'CREDIT_CARD', 'HDFC Bank', '1049', " +
                    "'HDFC Card ••1049', NULL, 12, 2, 0)",
            )
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 3, true, ValoMigrations.MIGRATION_2_3).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val choices = database.instrumentChoiceDao()
        assertEquals(emptyList<Any>(), choices.getAll())
        val card = database.instrumentDao().getById("i-1049")!!.toModel()
        val choice = InstrumentChoice(card.copy(label = "Travel card", confirmedByUser = true))
        choices.upsert(choice.toEntity())
        assertEquals(listOf(choice), choices.getAll().map { it.toModel() })
    }

    /** Version 3 notes had no time: they get 0, list first, and new notes follow them. */
    @Test
    fun version3NotesGainACreationTime() = runTest {
        helper.createDatabase(TEST_DB, 3).apply {
            execSQL("INSERT INTO user_notes (id, text, embedding) VALUES ('n1', 'Rent goes to R. Kumar', X'')")
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 4, true, ValoMigrations.MIGRATION_3_4).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val notes = RoomNoteStore({ database }, Dispatchers.IO)
        notes.add("Gym is a yearly plan", Instant.fromEpochMilliseconds(1_000))
        val (old, new) = notes.all()
        assertEquals(UserNote("n1", "Rent goes to R. Kumar", Instant.fromEpochMilliseconds(0)), old)
        assertEquals("Gym is a yearly plan", new.text)
    }

    /** Version 4 gains an empty chat history; the notes stay. */
    @Test
    fun version4GainsAnEmptyChatHistory() = runTest {
        helper.createDatabase(TEST_DB, 4).apply {
            execSQL("INSERT INTO user_notes (id, text, embedding, created_at) VALUES ('n1', 'Rent', X'', 5)")
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 5, true, ValoMigrations.MIGRATION_4_5).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val chat = RoomChatStore({ database }, Dispatchers.IO)
        assertEquals(null, chat.latest())
        val conversation = chat.create("Hi", Instant.fromEpochMilliseconds(1_000))
        chat.save(conversation.id, ChatRecord(0, "{}"), Instant.fromEpochMilliseconds(1_000), keepMessages = 10)
        assertEquals(listOf(ChatRecord(0, "{}")), chat.records(conversation.id))
        assertEquals(listOf("n1"), RoomNoteStore({ database }, Dispatchers.IO).all().map { it.id })
    }

    /** Version 5 goals and budgets keep their values and gain the Plan defaults; the new tables start empty. */
    @Test
    fun version5GoalsAndBudgetsGainPlanFields() = runTest {
        helper.createDatabase(TEST_DB, 5).apply {
            execSQL(
                "INSERT INTO goals (id, name, target_minor, currency, target_date, tracking) " +
                    "VALUES ('g1', 'Trip', 5000000, 'INR', 20819, 'VIRTUAL_ENVELOPE')",
            )
            execSQL("INSERT INTO budgets (category_id, monthly_minor, currency) VALUES ('groceries', 800000, 'INR')")
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 6, true, ValoMigrations.MIGRATION_5_6).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val goal = database.goalDao().getAll().single().toModel()
        assertEquals(
            Goal(
                "g1",
                "Trip",
                Money(5_000_000, Currency.INR),
                LocalDate.fromEpochDays(20_819),
                GoalTracking.VIRTUAL_ENVELOPE,
            ),
            goal,
        )
        assertEquals(GoalPriority.NORMAL, goal.priority)
        assertEquals(
            Budget("groceries", Money(800_000, Currency.INR), rollover = false, watch = true),
            database.budgetDao().getAll().single().toModel(),
        )
        assertEquals(emptyList<Any>(), database.goalDao().getContributions())
        assertEquals(emptyList<Any>(), database.coolingOffDao().getAll())
    }

    /** Version 6 gains an empty table of stored ledger inputs; the goals stay. */
    @Test
    fun version6GainsEmptyLedgerInputs() = runTest {
        helper.createDatabase(TEST_DB, 6).apply {
            execSQL(
                "INSERT INTO goals (id, name, target_minor, currency, target_date, tracking, priority) " +
                    "VALUES ('g1', 'Trip', 5000000, 'INR', 20819, 'VIRTUAL_ENVELOPE', 'NORMAL')",
            )
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 7, true, ValoMigrations.MIGRATION_6_7).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val store = RoomLedgerStore({ database }, Dispatchers.IO)
        assertEquals(emptyList<StoredInput>(), store.ledgerInputs())
        store.saveLedgerInputs(listOf(StoredInput("m1", "notification", "{}")))
        assertEquals(listOf(StoredInput("m1", "notification", "{}")), store.ledgerInputs())
        assertEquals(listOf("g1"), database.goalDao().getAll().map { it.id })
    }

    /**
     * Version 7 kept one chat: it becomes conversation 1, used at the upgrade (so the chat reopens
     * it), with a blank title and no plain text yet. New conversations follow it.
     */
    @Test
    fun version7ChatBecomesTheFirstConversation() = runTest {
        helper.createDatabase(TEST_DB, 7).apply {
            execSQL("""INSERT INTO chat_messages (id, body) VALUES (0, '{"from":"user"}')""")
            execSQL("""INSERT INTO chat_messages (id, body) VALUES (1, '{"from":"valo"}')""")
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 8, true, ValoMigrations.migration7To8 { UPGRADED_AT }).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val chat = RoomChatStore({ database }, Dispatchers.IO)
        val upgraded = Instant.fromEpochMilliseconds(UPGRADED_AT)
        assertEquals(ChatConversation(1, "", upgraded, upgraded), chat.latest())
        assertEquals(
            listOf(ChatRecord(0, """{"from":"user"}"""), ChatRecord(1, """{"from":"valo"}""")),
            chat.records(1),
        )
        assertEquals(listOf(1L to ChatRecord(0, """{"from":"user"}""")), chat.recordsWithoutText().take(1))
        assertEquals(2, chat.conversations().single().messageCount)
        assertEquals(2L, chat.nextRecordId())
        assertEquals(2L, chat.create("Next", upgraded).id)
    }

    /** An empty version 7 chat makes no conversation. */
    @Test
    fun version7WithoutAChatHasNoConversations() = runTest {
        helper.createDatabase(TEST_DB, 7).close()
        helper.runMigrationsAndValidate(TEST_DB, 8, true, ValoMigrations.migration7To8 { UPGRADED_AT }).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        assertEquals(emptyList<Any>(), RoomChatStore({ database }, Dispatchers.IO).conversations())
    }

    /** Version 8 gains an empty profile; the notes stay. */
    @Test
    fun version8GainsAnEmptyProfile() = runTest {
        helper.createDatabase(TEST_DB, 8).apply {
            execSQL("INSERT INTO user_notes (id, text, embedding, created_at) VALUES ('n1', 'Rent is fixed', x'', 5)")
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 9, true, ValoMigrations.MIGRATION_8_9).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val store = RoomProfileStore({ database }, Dispatchers.IO)
        assertEquals(null, store.get())
        store.save("""{"name":"Sam"}""")
        assertEquals("""{"name":"Sam"}""", store.get())
        assertEquals(listOf("n1"), database.userNoteDao().getAll().map { it.id })
    }

    /** Version 9 gains an empty rates table; a stored ledger reads back with no billed rates. */
    @Test
    fun version9GainsEmptyRates() = runTest {
        helper.createDatabase(TEST_DB, 9).apply {
            execSQL("INSERT INTO user_notes (id, text, embedding, created_at) VALUES ('n1', 'Rent is fixed', x'', 5)")
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 10, true, ValoMigrations.MIGRATION_9_10).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val store = RoomLedgerStore({ database }, Dispatchers.IO)
        assertEquals(emptyList<FxRate>(), store.loadLedger().billedRates)
        val rate = FxRate.parse(Currency.USD, Currency.INR, LocalDate(2026, 3, 3), "84.2")
        store.replaceLedger(StoredLedger.EMPTY.copy(billedRates = listOf(rate)))
        assertEquals(listOf(rate), store.loadLedger().billedRates)
        assertEquals(listOf("n1"), database.userNoteDao().getAll().map { it.id })
    }

    /** Version 10 gains an empty edits table; edits are saved, read back and deleted, the notes kept. */
    @Test
    fun version10GainsTransactionEdits() = runTest {
        helper.createDatabase(TEST_DB, 10).apply {
            execSQL("INSERT INTO user_notes (id, text, embedding, created_at) VALUES ('n1', 'Rent is fixed', x'', 5)")
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 11, true, ValoMigrations.MIGRATION_10_11).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val store = RoomLedgerStore({ database }, Dispatchers.IO)
        assertEquals(emptyList<TransactionEdit>(), store.transactionEdits())
        val edit = TransactionEdit(
            "t-1",
            payee = "Sam, milkman",
            note = "weekly",
            kind = TxnKind.INTERNAL_TRANSFER,
            amount = Money(45_000, Currency.INR),
            occurredAt = Instant.fromEpochMilliseconds(UPGRADED_AT),
            hidden = TransactionEdit.Hidden.EXCLUDED,
        )
        store.saveTransactionEdit(edit)
        assertEquals(listOf(edit), store.transactionEdits())
        store.deleteTransactionEdit("t-1")
        assertEquals(emptyList<TransactionEdit>(), store.transactionEdits())
        assertEquals(listOf("n1"), database.userNoteDao().getAll().map { it.id })
    }

    /** Version 11's edits read back after 12 adds `correction`, as not corrections; a correction is kept. */
    @Test
    fun version11EditsGainCorrection() = runTest {
        helper.createDatabase(TEST_DB, 11).apply {
            execSQL(
                "INSERT INTO transaction_edits (transaction_id, payee, note, kind, amount_minor, currency, " +
                    "occurred_at, hidden) VALUES ('t-1', 'Sam', NULL, NULL, NULL, NULL, NULL, 'EXCLUDED')",
            )
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 12, true, ValoMigrations.MIGRATION_11_12).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val store = RoomLedgerStore({ database }, Dispatchers.IO)
        assertEquals(
            listOf(TransactionEdit("t-1", payee = "Sam", hidden = TransactionEdit.Hidden.EXCLUDED)),
            store.transactionEdits(),
        )
        val corrected = TransactionEdit("t-2", amount = Money(45_000, Currency.INR), correction = true)
        store.saveTransactionEdit(corrected)
        assertEquals(corrected, store.transactionEdits().single { it.transactionId == "t-2" })
    }

    /** Version 12 gains an empty receipt photos table; a photo is kept, read back and deleted, the notes kept. */
    @Test
    fun version12GainsReceiptPhotos() = runTest {
        helper.createDatabase(TEST_DB, 12).apply {
            execSQL("INSERT INTO user_notes (id, text, embedding, created_at) VALUES ('n1', 'Rent is fixed', x'', 5)")
            close()
        }
        helper.runMigrationsAndValidate(TEST_DB, 13, true, ValoMigrations.MIGRATION_12_13).close()

        val database = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ValoDatabase::class.java,
            TEST_DB,
        ).addMigrations(*ValoMigrations.ALL).build().also(opened::add)

        val store = RoomReceiptPhotoStore({ database }, Dispatchers.IO)
        assertEquals(emptyList<ReceiptPhoto>(), store.photos.first())
        val photo = ReceiptPhoto(
            id = "raw-1",
            savedAt = Instant.fromEpochMilliseconds(UPGRADED_AT),
            merchant = "Kestrel Mart",
            amount = Money(23_625, Currency.INR),
            date = LocalDate(2026, 12, 28),
            bytes = 3,
        )
        store.save(photo, byteArrayOf(1, 2, 3))
        assertEquals(listOf(photo), store.photos.first())
        assertEquals(listOf<Byte>(1, 2, 3), store.image("raw-1")?.toList())
        store.delete("raw-1")
        assertEquals(null, store.image("raw-1"))
        assertEquals(listOf("n1"), database.userNoteDao().getAll().map { it.id })
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
        const val UPGRADED_AT = 1_766_000_000_000L
    }
}
