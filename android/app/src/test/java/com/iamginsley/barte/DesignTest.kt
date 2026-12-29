package com.iamginsley.barte

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.design.DarkBarte
import com.iamginsley.barte.design.LightBarte
import com.iamginsley.barte.design.SHEEN
import com.iamginsley.barte.design.shade
import com.iamginsley.barte.design.tint
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text stays readable: at least 4.5:1 on every card color and for balances. */
class DesignTest {
    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun check(what: String, text: Color, background: Color) {
        val value = contrast(text, background)
        assertTrue("$what: $value", value >= 4.5f)
    }

    @Test fun whiteTextOnCards() {
        for (color in CardColor.entries) {
            check("$color", Color.White, color.tint)
            // The sheen starts halfway along the gradient; its lightest spot is there.
            val middle = Color((color.tint.red + color.shade.red) / 2, (color.tint.green + color.shade.green) / 2, (color.tint.blue + color.shade.blue) / 2)
            check("$color sheen", Color.White, Color.White.copy(alpha = SHEEN).compositeOver(middle))
        }
    }

    /** On the darkest light and the lightest dark surface Material uses for sections. */
    @Test fun balances() {
        for (color in listOf(LightBarte.positive, LightBarte.negative)) check("light $color", color, Color(0xFFE6E8EE))
        for (color in listOf(DarkBarte.positive, DarkBarte.negative)) check("dark $color", color, Color(0xFF36343B))
    }
}
