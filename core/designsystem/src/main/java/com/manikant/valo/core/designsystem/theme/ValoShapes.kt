package com.manikant.valo.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/**
 * Corner radii (APP_SPEC §10.5): cards `xl`, buttons `md`, chips `full`,
 * bottom sheets `xl` on the top corners ([sheet]). Read through `ValoTheme.shapes`.
 */
@Immutable
data class ValoShapes(
    val xs: CornerBasedShape = RoundedCornerShape(4.dp),
    val sm: CornerBasedShape = RoundedCornerShape(8.dp),
    val md: CornerBasedShape = RoundedCornerShape(12.dp),
    val lg: CornerBasedShape = RoundedCornerShape(16.dp),
    val xl: CornerBasedShape = RoundedCornerShape(20.dp),
    val full: CornerBasedShape = CircleShape,
    val sheet: CornerBasedShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
) {
    val card: CornerBasedShape get() = xl
    val button: CornerBasedShape get() = md
    val chip: CornerBasedShape get() = full
}

val LocalValoShapes = staticCompositionLocalOf { ValoShapes() }
