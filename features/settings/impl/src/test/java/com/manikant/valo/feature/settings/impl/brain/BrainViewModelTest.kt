package com.manikant.valo.feature.settings.impl.brain

import com.manikant.valo.ai.modelstore.CatalogModel
import com.manikant.valo.ai.modelstore.DeviceCheck
import com.manikant.valo.ai.modelstore.DeviceTier
import com.manikant.valo.ai.modelstore.LiteCause
import com.manikant.valo.ai.modelstore.ModelCatalog
import com.manikant.valo.ai.modelstore.ModelSettings
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.ai.modelstore.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class BrainViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val store = FakeModelStore()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun showsTheStoreAndTheDeviceCheck() = runTest(dispatcher) {
        val viewModel = BrainViewModel(store, dispatcher)
        backgroundScope.launch { viewModel.uiState.collect {} }

        store.state.value = ModelState.Downloading(10, 100)

        val ui = viewModel.uiState.value
        assertEquals(ModelCatalog.brain, ui.model)
        assertEquals(ModelState.Downloading(10, 100), ui.state)
        assertEquals(DeviceCheck(DeviceTier.Supported, 12, 1_000), ui.device)
    }

    @Test
    fun actionsGoToTheStore() = runTest(dispatcher) {
        val viewModel = BrainViewModel(store, dispatcher)

        viewModel.download()
        viewModel.setAllowMobileData(true)
        viewModel.cancel()
        viewModel.setUseLite(true)
        viewModel.delete()

        assertEquals(listOf("download", "mobile:true", "cancel", "lite:true", "delete"), store.calls)
        assertEquals(ModelSettings(allowMobileData = true, useLite = true), store.settings.value)
    }

    private class FakeModelStore : ModelStore {
        val calls = mutableListOf<String>()
        override val model: CatalogModel = ModelCatalog.brain
        override val state = MutableStateFlow<ModelState>(ModelState.NotDownloaded())
        override val settings = MutableStateFlow(ModelSettings())

        override fun deviceCheck() = DeviceCheck(DeviceTier.Supported, memoryGb = 12, freeBytes = 1_000)

        override fun download() {
            calls += "download"
        }

        override fun cancel() {
            calls += "cancel"
        }

        override fun delete() {
            calls += "delete"
        }

        override fun setAllowMobileData(allow: Boolean) {
            calls += "mobile:$allow"
            settings.value = settings.value.copy(allowMobileData = allow)
        }

        override fun setUseLite(useLite: Boolean) {
            calls += "lite:$useLite"
            settings.value = settings.value.copy(useLite = useLite)
        }

        override fun liteCause(): LiteCause? = null

        override fun readyFile(): File? = null
    }
}
