package com.iamginsley.barte.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale

/** A round initial badge for a person. Decoration: the name always stands next to it. */
@Composable
fun MemberAvatar(name: String, modifier: Modifier = Modifier, isMe: Boolean = false, size: Dp = 32.dp) {
    val colors = MaterialTheme.colorScheme
    Badge(initial(name), size, if (isMe) colors.primary else colors.secondaryContainer, if (isMe) colors.onPrimary else colors.onSecondaryContainer, modifier)
}

/** Overlapping avatars, like the people on a shared card. */
@Composable
fun AvatarStack(names: List<String>, limit: Int = 4, size: Dp = 28.dp) {
    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(-size * 0.3f)) {
        for (name in names.take(limit)) {
            Badge(initial(name), size, Color(0xFFEDEDF2), Color(0xDE000000), Modifier.border(1.dp, Color(0x1F000000), CircleShape))
        }
        if (names.size > limit) Badge("+${names.size - limit}", size, Color(0xFF3A3A40), Color.White)
    }
}

private fun initial(name: String): String =
    name.trim().let { if (it.isEmpty()) "?" else String(Character.toChars(it.codePointAt(0))).uppercase(Locale.getDefault()) }

@Composable
private fun Badge(text: String, size: Dp, background: Color, color: Color, modifier: Modifier = Modifier) {
    // The circle has a fixed size, so its letter doesn't grow with the system font size.
    val fontSize = with(LocalDensity.current) { (size * 0.44f).toSp() }
    Box(modifier.size(size).background(background, CircleShape).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Text(text, color = color, style = TextStyle(fontSize = fontSize, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}
