package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.screenshottesting.ValoPreview
import com.manikant.valo.core.screenshottesting.ValoPreviewScreenshots
import com.manikant.valo.core.screenshottesting.valoPreviews
import org.robolectric.ParameterizedRobolectricTestRunner

/** Every `@ValoPreviews` preview in this module, light and dark, against `src/test/screenshots`. */
class AssistantScreenshots(preview: ValoPreview) : ValoPreviewScreenshots(preview) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun previews() = valoPreviews("com.manikant.valo.feature.assistant.impl")
    }
}
