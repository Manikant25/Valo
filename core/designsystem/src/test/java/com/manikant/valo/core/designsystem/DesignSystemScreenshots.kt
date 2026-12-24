package com.manikant.valo.core.designsystem

import com.manikant.valo.core.screenshottesting.ValoPreview
import com.manikant.valo.core.screenshottesting.ValoPreviewScreenshots
import com.manikant.valo.core.screenshottesting.valoPreviews
import org.robolectric.ParameterizedRobolectricTestRunner

/** Every `@ValoPreviews` preview in this module, light and dark, against `src/test/screenshots`. */
class DesignSystemScreenshots(preview: ValoPreview) : ValoPreviewScreenshots(preview) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun previews() = valoPreviews("com.manikant.valo.core.designsystem")
    }
}
