package com.manikant.valo.core.data.llm

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.manikant.valo.core.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executors

/**
 * Pause and resume of background reading (#292) on a real WorkManager under Robolectric. The work
 * needs the battery not low, which Robolectric never reports, so no worker runs.
 */
@RunWith(AndroidJUnit4::class)
class WorkManagerModelWorkSchedulerTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        if (!WorkManager.isInitialized()) {
            // One background thread (Room refuses the main thread): enqueues, cancels and the
            // queries that check them run in the order they were made.
            val serial = Executors.newSingleThreadExecutor()
            WorkManager.initialize(context, Configuration.Builder().setExecutor(serial).setTaskExecutor(serial).build())
        }
        workManager = WorkManager.getInstance(context)
        workManager.cancelAllWork().result.get()
        workManager.pruneWork().result.get()
        context.getSharedPreferences("valo.model_work", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun scheduler() = WorkManagerModelWorkScheduler(context)

    private fun live(): List<WorkInfo> =
        workManager.getWorkInfosForUniqueWork(ModelExtractionWorker.UNIQUE_NAME).get().filterNot { it.state.isFinished }

    @Test
    fun pauseStopsTheWorkAndNothingRestartsItUntilResume() {
        val scheduler = scheduler()
        scheduler.schedule(ModelWorkRequest(SourceType.SMS, limit = 500))
        assertEquals(1, live().size)

        scheduler.pause()
        assertTrue(live().isEmpty())

        // A new message the templates couldn't read, a backfill, the charger: all wait.
        scheduler.schedule(ModelWorkRequest(), replace = false)
        scheduler.continueWhenCharging(ModelWorkRequest())
        assertTrue(live().isEmpty())
    }

    @Test
    fun thePauseHoldsAcrossARestart() {
        scheduler().pause()
        scheduler().schedule(ModelWorkRequest())
        assertTrue(live().isEmpty())
    }

    @Test
    fun resumeCarriesOnWithTheLastWorkGiven() {
        val scheduler = scheduler()
        scheduler.schedule(ModelWorkRequest(SourceType.SMS, limit = 500))
        scheduler.pause()

        scheduler().resume()

        val work = live().single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        // And it is no longer paused: the next schedule goes through.
        scheduler.schedule(ModelWorkRequest(), replace = true)
        assertEquals(1, live().size)
    }

    @Test
    fun aLiveMessageWhilePausedKeepsTheInboxToReadAgain() {
        val scheduler = scheduler()
        scheduler.schedule(ModelWorkRequest(SourceType.SMS, limit = 500))
        scheduler.pause()
        // A live message asks for work with no source; after a restart only the inbox brings the backlog back.
        scheduler.schedule(ModelWorkRequest(), replace = false)

        val stored = context.getSharedPreferences("valo.model_work", Context.MODE_PRIVATE)
        assertEquals("SMS", stored.getString("source", null))
        assertEquals(500, stored.getInt("limit", -1))
    }

    @Test
    fun resumeWithoutAPauseChangesNothing() {
        scheduler().resume()
        assertTrue(live().isEmpty())
    }

    @Test
    fun cancelForgetsThePause() {
        val scheduler = scheduler()
        scheduler.pause()
        scheduler.cancel()
        scheduler.schedule(ModelWorkRequest())
        assertEquals(1, live().size)
    }
}
