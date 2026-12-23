package com.manikant.valo.feature.settings.impl.data

import android.content.ContentResolver
import android.provider.DocumentsContract
import androidx.core.net.toUri
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/**
 * Opens the files the user picked with the system file picker (Storage Access Framework), by
 * their content URI as a string, so view models stay testable without Android. Valo never sees a
 * path and needs no storage permission.
 */
internal interface DocumentStreams {
    fun openOutput(uri: String): OutputStream

    fun openInput(uri: String): InputStream

    /** Removes a file Valo created but couldn't finish; best effort. */
    fun delete(uri: String)
}

internal class ContentResolverDocuments(private val resolver: ContentResolver) : DocumentStreams {

    // "w" rather than "wt": every provider supports it, and the picker made a new, empty file.
    override fun openOutput(uri: String): OutputStream =
        resolver.openOutputStream(uri.toUri(), "w") ?: throw FileNotFoundException("No stream")

    override fun openInput(uri: String): InputStream =
        resolver.openInputStream(uri.toUri()) ?: throw FileNotFoundException("No stream")

    @Suppress("SwallowedException") // A provider that can't delete leaves the partial file; nothing else to do.
    override fun delete(uri: String) {
        try {
            DocumentsContract.deleteDocument(resolver, uri.toUri())
        } catch (e: FileNotFoundException) {
            Unit
        } catch (e: SecurityException) {
            Unit
        } catch (e: UnsupportedOperationException) {
            Unit
        } catch (e: IllegalArgumentException) {
            Unit
        }
    }
}
