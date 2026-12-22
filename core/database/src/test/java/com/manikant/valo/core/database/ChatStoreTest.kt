package com.manikant.valo.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import com.manikant.valo.core.model.ChatRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatStoreTest {

    private val db = inMemoryDatabase()
    private val store = RoomChatStore({ db }, Dispatchers.IO)

    @After
    fun tearDown() = db.close()

    @Test
    fun theChatComesBackInOrderAndAReworkedAnswerReplacesTheOldOne() = runTest {
        store.save(ChatRecord(1, "answer"))
        store.save(ChatRecord(0, "question"))
        store.save(ChatRecord(1, "answer, worked out again"))

        assertEquals(listOf(ChatRecord(0, "question"), ChatRecord(1, "answer, worked out again")), store.all())
    }

    @Test
    fun clearingTheChatDeletesEveryBubble() = runTest {
        store.save(ChatRecord(0, "question"))
        store.deleteAll()

        assertEquals(emptyList<ChatRecord>(), store.all())
    }
}
