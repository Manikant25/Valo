package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.feature.onboarding.impl.R

/**
 * Whose notifications Valo reads, once access is granted: the known bank and payment apps on this
 * phone (on by default), then *Add another app* with the apps that have posted since (off until
 * added). Package names only; nothing they posted.
 */
@Composable
internal fun NotificationAppChoice(apps: List<NotificationApp>, onAppRead: (String, Boolean) -> Unit) {
    val (known, others) = apps.partition { it.known }
    ValoCard {
        SectionHeading(stringResource(R.string.onboarding_apps_title))
        val knownLine = if (known.isEmpty()) R.string.onboarding_apps_none_known else R.string.onboarding_apps_known
        Note(stringResource(knownLine))
        known.forEach { app -> AppRow(app, onAppRead) }
    }
    ValoCard {
        SectionHeading(stringResource(R.string.onboarding_apps_other_title))
        val otherLine = if (others.isEmpty()) R.string.onboarding_apps_other_none else R.string.onboarding_apps_other
        Note(stringResource(otherLine))
        others.forEach { app -> AppRow(app, onAppRead) }
    }
}

@Composable
private fun AppRow(app: NotificationApp, onAppRead: (String, Boolean) -> Unit) {
    SwitchRow(
        title = app.label,
        body = app.packageName.takeIf { it != app.label },
        checked = app.read,
        onCheckedChange = { onAppRead(app.packageName, it) },
        modifier = Modifier.testTag(notificationAppTag(app.packageName)),
    )
}

/** Lets UI tests find an app's switch on O-07. */
internal fun notificationAppTag(packageName: String) = "onboarding_app_$packageName"
