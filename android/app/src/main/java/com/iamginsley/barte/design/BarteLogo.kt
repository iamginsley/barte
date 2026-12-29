package com.iamginsley.barte.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The app icon's geometry on a 1024 × 1024 canvas: a card cut from (560, 302) to (464, 722).
private val LeftHalf = PathParser()
    .parsePathString("M248,302 L560,302 L464,722 L248,722 A56,56 0 0 1 192,666 L192,358 A56,56 0 0 1 248,302 Z").toPath()
private val RightHalf = PathParser()
    .parsePathString("M560,302 L776,302 A56,56 0 0 1 832,358 L832,666 A56,56 0 0 1 776,722 L464,722 Z").toPath()

/** The logo: a card split diagonally into two halves. [split] (0…1) is how far they are apart. */
@Composable
fun BarteLogo(modifier: Modifier = Modifier, size: Dp = 96.dp, split: Float = 1f) {
    val background = Brush.linearGradient(listOf(Color(0xFF0088FF), Color(0xFF6155F5)), Offset.Zero, Offset.Infinite)
    Canvas(modifier.size(size).background(background, RoundedCornerShape(size * 0.225f))) {
        scale(this.size.width / 1024f, pivot = Offset.Zero) {
            translate(-16f * split, -4f * split) { drawPath(LeftHalf, Color.White) }
            translate(16f * split, 4f * split) { drawPath(RightHalf, Color.White.copy(alpha = 0.72f)) }
        }
    }
}
