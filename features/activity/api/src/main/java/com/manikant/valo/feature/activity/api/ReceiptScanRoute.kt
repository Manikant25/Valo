package com.manikant.valo.feature.activity.api

import kotlinx.serialization.Serializable

/**
 * Scan a receipt (#304, phase 2): a photo from the camera or the photo picker, read on the phone
 * into a draft the user edits and saves. Opens from quick add.
 */
@Serializable
data object ReceiptScanRoute
