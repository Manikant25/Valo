package com.manikant.valo.feature.settings.impl.data

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.ReceiptPhoto
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.feature.settings.impl.R
import kotlinx.datetime.toJavaLocalDate
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import java.time.format.DateTimeFormatter

/** Receipt photos (#304), opened from Your data: the kept photos, newest first; one opens full size. */
@Composable
internal fun ReceiptPhotosScreenRoute(
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    viewModel: ReceiptPhotosViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReceiptPhotosScreen(state, onBack = onBack, onOpen = onOpen)
}

@Composable
internal fun ReceiptPhotosScreen(
    state: ReceiptPhotosUiState,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.receipt_photos_title),
        onBack = onBack,
        modifier = modifier.testTag(RECEIPT_PHOTOS_TEST_TAG),
    ) { padding ->
        when (state) {
            ReceiptPhotosUiState.Loading -> Unit

            is ReceiptPhotosUiState.Shown -> if (state.photos.isEmpty()) {
                Text(
                    stringResource(R.string.receipt_photos_empty),
                    modifier = Modifier
                        .padding(padding)
                        .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.content.secondary,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(
                        horizontal = ValoTheme.spacing.gutter,
                        vertical = ValoTheme.spacing.lg,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
                ) {
                    items(state.photos, key = { it.id }) { photo -> PhotoRow(photo) { onOpen(photo.id) } }
                }
            }
        }
    }
}

@Composable
private fun PhotoRow(photo: ReceiptPhoto, onClick: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    ValoCard(modifier = Modifier.fillMaxWidth(), onClick = onClick, haptic = ValoHapticEvent.Tick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    photo.merchant ?: stringResource(R.string.receipt_photos_no_shop),
                    style = ValoTheme.typography.titleSm,
                )
                Spacer(Modifier.height(ValoTheme.spacing.xs))
                Text(
                    DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(photo.date.toJavaLocalDate()) + " · " +
                        stringResource(R.string.receipt_photo_size, (photo.bytes + KILOBYTE - 1) / KILOBYTE),
                    style = ValoTheme.typography.caption,
                    color = ValoTheme.colors.content.secondary,
                )
            }
            AmountText(photo.amount)
        }
    }
}

/** One kept photo, full size, with Delete (asked first; the expense stays). */
@Composable
internal fun ReceiptPhotoScreenRoute(id: String, onBack: () -> Unit) {
    val viewModel: ReceiptPhotoViewModel = koinViewModel { parametersOf(id) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReceiptPhotoScreen(
        state,
        onBack = onBack,
        onDelete = viewModel::onDelete,
        onConfirmDelete = viewModel::onConfirmDelete,
        onCancelDelete = viewModel::onCancelDelete,
    )
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }
}

@Composable
internal fun ReceiptPhotoScreen(
    state: ReceiptPhotoUiState,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.receipt_photo_title),
        onBack = onBack,
        modifier = modifier.testTag(RECEIPT_PHOTO_TEST_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            when (val image = state.image) {
                ReceiptPhotoImage.Loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ValoTheme.colors.accent.fill)
                }

                ReceiptPhotoImage.Missing -> Note(R.string.receipt_photo_missing)

                is ReceiptPhotoImage.Shown -> Photo(image.bytes)
            }
            if (state.image is ReceiptPhotoImage.Shown) {
                ValoOutlinedButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.receipt_photo_delete))
                }
            }
        }
    }
    if (state.confirmDelete) {
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text(stringResource(R.string.receipt_photo_delete_title)) },
            text = { Text(stringResource(R.string.receipt_photo_delete_body)) },
            confirmButton = {
                TextButton(onClick = onConfirmDelete) { Text(stringResource(R.string.receipt_photo_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = onCancelDelete) { Text(stringResource(R.string.receipt_photo_cancel)) }
            },
        )
    }
}

/** The kept image, decoded once; a broken one says so instead of crashing. */
@Composable
private fun Photo(bytes: ByteArray) {
    val bitmap = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    if (bitmap == null) {
        Note(R.string.receipt_photo_unreadable)
    } else {
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(R.string.receipt_photo_title),
            modifier = Modifier.fillMaxWidth().testTag(RECEIPT_PHOTO_IMAGE_TEST_TAG),
            contentScale = ContentScale.FillWidth,
        )
    }
}

@Composable
private fun Note(text: Int) {
    Text(
        stringResource(text),
        style = ValoTheme.typography.bodyMd,
        color = ValoTheme.colors.content.secondary,
    )
}

private const val KILOBYTE = 1024

/** Lets UI tests find the screens. */
const val RECEIPT_PHOTOS_TEST_TAG = "receipt_photos"
const val RECEIPT_PHOTO_TEST_TAG = "receipt_photo"
const val RECEIPT_PHOTO_IMAGE_TEST_TAG = "receipt_photo_image"
