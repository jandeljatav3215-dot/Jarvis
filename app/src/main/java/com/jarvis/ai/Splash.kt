package com.jarvis.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Start-up animation: the core ignites, rings expand, HUD arcs spin, name fades in. Tap to skip. */
@Composable
fun Splash(onDone: () -> Unit) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        p.animateTo(1f, tween(2800, easing = LinearEasing))
        onDone()
    }
    val v = p.value
    val textAlpha = ((v - 0.25f) / 0.25f).coerceIn(0f, 1f)
    val rootAlpha = (1f - (v - 0.88f) / 0.12f).coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize().alpha(rootAlpha).background(Bg).clickable { onDone() }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2 - size.height * 0.05f)
            val m = size.minDimension
            val grow = FastOutSlowInEasing.transform((v * 1.6f).coerceAtMost(1f))
            val r = m * 0.17f * grow
            drawCircle(Brush.radialGradient(listOf(Cyan.copy(alpha = 0.35f * grow), Color.Transparent), c, r * 3.2f + 1f), r * 3.2f + 1f, c)
            for (i in 0..2) {
                val q = (v * 1.3f + i * 0.33f) % 1f
                drawCircle(Cyan.copy(alpha = (1f - q) * 0.45f * grow), r * (1.2f + q * 2.6f) + 1f, c, style = Stroke(width = 2f))
            }
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFFC9F4FF), Color(0xFF33C6FF), Color(0xFF0A5AA0), Color(0xFF04203D)),
                    Offset(c.x - r * 0.30f, c.y - r * 0.35f), r * 1.6f + 1f
                ), r + 0.5f, c
            )
            rotate(degrees = v * 540f, pivot = c) {
                drawArc(Cyan, 0f, 70f, false, Offset(c.x - r * 1.5f, c.y - r * 1.5f), Size(r * 3f, r * 3f), style = Stroke(width = 3f, cap = StrokeCap.Round))
                drawArc(Cyan, 180f, 70f, false, Offset(c.x - r * 1.5f, c.y - r * 1.5f), Size(r * 3f, r * 3f), style = Stroke(width = 3f, cap = StrokeCap.Round))
            }
            rotate(degrees = -v * 360f, pivot = c) {
                drawArc(CyanSoft, 40f, 50f, false, Offset(c.x - r * 1.9f, c.y - r * 1.9f), Size(r * 3.8f, r * 3.8f), style = Stroke(width = 2f, cap = StrokeCap.Round))
                drawArc(CyanSoft, 220f, 50f, false, Offset(c.x - r * 1.9f, c.y - r * 1.9f), Size(r * 3.8f, r * 3.8f), style = Stroke(width = 2f, cap = StrokeCap.Round))
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp).alpha(textAlpha),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("J.A.R.V.I.S", color = Cyan, fontSize = 28.sp, letterSpacing = 8.sp)
            Spacer(Modifier.height(6.dp))
            Text("सिस्टम ऑनलाइन हो रहा है…", color = CyanSoft, fontSize = 13.sp)
            Spacer(Modifier.height(14.dp))
            Box(Modifier.width(170.dp).height(2.dp).background(Panel)) {
                Box(Modifier.fillMaxWidth(v).fillMaxHeight().background(Cyan))
            }
        }
    }
}
