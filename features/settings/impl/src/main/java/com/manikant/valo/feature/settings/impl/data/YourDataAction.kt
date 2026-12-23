package com.manikant.valo.feature.settings.impl.data

import androidx.annotation.StringRes

/** One action on the Your data hub (T-07). [onClick] `null` shows it as not available yet. */
internal data class YourDataAction(
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    val tag: String,
    val onClick: (() -> Unit)?,
)
