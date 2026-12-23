package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.core.model.SourceType
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import com.manikant.valo.feature.alerts.impl.store.AlertsState
import com.manikant.valo.feature.alerts.impl.store.FileAlertsStore
import com.manikant.valo.feature.alerts.impl.store.ScamRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileAlertsStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun store(file: File) = FileAlertsStore({ file }, Dispatchers.Unconfined)

    @Test
    fun `the state survives a new store on the same file`() = runTest {
        val file = File(folder.root, "alerts/state.json")
        val scam = ScamRecord("scam:m1", "scam-kyc", "VK-NOTABANK", SourceType.SMS, 1_000L)
        store(file).update {
            it.copy(
                settings = AlertSettings(scams = true),
                read = listOf("a"),
                dismissed = listOf("b"),
                scams = listOf(scam),
            )
        }

        val again = store(file).state.first()

        assertEquals(AlertSettings(scams = true), again.settings)
        assertEquals(listOf("a"), again.read)
        assertEquals(listOf("b"), again.dismissed)
        assertEquals(listOf(scam), again.scams)
        assertFalse("no message text is kept", file.readText().contains("synthetic"))
    }

    @Test
    fun `an unreadable file starts afresh`() = runTest {
        val file = folder.newFile("state.json").apply { writeText("{not json") }

        assertEquals(AlertsState(), store(file).state.first())
    }

    @Test
    fun `the lists keep only their newest entries`() = runTest {
        val file = File(folder.root, "state.json")
        val many = (1..AlertsState.MAX_IDS + 10).map { "id$it" }

        val stored = store(file).update { it.copy(seen = many) }

        assertEquals(AlertsState.MAX_IDS, stored.seen.size)
        assertEquals("id${AlertsState.MAX_IDS + 10}", stored.seen.last())
    }
}
