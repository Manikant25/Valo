package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.core.data.assistant.RestReason
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * Valo Lite (#243 QA-23): what Valo answers without its brain and, when the brain isn't on the
 * phone, the way to download it ([onDownloadModel], Settings → Valo's brain).
 */
@Composable
internal fun RestingBanner(status: AssistantStatus, onDownloadModel: () -> Unit, modifier: Modifier = Modifier) {
    val reason = (status as? AssistantStatus.Resting)?.reason
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        Banner(
            message = stringResource(
                if (reason ==
                    RestReason.FAILED
                ) {
                    R.string.assistant_resting_failed
                } else {
                    R.string.assistant_resting_no_model
                },
            ),
            tone = StatusTone.Info,
        )
        if (reason != RestReason.FAILED) DownloadModelButton(onDownloadModel)
    }
}

/** "Download the model for full answers": opens Valo's brain in Settings, where the download starts. */
@Composable
internal fun DownloadModelButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ValoButton(
        onClick = onClick,
        haptic = ValoHapticEvent.Tick,
        modifier = modifier.fillMaxWidth().testTag(CHAT_DOWNLOAD_MODEL_TAG),
    ) { Text(stringResource(R.string.assistant_lite_download)) }
}
