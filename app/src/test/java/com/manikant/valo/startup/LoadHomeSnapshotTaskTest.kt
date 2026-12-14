package com.manikant.valo.startup

import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.HomeState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoadHomeSnapshotTaskTest {

    private val home = object : HomeRepository {
        override val home = MutableStateFlow<HomeState>(HomeState.Loading)
    }

    @Test
    fun finishesOnceTheSnapshotIsLoaded() = runTest {
        val task = launch { LoadHomeSnapshotTask(home).run() }
        runCurrent()
        assertFalse(task.isCompleted)

        home.home.value = HomeState.Empty
        runCurrent()

        assertTrue(task.isCompleted)
    }
}
