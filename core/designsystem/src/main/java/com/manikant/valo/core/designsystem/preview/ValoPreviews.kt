package com.manikant.valo.core.designsystem.preview

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * Multipreview used by every component and screen: light, dark, Hindi and 1.5× font
 * (APP_SPEC §10.1). Wrap the preview body in [ValoPreviewTheme].
 */
@Preview(name = "Light", uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Hindi", locale = "hi", showBackground = true)
@Preview(name = "Large font", fontScale = 1.5f, showBackground = true)
annotation class ValoPreviews

/** [ValoTheme] plus the canvas background, for previews. */
@Composable
fun ValoPreviewTheme(content: @Composable () -> Unit) {
    ValoTheme {
        Box(Modifier.background(ValoTheme.colors.background.canvas)) {
            content()
        }
    }
}
