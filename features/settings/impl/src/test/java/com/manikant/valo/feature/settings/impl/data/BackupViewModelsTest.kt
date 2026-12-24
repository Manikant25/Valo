package com.manikant.valo.feature.settings.impl.data

import com.manikant.valo.core.data.portability.ArchiveProblem
import com.manikant.valo.core.data.portability.ArchiveProblemException
import com.manikant.valo.core.data.portability.BackupRepository
import com.manikant.valo.core.data.portability.BackupSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class BackupViewModelsTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val summary = BackupSummary(
        createdAtMillis = 1L,
        transactions = 3,
        accounts = 1,
        goals = 0,
        notes = 0,
        chatMessages = 0,
        includesChat = false,
    )

    private class FakeDocuments(private val readable: Boolean = true) : DocumentStreams {
        val deleted = mutableListOf<String>()

        override fun openOutput(uri: String): OutputStream = ByteArrayOutputStream()

        override fun openInput(uri: String): InputStream =
            if (readable) ByteArrayInputStream(ByteArray(1)) else throw FileNotFoundException("gone")

        override fun delete(uri: String) {
            deleted += uri
        }
    }

    private inner class FakeRepository(
        private val createFails: Boolean = false,
        private val passphrase: String = "right words",
        private val restoreProblem: ArchiveProblem? = null,
    ) : BackupRepository {
        var created: Pair<String, Boolean>? = null
        var restored = 0

        override suspend fun create(out: OutputStream, passphrase: CharArray, includeChat: Boolean): BackupSummary {
            if (createFails) throw IOException("disk full")
            created = String(passphrase) to includeChat
            return summary
        }

        override suspend fun inspect(input: InputStream, passphrase: CharArray): BackupSummary {
            if (String(passphrase) != this.passphrase) throw ArchiveProblemException(ArchiveProblem.WRONG_PASSPHRASE)
            return summary
        }

        override suspend fun restore(input: InputStream, passphrase: CharArray): BackupSummary {
            restoreProblem?.let { throw ArchiveProblemException(it) }
            assertEquals(this.passphrase, String(passphrase))
            restored++
            return summary
        }
    }

    @Test
    fun savingWritesTheBackupWithTheChosenOptions() {
        val repository = FakeRepository()
        val viewModel = BackupViewModel(repository, FakeDocuments(), dispatcher)
        viewModel.save("content://file", "eight chars", includeChat = false)
        assertEquals(BackupState.Saved(summary), viewModel.state.value)
        assertEquals("eight chars" to false, repository.created)
    }

    @Test
    fun aShortPassphraseIsNeverUsed() {
        val repository = FakeRepository()
        val viewModel = BackupViewModel(repository, FakeDocuments(), dispatcher)
        viewModel.save("content://file", "short", includeChat = true)
        assertEquals(BackupState.Idle, viewModel.state.value)
        assertEquals(null, repository.created)
    }

    @Test
    fun aFailedSaveRemovesThePartialFile() {
        val documents = FakeDocuments()
        val viewModel = BackupViewModel(FakeRepository(createFails = true), documents, dispatcher)
        viewModel.save("content://file", "eight chars", includeChat = true)
        assertEquals(BackupState.Failed, viewModel.state.value)
        assertEquals(listOf("content://file"), documents.deleted)
        viewModel.dismissResult()
        assertEquals(BackupState.Idle, viewModel.state.value)
    }

    @Test
    fun restoreChecksThePassphraseThenRestoresWithIt() {
        val repository = FakeRepository()
        val viewModel = RestoreViewModel(repository, FakeDocuments(), dispatcher)
        viewModel.onFilePicked("content://backup")
        viewModel.check("wrong words")
        assertEquals(
            RestoreState.EnterPassphrase(
                "content://backup",
                error = RestoreError.Archive(ArchiveProblem.WRONG_PASSPHRASE),
            ),
            viewModel.state.value,
        )
        assertEquals(0, repository.restored)

        viewModel.check("right words")
        assertEquals(RestoreState.Confirm("content://backup", summary), viewModel.state.value)
        viewModel.restore()
        assertEquals(RestoreState.Done(summary), viewModel.state.value)
        assertEquals(1, repository.restored)
    }

    @Test
    fun aFailedRestoreSaysWhyAndCanStartOver() {
        val viewModel =
            RestoreViewModel(FakeRepository(restoreProblem = ArchiveProblem.DAMAGED), FakeDocuments(), dispatcher)
        viewModel.onFilePicked("content://backup")
        viewModel.check("right words")
        viewModel.restore()
        assertEquals(RestoreState.Failed(RestoreError.Archive(ArchiveProblem.DAMAGED)), viewModel.state.value)
        viewModel.startOver()
        assertEquals(RestoreState.PickFile, viewModel.state.value)
    }

    @Test
    fun anUnreadableFileIsReportedAsSuch() {
        val viewModel = RestoreViewModel(FakeRepository(), FakeDocuments(readable = false), dispatcher)
        viewModel.onFilePicked("content://backup")
        viewModel.check("right words")
        val state = viewModel.state.value
        assertTrue(state is RestoreState.EnterPassphrase && state.error == RestoreError.Unreadable)
    }

    @Test
    fun restoreNeedsAConfirmedCheckFirst() {
        val repository = FakeRepository()
        val viewModel = RestoreViewModel(repository, FakeDocuments(), dispatcher)
        viewModel.restore()
        viewModel.onFilePicked("content://backup")
        viewModel.restore()
        assertEquals(0, repository.restored)
    }
}
