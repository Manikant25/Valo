package com.manikant.valo.feature.widgets.impl.glance

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.manikant.valo.feature.widgets.impl.R
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * W-01's layout (APP_SPEC §8.8): Valo's face for the [model]'s mood, "Safe to spend today", the
 * amount (or "₹ ••••" when hidden) and the days to payday; with app lock on, only "Open Valo".
 * A tap anywhere runs [onOpen] (Home, behind app lock).
 */
@Composable
internal fun SafeToSpendWidgetContent(model: WidgetModel, onOpen: Action) {
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(CORNER_RADIUS.dp)
            .padding(PADDING.dp)
            .clickable(onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(model.mood.drawable),
            contentDescription = context.getString(model.mood.description),
            modifier = GlanceModifier.size(COIN_SIZE.dp),
        )
        Spacer(GlanceModifier.width(GAP.dp))
        Column {
            Text(
                text = context.getString(R.string.widget_safe_title),
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = LABEL_SIZE.sp),
                maxLines = 1,
            )
            when (model) {
                WidgetModel.NotAvailable -> MessageLines(R.string.widget_unavailable, R.string.widget_unavailable_body)
                WidgetModel.Locked -> MessageLines(R.string.widget_locked, R.string.widget_locked_body)
                is WidgetModel.Available -> AvailableLines(model)
            }
        }
    }
}

/** A short [message] and a quieter [body] in place of the amount. */
@Composable
private fun MessageLines(message: Int, body: Int) {
    val context = LocalContext.current
    Text(
        text = context.getString(message),
        style = TextStyle(
            color = GlanceTheme.colors.onSurface,
            fontSize = BODY_SIZE.sp,
            fontWeight = FontWeight.Medium,
        ),
        maxLines = 1,
    )
    Text(
        text = context.getString(body),
        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = LABEL_SIZE.sp),
        maxLines = 1,
    )
}

@Composable
private fun AvailableLines(model: WidgetModel.Available) {
    val context = LocalContext.current
    val amountModifier = if (model.hidden) {
        val hiddenDescription = context.getString(R.string.widget_amount_hidden)
        GlanceModifier.semantics { contentDescription = hiddenDescription }
    } else {
        GlanceModifier
    }
    Text(
        text = model.amount,
        style = TextStyle(
            color = GlanceTheme.colors.onSurface,
            fontSize = AMOUNT_SIZE.sp,
            fontWeight = FontWeight.Bold,
        ),
        maxLines = 1,
        modifier = amountModifier,
    )
    val days = model.daysToPayday ?: return
    Text(
        text = if (days == 0) {
            context.getString(R.string.widget_payday_today)
        } else {
            context.resources.getQuantityString(R.plurals.widget_payday_in, days, days)
        },
        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = LABEL_SIZE.sp),
        maxLines = 1,
    )
}

/** The coin for each mood; the idle one is the app's own mark. */
internal val WidgetMood.drawable: Int
    get() = when (this) {
        WidgetMood.Idle -> DesignR.drawable.ic_valo_mark
        WidgetMood.Happy -> R.drawable.widget_valo_happy
        WidgetMood.Concerned -> R.drawable.widget_valo_concerned
    }

private val WidgetMood.description: Int
    get() = when (this) {
        WidgetMood.Idle -> R.string.widget_mood_idle
        WidgetMood.Happy -> R.string.widget_mood_happy
        WidgetMood.Concerned -> R.string.widget_mood_concerned
    }

private const val CORNER_RADIUS = 24
private const val PADDING = 12
private const val GAP = 12
private const val COIN_SIZE = 48
private const val LABEL_SIZE = 13
private const val BODY_SIZE = 16
private const val AMOUNT_SIZE = 24
