package com.manikant.valo.feature.onboarding.impl.sources

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.ui.NotificationAppChoice
import org.koin.compose.viewmodel.koinViewModel

/**
 * C-04's app list: O-07's choice of whose notifications Valo reads, to change later. The known
 * bank and payment apps on this phone, then *Add another app*.
 */
@Composable
internal fun NotificationAppsRouteScreen(onBack: () -> Unit) {
    val viewModel: DataSourcesViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    NotificationAppsScreen(apps = state.notificationApps, onAppRead = viewModel::setAppRead, onBack = onBack)
}

@Composable
internal fun NotificationAppsScreen(
    apps: List<NotificationApp>,
    onAppRead: (String, Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.data_sources_apps_title),
        onBack = onBack,
        modifier = modifier.testTag(NOTIFICATION_APPS_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            NotificationAppChoice(apps, onAppRead)
        }
    }
}

@ValoPreviews
@Composable
private fun NotificationAppsPreview() {
    ValoPreviewTheme { NotificationAppsScreen(apps = PREVIEW_APPS, onAppRead = { _, _ -> }, onBack = {}) }
}
