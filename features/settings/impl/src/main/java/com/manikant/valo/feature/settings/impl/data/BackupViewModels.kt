package com.manikant.valo.feature.settings.impl.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.portability.ArchiveProblem
import com.manikant.valo.core.data.portability.ArchiveProblemException
import com.manikant.valo.core.data.portability.BackupRepository
import com.manikant.valo.core.data.portability.BackupSummary
import com.manikant.valo.feature.settings.api.BackupRestoredListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** The shortest passphrase the backup screen accepts. Longer is better; the screen says so. */
internal const val MIN_PASSPHRASE_LENGTH = 8

/** D-03, making a backup. */
internal sealed interface BackupState {
    data object Idle : BackupState

    data object Saving : BackupState

    data class Saved(val summary: BackupSummary) : BackupState

    /** Couldn't write the file (the picked location refused, or the disk filled up). */
    data object Failed : BackupState
}

internal class BackupViewModel(
    private val repository: BackupRepository,
    private val documents: DocumentStreams,
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val mutableState = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = mutableState.asStateFlow()

    /** Writes the backup into the file the user just created at [uri]. */
    fun save(uri: String, passphrase: String, includeChat: Boolean) {
        if (mutableState.value == BackupState.Saving || passphrase.length < MIN_PASSPHRASE_LENGTH) return
        mutableState.value = BackupState.Saving
        viewModelScope.launch {
            mutableState.value = try {
                val out = withContext(ioDispatcher) { documents.openOutput(uri) }
                BackupState.Saved(repository.create(out, passphrase.toCharArray(), includeChat))
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // Nothing is logged: the reason could name the file's location.
                withContext(ioDispatcher) { documents.delete(uri) }
                BackupState.Failed
            }
        }
    }

    fun dismissResult() {
        if (mutableState.value != BackupState.Saving) mutableState.value = BackupState.Idle
    }
}

/** Why a restore didn't happen: the archive's own problems, or a file that couldn't be read at all. */
internal sealed interface RestoreError {
    data class Archive(val problem: ArchiveProblem) : RestoreError

    data object Unreadable : RestoreError
}

/** D-03, restoring: pick → passphrase → confirm what it holds → restore → restart. */
internal sealed interface RestoreState {
    data object PickFile : RestoreState

    data class EnterPassphrase(val uri: String, val checking: Boolean = false, val error: RestoreError? = null) :
        RestoreState

    data class Confirm(val uri: String, val summary: BackupSummary) : RestoreState

    data object Restoring : RestoreState

    data class Failed(val error: RestoreError) : RestoreState

    /** Restored: the app restarts so nothing in memory still shows the old data. */
    data class Done(val summary: BackupSummary) : RestoreState
}

/**
 * D-03, restoring a backup. Once the data is replaced, every [BackupRestoredListener] is told before
 * the screen offers the restart, so what they record survives it (onboarding resumes at permissions).
 */
internal class RestoreViewModel(
    private val repository: BackupRepository,
    private val documents: DocumentStreams,
    private val ioDispatcher: CoroutineDispatcher,
    private val listeners: List<BackupRestoredListener>,
) : ViewModel() {

    private val mutableState = MutableStateFlow<RestoreState>(RestoreState.PickFile)
    val state: StateFlow<RestoreState> = mutableState.asStateFlow()

    /** Kept between the check and the restore only; never logged or saved. */
    private var passphrase: CharArray? = null

    fun onFilePicked(uri: String) {
        forget()
        mutableState.value = RestoreState.EnterPassphrase(uri)
    }

    /** Checks [words] against the picked file and shows what it holds; changes nothing. */
    fun check(words: String) {
        val current = mutableState.value as? RestoreState.EnterPassphrase ?: return
        if (current.checking || words.isEmpty()) return
        mutableState.value = current.copy(checking = true, error = null)
        viewModelScope.launch {
            mutableState.value = try {
                val input = withContext(ioDispatcher) { documents.openInput(current.uri) }
                val summary = repository.inspect(input, words.toCharArray())
                passphrase = words.toCharArray()
                RestoreState.Confirm(current.uri, summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                current.copy(checking = false, error = e.toRestoreError())
            }
        }
    }

    /** Replaces this phone's data with the backup the user confirmed. */
    fun restore() {
        val current = mutableState.value as? RestoreState.Confirm ?: return
        val words = passphrase ?: return
        mutableState.value = RestoreState.Restoring
        viewModelScope.launch {
            mutableState.value = try {
                val input = withContext(ioDispatcher) { documents.openInput(current.uri) }
                val summary = repository.restore(input, words)
                tellListeners()
                RestoreState.Done(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                RestoreState.Failed(e.toRestoreError())
            } finally {
                forget()
            }
        }
    }

    /** The data is already replaced: a listener that can't record it doesn't turn the restore into a failure. */
    private suspend fun tellListeners() = listeners.forEach { listener ->
        try {
            listener.onBackupRestored()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            Unit
        }
    }

    fun startOver() {
        forget()
        mutableState.value = RestoreState.PickFile
    }

    override fun onCleared() = forget()

    private fun forget() {
        passphrase?.fill(' ')
        passphrase = null
    }

    private fun IOException.toRestoreError(): RestoreError =
        if (this is ArchiveProblemException) RestoreError.Archive(problem) else RestoreError.Unreadable
}
