package com.manikant.valo.feature.activity.impl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val ACTIVITY_RECEIPT_PHOTO_TEST_TAG = "activity_receipt_photo"

private const val THUMBNAIL_EDGE_PX = 240

/**
 * The kept photo of the receipt a payment came from, small and labelled; a tap opens it full size.
 * The bytes are read and shrunk off the main thread; nothing shows until they are ready, or when the
 * photo can't be read.
 */
@Composable
internal fun ReceiptPhotoThumbnail(
    id: String,
    load: suspend (String) -> ByteArray?,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbnail by produceState<Bitmap?>(null, id) {
        value = withContext(Dispatchers.Default) { load(id)?.let(::decodeThumbnail) }
    }
    val bitmap = thumbnail ?: return
    ReceiptPhotoCard(bitmap, onClick = { onOpen(id) }, modifier)
}

@Composable
private fun ReceiptPhotoCard(bitmap: Bitmap, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        Text(
            stringResource(R.string.activity_receipt_photo),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.tertiary,
        )
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.activity_receipt_photo_open),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(96.dp)
                .clip(ValoTheme.shapes.md)
                .clickable(onClick = onClick)
                .testTag(ACTIVITY_RECEIPT_PHOTO_TEST_TAG),
        )
    }
}

/** [bytes] decoded at about [THUMBNAIL_EDGE_PX] on the long edge, never at full size. */
internal fun decodeThumbnail(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= THUMBNAIL_EDGE_PX) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

@ValoPreviews
@Composable
private fun ReceiptPhotoThumbnailPreview() {
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFB08D57.toInt()) }
    ValoPreviewTheme { ReceiptPhotoCard(bitmap, onClick = {}, Modifier.padding(ValoTheme.spacing.gutter)) }
}
