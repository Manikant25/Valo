package com.manikant.valo.core.data.portability

import com.manikant.valo.core.security.archive.SealedArchiveException
import java.io.IOException

/** Why a backup file can't be restored; each has its own message on screen. */
enum class ArchiveProblem {
    /** Not a Valo backup file at all. */
    NOT_A_BACKUP,

    /** Made by a newer version of Valo: update the app, then restore. */
    NEWER_VERSION,

    /** The passphrase doesn't open it. */
    WRONG_PASSPHRASE,

    /** The passphrase is right but the file is damaged or incomplete. */
    DAMAGED,
}

/** A backup can't be read. Carries only the [problem], never content, so it is safe to log by type. */
class ArchiveProblemException(val problem: ArchiveProblem, cause: Throwable? = null) :
    IOException("Backup unreadable: $problem", cause) {

    internal companion object {
        /** Keeps the envelope's reason when a read fails inside it; any other read failure is damage. */
        fun from(e: IOException): ArchiveProblemException = when (e) {
            is ArchiveProblemException -> e

            is SealedArchiveException -> ArchiveProblemException(
                when (e.reason) {
                    SealedArchiveException.Reason.NOT_AN_ARCHIVE -> ArchiveProblem.NOT_A_BACKUP
                    SealedArchiveException.Reason.NEWER_VERSION -> ArchiveProblem.NEWER_VERSION
                    SealedArchiveException.Reason.WRONG_PASSPHRASE -> ArchiveProblem.WRONG_PASSPHRASE
                    SealedArchiveException.Reason.DAMAGED -> ArchiveProblem.DAMAGED
                },
                e,
            )

            else -> ArchiveProblemException(ArchiveProblem.DAMAGED, e)
        }
    }
}
