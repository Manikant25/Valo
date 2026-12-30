package com.manikant.valo.feature.settings.impl.data

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.receipt.ReceiptPhotos
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.ReceiptPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ReceiptPhotosTest {

    @get:Rule
    val rule = createComposeRule()

    private val photo = ReceiptPhoto(
        id = "raw-1",
        savedAt = Instant.fromEpochMilliseconds(1_766_000_000_000),
        merchant = "Kestrel Mart",
        amount = Money(23_625, Currency.INR),
        date = LocalDate(2026, 12, 28),
        bytes = 210_000,
    )

    private class MemoryPhotos(initial: List<ReceiptPhoto>) : ReceiptPhotos {
        val images = mutableMapOf("raw-1" to byteArrayOf(1, 2, 3))
        override val photos = MutableStateFlow(initial)

        override suspend fun image(id: String): ByteArray? = images[id]

        override suspend fun delete(id: String) {
            images.remove(id)
            photos.value = photos.value.filterNot { it.id == id }
        }
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the list shows the kept photos`() = runTest {
        val viewModel = ReceiptPhotosViewModel(MemoryPhotos(listOf(photo)))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(
            ReceiptPhotosUiState.Shown(listOf(photo)),
            viewModel.state.first {
                it is ReceiptPhotosUiState.Shown
            },
        )
    }

    @Test
    fun `a photo loads, and delete asks first, then removes only the photo`() = runTest {
        val photos = MemoryPhotos(listOf(photo))
        val viewModel = ReceiptPhotoViewModel("raw-1", photos)
        val image = viewModel.state.value.image
        assertTrue(image is ReceiptPhotoImage.Shown)

        viewModel.onDelete()
        assertTrue(viewModel.state.value.confirmDelete)
        viewModel.onCancelDelete()
        assertTrue(photos.images.containsKey("raw-1"))

        viewModel.onDelete()
        viewModel.onConfirmDelete()
        assertTrue(viewModel.state.value.deleted)
        assertTrue(photos.images.isEmpty())
        assertTrue(photos.photos.value.isEmpty())
    }

    @Test
    fun `a missing photo says so`() = runTest {
        val viewModel = ReceiptPhotoViewModel("gone", MemoryPhotos(emptyList()))
        assertEquals(ReceiptPhotoImage.Missing, viewModel.state.value.image)
    }

    @Test
    fun `the list opens a photo, and an empty list explains when photos are kept`() {
        var opened: String? = null
        rule.setContent {
            ValoTheme {
                ReceiptPhotosScreen(ReceiptPhotosUiState.Shown(listOf(photo)), onBack = {}, onOpen = {
                    opened =
                        it
                })
            }
        }
        rule.onNodeWithText("Kestrel Mart").performClick()
        rule.onNodeWithText("28 Dec 2026 · 206 KB").assertExists()
        assertEquals("raw-1", opened)
    }

    @Test
    fun `an empty list explains when photos are kept`() {
        rule.setContent {
            ValoTheme { ReceiptPhotosScreen(ReceiptPhotosUiState.Shown(emptyList()), onBack = {}, onOpen = {}) }
        }
        rule.onNodeWithText(
            "No receipt photos kept. When you scan a receipt, I ask whether to keep its photo.",
        ).assertExists()
    }

    @Test
    fun `the delete dialog confirms`() {
        var confirmed = 0
        rule.setContent {
            ValoTheme {
                ReceiptPhotoScreen(
                    ReceiptPhotoUiState(image = ReceiptPhotoImage.Missing, confirmDelete = true),
                    onBack = {},
                    onDelete = {},
                    onConfirmDelete = { confirmed++ },
                    onCancelDelete = {},
                )
            }
        }
        rule.onNodeWithText("Delete this photo?").assertExists()
        rule.onNodeWithText("Delete").performClick()
        assertEquals(1, confirmed)
        rule.onNodeWithTag(RECEIPT_PHOTO_TEST_TAG).assertExists()
    }
}
