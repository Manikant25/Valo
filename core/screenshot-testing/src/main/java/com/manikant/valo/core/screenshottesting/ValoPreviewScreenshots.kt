package com.manikant.valo.core.screenshottesting

import android.content.res.Configuration
import android.graphics.Bitmap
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
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import sergio.sastre.composable.preview.scanner.android.AndroidComposablePreviewScanner
import sergio.sastre.composable.preview.scanner.android.AndroidPreviewInfo
import sergio.sastre.composable.preview.scanner.core.preview.ComposablePreview

/**
 * Screenshot tests for every `@ValoPreviews` preview in a module, in light and dark (APP_SPEC §11).
 * English only for now: the Hindi and large-font previews are skipped.
 *
 * To cover a module, apply `alias(libs.plugins.valo.android.screenshots)` in its build file and
 * add one class under `src/test`:
 *
 * ```
 * class HomeScreenshots(preview: ValoPreview) : ValoPreviewScreenshots(preview) {
 *     companion object {
 *         @JvmStatic
 *         @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
 *         fun previews() = valoPreviews("com.manikant.valo.feature.home.impl")
 *     }
 * }
 * ```
 *
 * then run `./gradlew :<module>:recordRoborazziDebug` and commit the PNGs it writes to
 * `src/test/screenshots/`. A new screen needs no test code at all: give it a `@ValoPreviews`
 * preview on synthetic data (never real amounts, merchants or accounts), and record again.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SCREENSHOT_SDK], qualifiers = SCREEN)
abstract class ValoPreviewScreenshots(private val preview: ValoPreview) {

    @get:Rule
    val compose = createComposeRule()

    /** Valo and other loops hold their still pose, as with "Remove animations" on. */
    @Before
    fun stillAnimations() {
        val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    /**
     * Light or dark comes from the preview's `uiMode`, given to the content through
     * [LocalConfiguration] (what `isSystemInDarkTheme()` reads) instead of a configuration change,
     * which would restart the activity mid-test.
     */
    @Test
    fun matchesGolden() {
        compose.setContent {
            val base = LocalConfiguration.current
            val configuration = remember(base) {
                Configuration(base).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        (preview.preview.previewInfo.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                }
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                Box(Modifier.testTag(PREVIEW_TAG)) { preview.preview() }
            }
        }
        // Compose's own capture, which redraws the window before copying it.
        val image = compose.onNodeWithTag(PREVIEW_TAG).captureToImage().asAndroidBitmap()
        // A one-colour image is an undrawn screen, never a preview: fail rather than record it.
        assertFalse("${preview.name} captured blank", image.isOneColour())
        image.captureRoboImage(
            filePath = "$GOLDEN_DIRECTORY/${preview.name}.png",
            // Built here, inside Robolectric's sandbox: the options read its configuration.
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = CHANGE_THRESHOLD),
            ),
        )
    }
}

private fun Bitmap.isOneColour(): Boolean {
    val pixels = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    return pixels.all { it == pixels[0] }
}

/** One preview to capture, named after its function and its light or dark variant. */
class ValoPreview internal constructor(internal val preview: ComposablePreview<AndroidPreviewInfo>) {

    /** e.g. `HomeScreenKt.HomeScreenPreview.Dark.2`: the golden's file name, without `.png`. */
    val name: String = listOfNotNull(
        preview.declaringClass.substringAfterLast('.'),
        preview.methodName,
        preview.previewInfo.name,
        preview.previewIndex?.toString(),
    ).joinToString(".").replace(UNSAFE_FILE_CHARACTERS, "_")

    override fun toString() = name
}

/** The light and dark `@ValoPreviews` previews (private ones included) under [packages]. */
fun valoPreviews(vararg packages: String): List<ValoPreview> = AndroidComposablePreviewScanner()
    .scanPackageTrees(*packages)
    .includePrivatePreviews()
    .filterPreviews { it.name in CAPTURED_PREVIEWS }
    .getPreviews()
    .map(::ValoPreview)
    .sortedBy { it.name }

/** `@ValoPreviews`' names for the variants captured; "Hindi" and "Large font" are left out for now. */
private val CAPTURED_PREVIEWS = setOf("Light", "Dark")

/**
 * Android 15: on Robolectric's newest image (Android 17) some screens were now and then captured
 * undrawn, and a fixed level keeps goldens stable when compileSdk moves.
 */
private const val SCREENSHOT_SDK = 35

/** A phone (360 × 760 dp) at 1.5×, so goldens stay small. */
private const val SCREEN = "w360dp-h760dp-hdpi"

private const val GOLDEN_DIRECTORY = "src/test/screenshots"

private const val PREVIEW_TAG = "valo-preview"

/**
 * Share of pixels allowed to differ: text antialiasing differs a little between macOS and the
 * Linux CI runners. A real change (a colour, a moved line) changes far more.
 */
private const val CHANGE_THRESHOLD = 0.005f

private val UNSAFE_FILE_CHARACTERS = Regex("[^A-Za-z0-9._-]")
