package com.manikant.valo.core.data.llm

import com.manikant.valo.core.data.pipeline.ModelQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingCounterTest {

    @Test
    fun nothingIsShownUntilTheModelHasMessagesToRead() {
        val counter = ReadingCounter(maxMessages = null)
        assertNull(counter.progress(ModelQueue(waiting = 40, running = false)))
        assertNull(counter.progress(ModelQueue(waiting = 0, running = true, read = 7)))
    }

    @Test
    fun countsTheMessagesReadSinceTheRunBegan() {
        val counter = ReadingCounter(maxMessages = null)
        // Seven were read earlier in this process; this run starts from there.
        assertEquals(ReadingProgress(0, 40), counter.progress(ModelQueue(waiting = 40, running = true, read = 7)))
        assertEquals(ReadingProgress(12, 40), counter.progress(ModelQueue(waiting = 28, running = true, read = 19)))
        assertEquals(ReadingProgress(40, 40), counter.progress(ModelQueue(waiting = 0, running = true, read = 47)))
    }

    @Test
    fun theTotalStaysTrueWhileAMessageIsCountedReadBeforeItStopsWaiting() {
        val counter = ReadingCounter(maxMessages = null)
        assertEquals(ReadingProgress(0, 67), counter.progress(ModelQueue(waiting = 67, running = true, read = 0)))
        // Read is counted a moment before the message leaves the waiting list (seen on the Fold4: "of 68").
        assertEquals(ReadingProgress(1, 67), counter.progress(ModelQueue(waiting = 67, running = true, read = 1)))
        assertEquals(ReadingProgress(1, 67), counter.progress(ModelQueue(waiting = 66, running = true, read = 1)))
        assertEquals(ReadingProgress(2, 67), counter.progress(ModelQueue(waiting = 66, running = true, read = 2)))
        assertEquals(ReadingProgress(2, 67), counter.progress(ModelQueue(waiting = 65, running = true, read = 2)))
        assertEquals(ReadingProgress(67, 67), counter.progress(ModelQueue(waiting = 0, running = true, read = 67)))
    }

    @Test
    fun newMessagesArrivingDuringTheRunRaiseTheTotal() {
        val counter = ReadingCounter(maxMessages = null)
        counter.progress(ModelQueue(waiting = 10, running = true, read = 0))
        // Three arrive while two are read: the next update confirms it.
        counter.progress(ModelQueue(waiting = 11, running = true, read = 2))
        assertEquals(ReadingProgress(2, 13), counter.progress(ModelQueue(waiting = 11, running = true, read = 2)))
        assertEquals(ReadingProgress(13, 13), counter.progress(ModelQueue(waiting = 0, running = true, read = 13)))
    }

    @Test
    fun anUnpluggedRunShowsOnlyTheMessagesItWillRead() {
        val counter = ReadingCounter(maxMessages = 25)
        assertEquals(ReadingProgress(0, 25), counter.progress(ModelQueue(waiting = 400, running = true, read = 0)))
        assertEquals(ReadingProgress(25, 25), counter.progress(ModelQueue(waiting = 375, running = true, read = 25)))
    }
}
