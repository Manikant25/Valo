package com.manikant.valo.core.ui.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

/**
 * D-05's image files: a PNG in the cache's `shared_charts/` folder, offered to one app through the
 * share sheet with a read grant for that file only (the FileProvider in this module's manifest
 * shares nothing else). The receiving app may read the file a while after the share, so a file is
 * deleted the next time a chart is shared once it is [MAX_AGE_MILLIS] old; Android may clear the
 * cache sooner. Nothing goes over the network.
 */
object SharedImages {

    /** Writes [bitmap] as a PNG and returns the `content://` address to share. Call off the main thread. */
    @Throws(IOException::class)
    fun save(context: Context, bitmap: Bitmap, now: Long = System.currentTimeMillis()): Uri {
        val folder = File(context.cacheDir, FOLDER)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("No folder for shared images")
        deleteOld(folder, now)
        val file = File(folder, "valo-chart-$now.png")
        file.outputStream().use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)) throw IOException("PNG not written")
        }
        return FileProvider.getUriForFile(context, authority(context), file)
    }

    /** The system share sheet for [uri], with a read grant for it alone. */
    fun shareIntent(uri: Uri, chooserTitle: String): Intent {
        val send = Intent(Intent.ACTION_SEND)
            .setType(MIME_TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The chooser shows a preview of the image from the clip data, under the same grant.
        send.clipData = ClipData.newRawUri(null, uri)
        return Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Deletes the images in [folder] at least [maxAgeMillis] old; returns how many went. */
    internal fun deleteOld(folder: File, now: Long, maxAgeMillis: Long = MAX_AGE_MILLIS): Int =
        folder.listFiles().orEmpty()
            .filter { it.isFile && now - it.lastModified() >= maxAgeMillis }
            .count { it.delete() }

    internal fun authority(context: Context): String = "${context.packageName}.sharedimages"

    internal const val FOLDER = "shared_charts"
    internal const val MIME_TYPE = "image/png"

    /** Long enough for the receiving app to have read the file. */
    internal const val MAX_AGE_MILLIS = 60L * 60L * 1000L
    private const val PNG_QUALITY = 100
}
