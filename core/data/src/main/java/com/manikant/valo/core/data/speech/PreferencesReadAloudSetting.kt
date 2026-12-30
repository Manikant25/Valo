package com.manikant.valo.core.data.speech

import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.readAnswersAloud
import kotlinx.coroutines.flow.Flow

/** [ReadAloudSetting] kept with the other app settings, so it moves with a backup. */
internal class PreferencesReadAloudSetting(private val preferences: AppPreferencesRepository) : ReadAloudSetting {
    override val enabled: Flow<Boolean> get() = preferences.readAnswersAloud

    override suspend fun setEnabled(enabled: Boolean) = preferences.setReadAnswersAloud(enabled)
}
