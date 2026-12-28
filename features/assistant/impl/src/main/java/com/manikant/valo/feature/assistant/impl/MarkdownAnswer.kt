package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.ai.assistant.AnswerMarkdown
import com.manikant.valo.ai.assistant.MarkdownBlock
import com.manikant.valo.ai.assistant.MarkdownInline
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures

/**
 * A model answer drawn as Markdown (#274), in the chat's own look: Figtree, theme colours,
 * light and dark. [streaming] text is re-parsed on every delta with its half-written end tidied
 * ([AnswerMarkdown.streamable]), so formatting appears as it arrives and a table grows row by row.
 * What shows is words only, so TalkBack reads words and copying gives clean text.
 */
@Composable
internal fun MarkdownAnswer(text: String, streaming: Boolean, modifier: Modifier = Modifier) {
    val blocks = remember(text, streaming) { AnswerMarkdown.parse(text, streaming) }
    MarkdownBlocks(blocks, modifier)
}

@Composable
private fun MarkdownBlocks(blocks: List<MarkdownBlock>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        blocks.forEach { MarkdownBlockView(it) }
    }
}

@Composable
private fun MarkdownBlockView(block: MarkdownBlock) {
    when (block) {
        is MarkdownBlock.Paragraph -> Text(annotated(block.text), style = ValoTheme.typography.bodyLg)

        is MarkdownBlock.Heading -> Text(
            annotated(block.text),
            modifier = Modifier.semantics { heading() },
            style = if (block.level <= 2) ValoTheme.typography.titleMd else ValoTheme.typography.titleSm,
        )

        is MarkdownBlock.ListBlock -> MarkdownList(block)

        is MarkdownBlock.Quote -> MarkdownQuote(block)

        is MarkdownBlock.Table -> MarkdownTable(block)
    }
}

@Composable
private fun MarkdownList(list: MarkdownBlock.ListBlock) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        list.items.forEachIndexed { index, item ->
            Row {
                if (list.ordered) {
                    Text(
                        "${list.start + index}.",
                        modifier = Modifier.widthIn(min = NUMBER_WIDTH).alignByBaseline(),
                        style = ValoTheme.typography.bodyLg.withTabularFigures(),
                        color = ValoTheme.colors.content.secondary,
                    )
                } else {
                    Bullet(Modifier.alignByBaseline())
                }
                // The marker sits on the first line's baseline, however tall that line is.
                MarkdownBlocks(item.blocks, Modifier.padding(start = ValoTheme.spacing.xs).alignByBaseline())
            }
        }
    }
}

/**
 * A bullet drawn as a dot behind a no-break space in the body style, not a "•" glyph: the glyph
 * comes from a fallback font that makes the line taller, and the space keeps the first line's
 * height and centre. TalkBack doesn't read it.
 */
@Composable
private fun Bullet(modifier: Modifier = Modifier) {
    val color = ValoTheme.colors.content.secondary
    val radius = with(LocalDensity.current) { BULLET_DOT.toPx() / 2 }
    Text(
        "\u00A0",
        modifier = modifier
            .width(BULLET_WIDTH)
            .clearAndSetSemantics {}
            .drawBehind { drawCircle(color, radius, Offset(size.width / 2, size.height / 2)) },
        style = ValoTheme.typography.bodyLg,
    )
}

/** A note or warning: a bronze bar beside quieter text. */
@Composable
private fun MarkdownQuote(quote: MarkdownBlock.Quote) {
    Row(Modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier
                .width(QUOTE_BAR)
                .fillMaxHeight()
                .background(ValoTheme.colors.accent.primary, ValoTheme.shapes.xs),
        )
        CompositionLocalProvider(LocalContentColor provides ValoTheme.colors.content.secondary) {
            MarkdownBlocks(quote.blocks, Modifier.padding(start = ValoTheme.spacing.md))
        }
    }
}

/** Bold, italic and inline code as span styles; code in the body font's figures, on a sunken tint. */
@Composable
internal fun annotated(text: MarkdownInline): AnnotatedString {
    val codeBackground = ValoTheme.colors.surface.quiet
    return remember(text, codeBackground) { spansOf(text, codeBackground) }
}

internal fun spansOf(text: MarkdownInline, codeBackground: Color = Color.Unspecified): AnnotatedString =
    buildAnnotatedString {
        text.spans.forEach { span ->
            val style = SpanStyle(
                fontWeight = if (span.bold) FontWeight.SemiBold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                fontFamily = if (span.code) FontFamily.Monospace else null,
                background = if (span.code) codeBackground else Color.Unspecified,
            )
            withStyle(style) { append(span.text) }
        }
    }

private val BULLET_WIDTH = 14.dp
private val BULLET_DOT = 5.dp
private val NUMBER_WIDTH = 20.dp
private val QUOTE_BAR = 3.dp
