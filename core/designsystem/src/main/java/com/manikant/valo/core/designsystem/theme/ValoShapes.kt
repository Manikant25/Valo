package com.manikant.valo.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/**
 * Corner radii (APP_SPEC §10.5, restyled for #211): cards `xl`, buttons and chips `full` (pills),
 * bottom sheets 28 dp on the top corners ([sheet]). Read through `ValoTheme.shapes`.
 */
@Immutable
data class ValoShapes(
    val xs: CornerBasedShape = RoundedCornerShape(4.dp),
    val sm: CornerBasedShape = RoundedCornerShape(8.dp),
    val md: CornerBasedShape = RoundedCornerShape(12.dp),
    val lg: CornerBasedShape = RoundedCornerShape(16.dp),
    val xl: CornerBasedShape = RoundedCornerShape(20.dp),
    val full: CornerBasedShape = CircleShape,
    val sheet: CornerBasedShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
) {
    val card: CornerBasedShape get() = xl
    val button: CornerBasedShape get() = full
    val chip: CornerBasedShape get() = full
}

val LocalValoShapes = staticCompositionLocalOf { ValoShapes() }
