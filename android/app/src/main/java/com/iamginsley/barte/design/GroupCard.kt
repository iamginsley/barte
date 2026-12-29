package com.iamginsley.barte.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.core.model.trCount
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The signature element: every group is a colored card, the same as on the iPhone.
 * The top row (name and my balance) stays readable when cards are stacked.
 */
@Composable
fun GroupCard(
    group: SplitGroup,
    me: UUID?,
    modifier: Modifier = Modifier,
    /** Off for previews of groups I'm not in yet (joining). */
    showsStatus: Boolean = true,
    /** The chat badge; off inside the group, where the toolbar shows it. */
    showsUnread: Boolean = true,
) {
    val balance = group.balance(me)
    val label = cardLabel(group, balance, me, showsStatus)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        CardFrame(group.color, modifier.clearAndSetSemantics { contentDescription = label }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        group.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (group.isShared) Icon(Icons.Filled.People, null, Modifier.size(16.dp))
                    if (showsUnread && group.unreadMessages > 0) UnreadBadge(group.unreadMessages, group.color)
                }
                if (showsStatus) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (group.expenses.isEmpty()) tr(R.string.no_expenses_yet) else statusText(balance, me),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        if (balance != 0L) {
                            Text(Money.format(abs(balance), group.currency), style = MaterialTheme.typography.titleLarge.amount(FontWeight.Bold), maxLines = 1)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.Bottom) {
                AvatarStack(group.members.map { it.name })
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(tr(R.string.total), style = MaterialTheme.typography.labelSmall)
                    Text(Money.format(group.totalSpent, group.currency), style = MaterialTheme.typography.titleSmall.amount())
                }
            }
        }
    }
}

/** At least as tall as a real card; grows with large fonts. The first row sits at the top, the last at the bottom. */
@Composable
private fun CardFrame(color: CardColor, modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Barte.cardRadius)
    Layout(
        content,
        modifier
            .shadow(6.dp, shape)
            .clip(shape)
            .background(color.gradient)
            // The diagonal split from the app icon as a soft sheen.
            .drawBehind {
                val sheen = Path().apply {
                    moveTo(size.width * 0.64f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    lineTo(size.width * 0.5f, size.height)
                    close()
                }
                drawPath(sheen, Color.White.copy(alpha = SHEEN))
            }
            .border(0.5.dp, Color.White.copy(alpha = 0.18f), shape)
            .padding(20.dp),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val inset = 40.dp.roundToPx()
        val rows = measurables.map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
        val height = max(((width + inset) / Barte.CARD_RATIO).roundToInt() - inset, rows.sumOf { it.height })
        layout(width, height) {
            rows.first().place(0, 0)
            rows.last().place(0, height - rows.last().height)
        }
    }
}

internal const val SHEEN = 0.08f

fun statusText(balance: Long, me: UUID?): String = tr(
    when {
        me == null -> R.string.who_are_you
        balance > 0 -> R.string.you_get
        balance < 0 -> R.string.you_owe
        else -> R.string.you_are_square
    },
)

/** What TalkBack reads for a whole card. */
fun cardLabel(group: SplitGroup, balance: Long, me: UUID?, showsStatus: Boolean = true): String = buildList {
    add(group.name)
    if (showsStatus) add(statusText(balance, me) + if (balance == 0L) "" else " " + Money.format(abs(balance), group.currency))
    add(trCount(R.plurals.people_count, group.members.size))
    if (group.isShared) add(tr(R.string.shared))
    if (group.unreadMessages > 0) add(trCount(R.plurals.new_messages, group.unreadMessages))
}.joinToString(", ")

/** New chat messages on a card: a white pill with a bubble and the count. */
@Composable
private fun UnreadBadge(count: Int, color: CardColor) {
    Row(
        Modifier.background(Color.White, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.ChatBubble, null, Modifier.size(11.dp), tint = color.tint)
        Text(if (count > 99) "99+" else "$count", color = color.tint, style = MaterialTheme.typography.labelMedium.amount(FontWeight.Bold))
    }
}

/** A small chip in the card color with an icon: closed groups, expenses. */
@Composable
fun ColorChip(color: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(40.dp).background(color, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
