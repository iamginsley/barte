package com.iamginsley.barte.design

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iamginsley.barte.core.model.CardColor

// The app follows Material 3 and the phone's own colors (Material You on Android 12+), like the
// iPhone app follows iOS. The colored cards are the one thing both share; their colors never change
// with the wallpaper, because people know their groups by them.

@Immutable
data class BarteColors(
    /** I get money. */
    val positive: Color,
    /** I owe money. */
    val negative: Color,
)

internal val LightBarte = BarteColors(positive = Color(0xFF1B6E31), negative = Color(0xFFB3141C))
internal val DarkBarte = BarteColors(positive = Color(0xFF4BD66E), negative = Color(0xFFFF8A82))

private val LocalBarteColors = staticCompositionLocalOf { LightBarte }

object Barte {
    val colors: BarteColors
        @Composable get() = LocalBarteColors.current

    /** Minimum size of anything you can tap. */
    val minTap = 48.dp
    val cardRadius = 26.dp

    /** Real payment cards are 85.6 × 54 mm. */
    const val CARD_RATIO = 85.6f / 54f

    /** Forms and lists stay readable on tablets and in landscape. */
    val maxWidth = 640.dp

    /** Green when I get money, red when I owe, quiet when even. */
    @Composable
    fun balance(cents: Long): Color = when {
        cents > 0 -> colors.positive
        cents < 0 -> colors.negative
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/** Amounts keep their width while they change. */
fun TextStyle.amount(weight: FontWeight = FontWeight.SemiBold): TextStyle = copy(fontWeight = weight, fontFeatureSettings = "tnum")

private val FallbackLight = lightColorScheme(primary = Color(0xFF0B57D0), onPrimary = Color.White)
private val FallbackDark = darkColorScheme(primary = Color(0xFFA8C7FA), onPrimary = Color(0xFF062E6F))

@Composable
fun BarteTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> FallbackDark
        else -> FallbackLight
    }
    CompositionLocalProvider(LocalBarteColors provides if (dark) DarkBarte else LightBarte) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** "Remove animations" in the accessibility settings. */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

// Card colors: the same hues as on the iPhone.

private val Red = Color(0xFFFF383C)

private fun Color.mix(other: Color, by: Float) = Color(red + (other.red - red) * by, green + (other.green - green) * by, blue + (other.blue - blue) * by)

private val CardColor.hue: Color
    get() = when (this) {
        CardColor.Blue -> Color(0xFF0088FF)
        CardColor.Indigo -> Color(0xFF6155F5)
        CardColor.Purple -> Color(0xFFCB30E0)
        CardColor.Pink -> Color(0xFFFF2D55)
        CardColor.Red -> Red
        // Leans toward red before darkening, so it stays warm instead of turning brown.
        CardColor.Orange -> Color(0xFFFF8D28).mix(Red, 0.3f)
        CardColor.Green -> Color(0xFF34C759)
        CardColor.Teal -> Color(0xFF00C3D0)
        CardColor.Graphite -> Color(0xFF8E8E93)
    }

/** How much black is mixed in so white text reaches 4.5:1 on the lightest spot of the card (see DesignTest). */
private val CardColor.darkening: Float
    get() = when (this) {
        CardColor.Indigo -> 0.10f
        CardColor.Blue, CardColor.Pink -> 0.20f
        CardColor.Purple, CardColor.Red -> 0.20f
        CardColor.Graphite -> 0.24f
        CardColor.Orange -> 0.34f
        CardColor.Green -> 0.40f
        CardColor.Teal -> 0.42f
    }

/** Flat color for small elements: icons, my chat bubbles, the color picker. */
val CardColor.tint: Color get() = hue.mix(Color.Black, darkening)

/** The dark end of the card's gradient, bottom right. */
val CardColor.shade: Color get() = hue.mix(Color.Black, darkening + 0.18f)

val CardColor.gradient: Brush get() = Brush.linearGradient(listOf(tint, shade), start = Offset.Zero, end = Offset.Infinite)
