package com.manikant.valo.feature.activity.impl.receipt

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Where the camera app puts a receipt photo for Valo to read: a file in Valo's own cache, shared
 * with the camera through the app's FileProvider (`receipt_photos/`), and deleted once read.
 * Photos left by a scan the system cut short are cleared on the next [newPhoto].
 */
internal class ReceiptPhotoFiles(private val context: Context) {

    private val folder: File get() = File(context.cacheDir, FOLDER)

    /** A new, empty file for the camera to write into, as a content Uri it can be given. */
    fun newPhoto(): Uri {
        folder.mkdirs()
        folder.listFiles()?.forEach { it.delete() }
        val file = File.createTempFile("receipt", ".jpg", folder)
        return FileProvider.getUriForFile(context, "${context.packageName}.sharedimages", file)
    }

    /** Deletes a photo [newPhoto] made; any other Uri (a picked photo) is left alone. */
    fun discard(photo: Uri) {
        val name = photo.lastPathSegment ?: return
        val file = File(folder, name.substringAfterLast('/'))
        if (photo.authority == "${context.packageName}.sharedimages" && file.parentFile == folder) file.delete()
    }

    private companion object {
        const val FOLDER = "receipt_photos"
    }
}
