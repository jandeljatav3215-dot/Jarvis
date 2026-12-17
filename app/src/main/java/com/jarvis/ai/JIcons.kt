package com.jarvis.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Small hand-drawn vector icons (no extra library, no emoji), drawn in a 24x24 style grid. */

@Composable
fun MicIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val sw = w * 0.09f
    drawRoundRect(color, Offset(w * 0.37f, h * 0.06f), Size(w * 0.26f, h * 0.48f), CornerRadius(w * 0.13f))
    drawArc(color, 0f, 180f, false, Offset(w * 0.22f, h * 0.30f), Size(w * 0.56f, h * 0.46f), style = Stroke(sw, cap = StrokeCap.Round))
    drawLine(color, Offset(w * 0.5f, h * 0.76f), Offset(w * 0.5f, h * 0.92f), sw, StrokeCap.Round)
    drawLine(color, Offset(w * 0.36f, h * 0.92f), Offset(w * 0.64f, h * 0.92f), sw, StrokeCap.Round)
}

@Composable
fun StopIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    drawRoundRect(color, Offset(w * 0.25f, w * 0.25f), Size(w * 0.5f, w * 0.5f), CornerRadius(w * 0.08f))
}

@Composable
fun SendIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val p = Path().apply {
        moveTo(w * 0.12f, w * 0.12f)
        lineTo(w * 0.90f, w * 0.50f)
        lineTo(w * 0.12f, w * 0.88f)
        lineTo(w * 0.27f, w * 0.50f)
        close()
    }
    drawPath(p, color)
}

@Composable
fun SpeakerIcon(color: Color, muted: Boolean = false, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val sw = w * 0.08f
    val body = Path().apply {
        moveTo(w * 0.14f, w * 0.38f)
        lineTo(w * 0.32f, w * 0.38f)
        lineTo(w * 0.52f, w * 0.20f)
        lineTo(w * 0.52f, w * 0.80f)
        lineTo(w * 0.32f, w * 0.62f)
        lineTo(w * 0.14f, w * 0.62f)
        close()
    }
    drawPath(body, color)
    if (muted) {
        drawLine(color, Offset(w * 0.66f, w * 0.38f), Offset(w * 0.88f, w * 0.62f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.88f, w * 0.38f), Offset(w * 0.66f, w * 0.62f), sw, StrokeCap.Round)
    } else {
        drawArc(color, -45f, 90f, false, Offset(w * 0.40f, w * 0.30f), Size(w * 0.36f, w * 0.40f), style = Stroke(sw, cap = StrokeCap.Round))
        drawArc(color, -50f, 100f, false, Offset(w * 0.34f, w * 0.18f), Size(w * 0.56f, w * 0.64f), style = Stroke(sw, cap = StrokeCap.Round))
    }
}

@Composable
fun CameraIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val sw = w * 0.08f
    drawRoundRect(color, Offset(w * 0.10f, w * 0.28f), Size(w * 0.80f, w * 0.56f), CornerRadius(w * 0.10f), style = Stroke(sw, join = StrokeJoin.Round))
    drawRoundRect(color, Offset(w * 0.34f, w * 0.18f), Size(w * 0.32f, w * 0.12f), CornerRadius(w * 0.04f))
    drawCircle(color, w * 0.15f, Offset(w * 0.5f, w * 0.56f), style = Stroke(sw))
}

@Composable
fun ImageIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val sw = w * 0.08f
    drawRoundRect(color, Offset(w * 0.12f, w * 0.16f), Size(w * 0.76f, w * 0.68f), CornerRadius(w * 0.10f), style = Stroke(sw, join = StrokeJoin.Round))
    drawCircle(color, w * 0.07f, Offset(w * 0.34f, w * 0.38f))
    val hill = Path().apply {
        moveTo(w * 0.16f, w * 0.78f)
        lineTo(w * 0.42f, w * 0.52f)
        lineTo(w * 0.58f, w * 0.68f)
        lineTo(w * 0.70f, w * 0.56f)
        lineTo(w * 0.84f, w * 0.78f)
    }
    drawPath(hill, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
fun HistoryIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val sw = w * 0.08f
    drawCircle(color, w * 0.36f, Offset(w * 0.5f, w * 0.5f), style = Stroke(sw))
    drawLine(color, Offset(w * 0.5f, w * 0.5f), Offset(w * 0.5f, w * 0.30f), sw, StrokeCap.Round)
    drawLine(color, Offset(w * 0.5f, w * 0.5f), Offset(w * 0.64f, w * 0.58f), sw, StrokeCap.Round)
}

@Composable
fun BookIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val sw = w * 0.08f
    drawRoundRect(color, Offset(w * 0.14f, w * 0.18f), Size(w * 0.72f, w * 0.64f), CornerRadius(w * 0.06f), style = Stroke(sw, join = StrokeJoin.Round))
    drawLine(color, Offset(w * 0.5f, w * 0.20f), Offset(w * 0.5f, w * 0.80f), sw)
    drawLine(color, Offset(w * 0.24f, w * 0.36f), Offset(w * 0.42f, w * 0.36f), sw * 0.8f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.58f, w * 0.36f), Offset(w * 0.76f, w * 0.36f), sw * 0.8f, StrokeCap.Round)
}

@Composable
fun GearIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val c = Offset(w / 2, w / 2)
    val sw = w * 0.08f
    drawCircle(color, w * 0.20f, c, style = Stroke(sw))
    for (i in 0 until 8) {
        val a = i * PI / 4
        val r1 = w * 0.28f
        val r2 = w * 0.40f
        drawLine(color, Offset(c.x + (r1 * cos(a)).toFloat(), c.y + (r1 * sin(a)).toFloat()),
            Offset(c.x + (r2 * cos(a)).toFloat(), c.y + (r2 * sin(a)).toFloat()), sw * 1.5f, StrokeCap.Round)
    }
}

@Composable
fun CloseIcon(color: Color, size: Dp = 20.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val sw = w * 0.10f
    drawLine(color, Offset(w * 0.25f, w * 0.25f), Offset(w * 0.75f, w * 0.75f), sw, StrokeCap.Round)
    drawLine(color, Offset(w * 0.75f, w * 0.25f), Offset(w * 0.25f, w * 0.75f), sw, StrokeCap.Round)
}

@Composable
fun EditIcon(color: Color, size: Dp = 24.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val sw = w * 0.08f
    val pencil = Path().apply {
        moveTo(w * 0.18f, w * 0.82f)
        lineTo(w * 0.22f, w * 0.62f)
        lineTo(w * 0.64f, w * 0.20f)
        lineTo(w * 0.80f, w * 0.36f)
        lineTo(w * 0.38f, w * 0.78f)
        close()
    }
    drawPath(pencil, color, style = Stroke(sw, join = StrokeJoin.Round))
    drawLine(color, Offset(w * 0.56f, w * 0.28f), Offset(w * 0.72f, w * 0.44f), sw, StrokeCap.Round)
}
