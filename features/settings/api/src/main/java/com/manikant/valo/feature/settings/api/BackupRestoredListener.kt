package com.manikant.valo.feature.settings.api

/**
 * Told once a backup file (D-03) has replaced this phone's data, before the app restarts. Bound in
 * Koin by any feature that has to remember it across the restart (onboarding's *Moving from another
 * phone?* resumes at permissions). Not called when the restore is cancelled or fails.
 */
fun interface BackupRestoredListener {
    suspend fun onBackupRestored()
}
