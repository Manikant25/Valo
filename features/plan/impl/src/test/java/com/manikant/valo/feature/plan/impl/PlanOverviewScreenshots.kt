package com.manikant.valo.feature.plan.impl

import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * P-01 Plan on [PlanTestData] (the synthetic ledger the screen tests use, worked out by the real
 * engines), light and dark, against `src/test/screenshots`. It has no `@ValoPreviews` preview
 * because its data needs the engines, which previews can't reach; the capture matches the
 * preview goldens' setup (a 360 × 760 dp phone at 1.5×, animations off).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h760dp-hdpi")
class PlanOverviewScreenshots(private val dark: Boolean) {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun stillAnimations() {
        val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    @Test
    fun matchesGolden() {
        compose.setContent {
            val base = LocalConfiguration.current
            val configuration = remember(base) {
                Configuration(base).apply {
                    val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
                }
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                Box(Modifier.testTag(TAG)) {
                    ValoPreviewTheme { PlanScreen(PlanTestData.ready(), PlanActions()) }
                }
            }
        }
        compose.onNodeWithTag(TAG).captureToImage().asAndroidBitmap().captureRoboImage(
            filePath = "src/test/screenshots/PlanScreen.Overview.${if (dark) "Dark" else "Light"}.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = CHANGE_THRESHOLD),
            ),
        )
    }

    companion object {
        private const val TAG = "plan-overview"
        private const val CHANGE_THRESHOLD = 0.005f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes() = listOf(false, true)
    }
}
