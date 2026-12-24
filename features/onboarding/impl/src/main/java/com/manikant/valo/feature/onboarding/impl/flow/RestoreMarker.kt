package com.manikant.valo.feature.onboarding.impl.flow

import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.feature.settings.api.BackupRestoredListener
import kotlinx.coroutines.flow.first

/**
 * Remembers that a backup replaced this phone's data while onboarding was still running (the
 * moving-phones transfer screen opens the restore), so the restart that follows resumes at
 * permissions instead of the transfer screen ([OnboardingFlow.resumeAt]). A restore from Settings
 * after setup is done changes nothing here.
 */
internal class RestoreMarker(
    private val preferences: AppPreferencesRepository,
    private val store: OnboardingStateStore,
) : BackupRestoredListener {

    override suspend fun onBackupRestored() {
        if (preferences.preferences.first().onboarding.completed) return
        store.update { it.copy(restoredFromBackup = true) }
    }
}
