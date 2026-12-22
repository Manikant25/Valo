package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.manikant.valo.ai.assistant.ScamText

/**
 * The pack's scam help when the app has its text and the pack names a helpline and site, else the
 * generic one. Fixed and human-reviewed (`safety_strings.xml`); the chat and K-03 both show it.
 */
@Composable
internal fun scamHelpText(help: ScamText): String {
    val helpline = help.helpline
    val site = help.reportSite
    return if (help.textKey == "scam_help_in" && helpline != null && site != null) {
        stringResource(R.string.scam_help_in, helpline, site)
    } else {
        stringResource(R.string.scam_help_generic)
    }
}
