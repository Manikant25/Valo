package com.manikant.valo.core.data.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.manikant.valo.core.database.ReceiptPhotoStore
import com.manikant.valo.core.model.ReceiptPhoto
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/** Turns a receipt photo into the small copy that is kept (#304, owner: compress and save). */
fun interface ReceiptPhotoCompressor {
    /** The compressed image, or null when the photo couldn't be read. */
    suspend fun compress(photo: Uri): ByteArray?
}

/** Kept receipt photos (#304): the list, one image, and deleting one. */
interface ReceiptPhotos {
    /** Every kept photo's details, newest first, and again whenever one changes. */
    val photos: Flow<List<ReceiptPhoto>>

    suspend fun image(id: String): ByteArray?

    suspend fun delete(id: String)
}

internal class StoredReceiptPhotos(private val store: ReceiptPhotoStore) : ReceiptPhotos {
    override val photos: Flow<List<ReceiptPhoto>> get() = store.photos

    override suspend fun image(id: String): ByteArray? = store.image(id)

    override suspend fun delete(id: String) = store.delete(id)
}

/**
 * [ReceiptPhotoCompressor] on Android's [ImageDecoder]: it turns the photo upright from its EXIF
 * orientation and decodes it straight to at most [LONG_EDGE] pixels on its long edge, so a 12 MP
 * photo is never held in memory at full size. The copy is WebP, at [QUALITY], lower again if it
 * is still over [MAX_BYTES]: a receipt stays readable at a few hundred kilobytes.
 */
internal class ImageDecoderReceiptPhotoCompressor(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ReceiptPhotoCompressor {

    override suspend fun compress(photo: Uri): ByteArray? = withContext(io) {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, photo)) { decoder, info, _ ->
                val (width, height) = scaledSize(info.size.width, info.size.height, LONG_EDGE)
                decoder.setTargetSize(width, height)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (_: IOException) {
            null
        } catch (_: ImageDecoder.DecodeException) {
            null
        }
        bitmap?.let { encoded(it).also { _ -> it.recycle() } }
    }

    private fun encoded(bitmap: Bitmap): ByteArray {
        var quality = QUALITY
        var bytes = webp(bitmap, quality)
        while (bytes.size > MAX_BYTES && quality > MIN_QUALITY) {
            quality -= QUALITY_STEP
            bytes = webp(bitmap, quality)
        }
        return bytes
    }

    private fun webp(bitmap: Bitmap, quality: Int): ByteArray {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION") // WEBP is lossy at quality < 100 before Android 11.
            Bitmap.CompressFormat.WEBP
        }
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(format, quality, out)
            out.toByteArray()
        }
    }

    private companion object {
        const val LONG_EDGE = 1600
        const val QUALITY = 70
        const val MIN_QUALITY = 40
        const val QUALITY_STEP = 10
        const val MAX_BYTES = 400_000
    }
}

/** [width] × [height] scaled down so the long edge is at most [longEdge]; never scaled up. */
internal fun scaledSize(width: Int, height: Int, longEdge: Int): Pair<Int, Int> {
    val longest = max(width, height)
    if (longest <= longEdge) return width to height
    val scale = longEdge.toDouble() / longest
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}
