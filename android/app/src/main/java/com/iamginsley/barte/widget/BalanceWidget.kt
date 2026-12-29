package com.iamginsley.barte.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.BarteLink
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.core.model.trCount
import com.iamginsley.barte.core.service.WidgetSnapshot
import com.iamginsley.barte.core.service.WidgetSync
import com.iamginsley.barte.design.DarkBarte
import com.iamginsley.barte.design.LightBarte
import com.iamginsley.barte.design.tint
import kotlin.math.abs

class BalanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BalanceWidget()
}

/** "Du bekommst 42 €": my balance across all groups, and next to it the groups behind it when there is room. */
class BalanceWidget : GlanceAppWidget() {
    private companion object {
        val Small = DpSize(110.dp, 110.dp)
        val Wide = DpSize(230.dp, 110.dp)
    }

    override val sizeMode = SizeMode.Responsive(setOf(Small, Wide))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetSync.read(context)
        provideContent { GlanceTheme { Content(context, snapshot) } }
    }

    @Composable
    private fun Content(context: Context, snapshot: WidgetSnapshot?) {
        Row(
            GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(16.dp)
                .clickable(open(context, BarteLink.HOME)),
        ) {
            Column(GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(ImageProvider(R.drawable.ic_notification), null, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.primary))
                    Spacer(GlanceModifier.width(4.dp))
                    Text(tr(R.string.app_name), style = TextStyle(GlanceTheme.colors.onSurface, 14.sp, FontWeight.Medium))
                }
                Spacer(GlanceModifier.defaultWeight())
                if (snapshot == null) Muted(tr(R.string.widget_signed_out)) else Total(snapshot)
            }
            if (snapshot != null && snapshot.groups.isNotEmpty() && LocalSize.current.width >= Wide.width) {
                Spacer(GlanceModifier.width(16.dp))
                Column(GlanceModifier.defaultWeight()) { for (group in snapshot.groups.take(3)) GroupLine(context, group) }
            }
        }
    }

    @Composable
    private fun Total(snapshot: WidgetSnapshot) {
        val first = snapshot.totals.firstOrNull()
        if (first == null) {
            Text(tr(R.string.widget_square), style = TextStyle(positive, 18.sp, FontWeight.Bold))
            return
        }
        Muted(tr(if (first.cents > 0) R.string.you_get else R.string.you_owe))
        Text(Money.format(abs(first.cents), first.currency), style = TextStyle(balance(first.cents), 22.sp, FontWeight.Bold), maxLines = 1)
        if (snapshot.totals.size > 1) Muted(trCount(R.plurals.widget_more_currencies, snapshot.totals.size - 1))
    }

    @Composable
    private fun GroupLine(context: Context, group: WidgetSnapshot.Group) {
        Row(
            GlanceModifier.fillMaxWidth().padding(bottom = 8.dp).clickable(open(context, BarteLink.group(group.id))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val color = CardColor.of(group.color).tint
            Box(GlanceModifier.size(8.dp).cornerRadius(4.dp).background(ColorProvider(color, color))) { }
            Spacer(GlanceModifier.width(8.dp))
            Column {
                Text(group.name, style = TextStyle(GlanceTheme.colors.onSurfaceVariant, 12.sp), maxLines = 1)
                Text(
                    Money.format(group.balance, group.currency, showsSign = true), maxLines = 1,
                    style = TextStyle(balance(group.balance), 14.sp, FontWeight.Medium),
                )
            }
        }
    }

    @Composable
    private fun Muted(text: String) = Text(text, style = TextStyle(GlanceTheme.colors.onSurfaceVariant, 12.sp))

    private val positive = ColorProvider(LightBarte.positive, DarkBarte.positive)
    private val negative = ColorProvider(LightBarte.negative, DarkBarte.negative)
    private fun balance(cents: Long) = if (cents > 0) positive else negative

    private fun open(context: Context, link: String) =
        actionStartActivity(Intent(Intent.ACTION_VIEW, link.toUri()).setPackage(context.packageName))
}
