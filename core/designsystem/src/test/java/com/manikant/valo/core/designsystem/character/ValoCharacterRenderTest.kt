package com.manikant.valo.core.designsystem.character

import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ThemeMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Valo drawn for real (Robolectric's native graphics), with animations off so each mood is its
 * still pose: every mood draws something, no two moods look the same, and the money ring changes
 * the rim. The drawings are saved to `build/valo-renders` to look at after a change.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w720dp-h900dp-xhdpi")
class ValoCharacterRenderTest {

    @get:Rule
    val rule = createComposeRule()

    @Before
    fun stillPoses() {
        val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun show(mode: ThemeMode) = rule.setContent {
        ValoTheme(mode) {
            Column(
                Modifier.background(ValoTheme.colors.background.canvas).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (ValoMood.entries.map { it to emptyList<Float>() } + (ValoMood.Idle to SHARES))
                    .chunked(PER_ROW)
                    .forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (mood, shares) ->
                                val tag = if (shares.isEmpty()) mood.name else "${mood.name}-money"
                                ValoCharacter(mood, Modifier.testTag(tag), size = 120.dp, channelShares = shares)
                            }
                        }
                    }
            }
        }
    }

    private fun capture(tag: String): Bitmap = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()

    private fun pixels(bitmap: Bitmap): IntArray = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    @Test
    fun `in light, every mood draws, no two look alike, and the money ring shows on the rim`() = check(ThemeMode.Light)

    @Test
    fun `in dark, every mood draws, no two look alike, and the money ring shows on the rim`() = check(ThemeMode.Dark)

    private fun check(mode: ThemeMode) {
        show(mode)
        val drawings = ValoMood.entries.associateWith { pixels(capture(it.name)) }
        drawings.forEach { (mood, px) -> assertTrue("$mood draws nothing", px.toSet().size > MIN_COLOURS) }
        assertEquals(ValoMood.entries.size, drawings.values.map { it.toList() }.toSet().size)
        assertNotEquals(drawings.getValue(ValoMood.Idle).toList(), pixels(capture("Idle-money")).toList())
        save(mode)
    }

    private fun save(mode: ThemeMode) {
        val dir = System.getProperty("valo.renders")?.let(::File) ?: return
        dir.mkdirs()
        ValoMood.entries.forEach { mood ->
            File(dir, "valo-${mood.name.lowercase()}-${mode.name.lowercase()}.png").outputStream().use {
                capture(mood.name).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        File(dir, "valo-idle-money-${mode.name.lowercase()}.png").outputStream().use {
            capture("Idle-money").compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private companion object {
        const val PER_ROW = 5
        const val MIN_COLOURS = 8

        /** Card, instant, debit, wallet, BNPL, cash. */
        val SHARES = listOf(0.25f, 0.64f, 0.08f, 0.03f, 0f, 0f)
    }
}
