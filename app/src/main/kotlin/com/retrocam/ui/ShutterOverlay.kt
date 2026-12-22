package com.retrocam.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.retrocam.ui.skin.ShutterKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Plays the shutter of the selected camera over the finder. 0 = open, 1 = closed, 2 = open again. */
@Stable
class ShutterAnimation {
    internal val phase = Animatable(0f)

    suspend fun play(kind: ShutterKind) {
        phase.snapTo(0f)
        val (close, hold, open) = when (kind) {
            ShutterKind.IRIS -> Triple(90, 50, 170)
            ShutterKind.CURTAIN -> Triple(80, 60, 110)
            ShutterKind.ROTARY -> Triple(120, 60, 160)
            ShutterKind.SENSOR -> Triple(30, 90, 160)
            ShutterKind.TAPE -> Triple(60, 110, 220)
        }
        phase.animateTo(1f, tween(close, easing = if (kind == ShutterKind.CURTAIN) LinearEasing else FastOutLinearInEasing))
        phase.animateTo(2f, tween(open, delayMillis = hold, easing = if (kind == ShutterKind.CURTAIN) LinearEasing else LinearOutSlowInEasing))
        phase.snapTo(0f)
    }
}

@Composable
fun rememberShutterAnimation(): ShutterAnimation = remember { ShutterAnimation() }

@Composable
fun ShutterOverlay(animation: ShutterAnimation, kind: ShutterKind, modifier: Modifier = Modifier) {
    Canvas(modifier.clipToBounds()) {
        val p = animation.phase.value
        if (p <= 0f) return@Canvas
        val closed = if (p <= 1f) p else 2f - p
        when (kind) {
            ShutterKind.IRIS -> iris(closed)
            ShutterKind.CURTAIN -> curtain(p)
            ShutterKind.ROTARY -> rotary(p)
            ShutterKind.SENSOR -> sensor(closed)
            ShutterKind.TAPE -> tape(p, closed)
        }
    }
}

private const val BLADES = 7
private val BladeDark = Color(0xFF141416)
private val BladeLight = Color(0xFF3B3C40)

/** Overlapping metal leaves that turn while they close, like a leaf shutter seen through the lens. */
private fun DrawScope.iris(closed: Float) {
    val reach = hypot(size.width, size.height)
    val r = reach / 2f * (1f - closed) // apothem of the opening
    val turn = closed * 0.9f
    val step = 2f * PI.toFloat() / BLADES
    for (i in 0 until BLADES) {
        val a = turn + i * step
        val normal = Offset(cos(a), sin(a))
        val along = Offset(-normal.y, normal.x)
        val edge = center + normal * r
        val leaf = Path().apply {
            val p1 = edge - along * reach
            val p2 = edge + along * (r * 0.4817f + 1f) // reaches the next blade's edge: tan(pi / 7)
            val p3 = p2 + normal * reach + along * (reach * 0.4f)
            val p4 = p1 + normal * reach
            moveTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); lineTo(p4.x, p4.y); close()
        }
        drawPath(leaf, Brush.linearGradient(listOf(BladeLight, BladeDark), edge, edge + normal * (reach * 0.35f)))
        drawPath(leaf, Color.White.copy(alpha = 0.13f), style = Stroke(1.dp.toPx()))
    }
}

/** Focal-plane shutter: the first curtain closes the gate sideways, the second one follows it out. */
private fun DrawScope.curtain(p: Float) {
    val w = size.width
    val (left, right) = if (p <= 1f) 0f to w * p else w * (p - 1f) to w
    val area = Size(right - left, size.height)
    drawRect(Color(0xFF1A1A1C), Offset(left, 0f), area)
    var x = left - (left % 9.dp.toPx())
    while (x < right) { // cloth folds
        if (x > left) drawRect(Color.White.copy(alpha = 0.035f), Offset(x, 0f), Size(2.dp.toPx(), size.height))
        x += 9.dp.toPx()
    }
    val lath = 5.dp.toPx()
    val edge = if (p <= 1f) right - lath else left
    drawRect(Brush.horizontalGradient(listOf(Color(0xFF55575B), Color(0xFFB9BCC0), Color(0xFF55575B)), edge, edge + lath), Offset(edge, 0f), Size(lath, size.height))
}

/** Movie camera: the half-disc shutter flickers past three times. */
private fun DrawScope.rotary(p: Float) {
    val turn = (p / 2f * 3f) % 1f
    drawArc(Color.Black.copy(alpha = 0.92f), turn * 360f, 180f, true, Offset(center.x - size.height, center.y - size.height), Size(size.height * 2, size.height * 2))
}

/** Digital: the picture blinks black behind a white frame. */
private fun DrawScope.sensor(closed: Float) {
    drawRect(Color.Black.copy(alpha = 0.85f * closed))
    val inset = 14.dp.toPx()
    drawRect(Color.White.copy(alpha = closed), Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(3.dp.toPx()))
}

/** Tape: tracking bars tear across the picture. */
private fun DrawScope.tape(p: Float, closed: Float) {
    drawRect(Color(0xFF0A1433).copy(alpha = 0.55f * closed))
    var seed = (p * 24f).toInt() * 7919 + 17
    fun next(): Float {
        seed = seed * 1103515245 + 12345
        return ((seed ushr 16) and 0x7fff) / 32767f
    }
    repeat(22) {
        val y = next() * size.height
        val h = (1f + next() * 9f).dp.toPx()
        drawRect(Color.White.copy(alpha = closed * (0.15f + 0.6f * next())), Offset(next() * size.width * 0.5f - size.width * 0.1f, y), Size(size.width * (0.3f + next()), h))
    }
}
