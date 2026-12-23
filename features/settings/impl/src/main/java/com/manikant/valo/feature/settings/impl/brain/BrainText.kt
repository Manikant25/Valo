package com.manikant.valo.feature.settings.impl.brain

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.manikant.valo.ai.modelstore.FailureKind
import com.manikant.valo.ai.modelstore.LiteCause
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.feature.settings.impl.R

/** T-05's status line for [ModelState]; [total] is the whole file's size. */
@Composable
internal fun statusText(state: ModelState, total: Long): String = when (state) {
    is ModelState.NotDownloaded -> if (state.partialBytes > 0) {
        stringResource(R.string.brain_status_paused, fileSize(state.partialBytes), fileSize(total))
    } else {
        stringResource(R.string.brain_status_not_downloaded)
    }

    is ModelState.Waiting -> stringResource(
        if (state.wifiOnly) R.string.brain_status_waiting_wifi else R.string.brain_status_waiting_network,
    )

    is ModelState.Downloading ->
        stringResource(R.string.brain_status_downloading, fileSize(state.downloadedBytes), fileSize(state.totalBytes))

    ModelState.Verifying -> stringResource(R.string.brain_status_verifying)

    ModelState.Ready -> stringResource(R.string.brain_status_ready)

    is ModelState.Failed -> failedText(state)

    is ModelState.Lite -> when (state.cause) {
        LiteCause.DeviceTooSmall -> stringResource(R.string.brain_status_lite_device)
        LiteCause.UserChoice -> stringResource(R.string.brain_status_lite_chosen)
    }
}

@Composable
private fun failedText(state: ModelState.Failed): String = when (state.kind) {
    FailureKind.NotEnoughSpace -> stringResource(R.string.brain_failed_space, fileSize(state.neededBytes))
    FailureKind.Network -> stringResource(R.string.brain_failed_network)
    FailureKind.Server -> stringResource(R.string.brain_failed_server)
    FailureKind.Corrupt -> stringResource(R.string.brain_failed_corrupt)
    FailureKind.BlockedHost -> stringResource(R.string.brain_failed_blocked)
}

/** A byte count in the phone's locale and units ("2.59 GB"). */
@Composable
internal fun fileSize(bytes: Long): String = Formatter.formatFileSize(LocalContext.current, bytes)
