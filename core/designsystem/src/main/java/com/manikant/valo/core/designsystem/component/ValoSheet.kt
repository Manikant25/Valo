package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * Modal bottom sheet (APP_SPEC §10.7): `surface.sheet` with `radius.xl` top corners, a
 * `border.strong` drag handle and the theme's `scrim`, used for "How Valo got this" (K-02), edit
 * forms and pickers. Material's sheet handles the drag, the back gesture and the "Dismiss" and
 * "Expand" accessibility actions; [title] becomes the sheet's first heading.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ValoSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ValoTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = ValoTheme.shapes.sheet,
        containerColor = colors.surface.sheet,
        contentColor = colors.content.primary,
        scrimColor = colors.scrim,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.border.strong) },
    ) {
        SheetBody(title = title, content = content)
    }
}

@Composable
private fun SheetBody(title: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = ValoTheme.spacing.gutter, end = ValoTheme.spacing.gutter, bottom = ValoTheme.spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        if (title != null) {
            Text(
                text = title,
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.headlineSm,
            )
        }
        content()
    }
}

/**
 * The modal sheet draws in its own window, which previews don't render, so this preview draws the
 * same surface, handle and body in place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@ValoPreviews
@Composable
private fun ValoSheetPreview() {
    ValoPreviewTheme {
        val colors = ValoTheme.colors
        Box(
            Modifier
                .background(colors.scrim)
                .padding(top = 64.dp),
        ) {
            Surface(
                shape = ValoTheme.shapes.sheet,
                color = colors.surface.sheet,
                contentColor = colors.content.primary,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BottomSheetDefaults.DragHandle(color = colors.border.strong)
                    SheetBody(title = "How Valo got this") {
                        Text("Looked up your total spend for 1–30 Nov, grouped by channel.")
                        StatusPill("92% of spending accounted for", StatusTone.Positive)
                    }
                }
            }
        }
    }
}
