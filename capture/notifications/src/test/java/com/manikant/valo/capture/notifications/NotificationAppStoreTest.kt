package com.manikant.valo.capture.notifications

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The choice is kept as package names only, in its own file. Fictional ids. */
class NotificationAppStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `the choice survives a new store on the same file`() = runTest {
        val file = File(folder.root, "notification_apps.preferences_pb")
        val store = DataStoreNotificationAppStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        store.update {
            it.copy(
                added = setOf("com.example.walletowl"),
                removed = setOf("com.example.paykite"),
                seen = setOf("com.example.chat"),
            )
        }

        val copy = File(folder.root, "copy.preferences_pb").also { file.copyTo(it) }
        val again = DataStoreNotificationAppStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { copy })
        assertEquals(
            NotificationAppChoice(
                added = setOf("com.example.walletowl"),
                removed = setOf("com.example.paykite"),
                seen = setOf("com.example.chat"),
            ),
            again.choice.first(),
        )
    }

    @Test
    fun `the seen list is capped`() = runTest {
        val file = File(folder.root, "capped.preferences_pb")
        val store = DataStoreNotificationAppStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        store.update {
            it.copy(seen = (1..NotificationAppChoice.MAX_SEEN + 20).map { n -> "com.example.app$n" }.toSet())
        }
        assertEquals(NotificationAppChoice.MAX_SEEN, store.choice.first().seen.size)
    }
}
