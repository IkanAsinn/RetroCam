package com.retrocam.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.retrocam.PrintJob
import com.retrocam.R
import com.retrocam.filmengine.FrameFormat
import com.retrocam.logic.PrintGeometry
import com.retrocam.ui.skin.PrintKind
import com.retrocam.ui.skin.rememberSkin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * The photo leaves the camera: paper slides up out of the slot below the finder ([slot], in root pixels), the picture
 * develops on it as soon as the film pipeline delivers it, then the print drops into the tray ([tray]). It never blocks
 * the shutter: a new [job] simply replaces the old print, and only a finished print lying still takes a tap ([onOpen]).
 */
@Composable
fun PrintOverlay(job: PrintJob, slot: Rect, tray: Rect, aspect: Float, onOpen: () -> Unit, onDone: () -> Unit) {
    if (slot.width <= 0f) return
    key(job.id) { Print(job, slot, tray, aspect, onOpen, onDone) }
}

@Composable
private fun Print(job: PrintJob, slot: Rect, tray: Rect, plannedAspect: Float, onOpen: () -> Unit, onDone: () -> Unit) {
    val kind = rememberSkin(job.profile).print
    val eject = remember { Animatable(0f) }
    val develop = remember { Animatable(0f) }
    val fly = remember { Animatable(0f) }
    val atRest by remember { derivedStateOf { eject.value == 1f && fly.value == 0f } }
    val current by rememberUpdatedState(job)
    val done by rememberUpdatedState(onDone)

    LaunchedEffect(Unit) {
        delay(if (kind == PrintKind.SCREEN) 60 else 220) // let the shutter open first
        when (kind) {
            PrintKind.INSTANT -> eject.animateTo(1f, tween(1500, easing = LinearEasing)) // steady rollers; stops with the motor of print_eject.ogg
            PrintKind.FILM -> eject.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
            PrintKind.SCREEN -> eject.animateTo(1f, tween(160))
        }
        val ready = withTimeoutOrNull(DEVELOP_TIMEOUT_MS) { snapshotFlow { current.picture }.first { it != null } } != null
        if (ready) {
            develop.animateTo(1f, tween(when (kind) { PrintKind.INSTANT -> 2300; PrintKind.FILM -> 1100; PrintKind.SCREEN -> 120 }, easing = LinearEasing))
            delay(if (kind == PrintKind.INSTANT) 900 else 800)
        }
        fly.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        done()
    }

    val aspect = job.picture?.let { it.width.toFloat() / it.height } ?: plannedAspect
    val geometry = remember(aspect, kind, job.profile.frame, slot.width) {
        PrintGeometry.card(aspect, slot.width * 0.50f, kind == PrintKind.INSTANT, job.profile.frame == FrameFormat.INSTANT_MINI, kind == PrintKind.SCREEN)
    }
    // The paper stands the way the phone was held, so a landscape photo leaves sideways and reads upright to the photographer.
    val sideways = !job.portrait
    val standH = if (sideways) geometry.width else geometry.height
    val density = LocalDensity.current
    val label = stringResource(R.string.cd_print)
    val developing = stringResource(R.string.print_developing)
    val margin = with(density) { 14.dp.toPx() }

    Box(
        Modifier.fillMaxSize().drawWithContent {
            // While the paper is still in the slot everything below the slot is inside the camera.
            if (fly.value == 0f && kind != PrintKind.SCREEN && eject.value < 1f) {
                clipRect(bottom = slot.bottom) { this@drawWithContent.drawContent() }
            } else {
                drawContent()
            }
        },
    ) {
        val cx = slot.center.x
        val rest = slot.bottom - margin - standH / 2f
        Box(
            Modifier
                .graphicsLayer {
                    val e = eject.value
                    val f = fly.value
                    val startY = if (kind == PrintKind.SCREEN) rest else slot.bottom + standH / 2f
                    val y = startY + (rest - startY) * e
                    val lift = kotlin.math.sin(f * Math.PI.toFloat()) * size.height * 0.10f
                    translationX = cx + (tray.center.x - cx) * f - size.width / 2f
                    translationY = y + (tray.center.y - y) * f - lift - size.height / 2f
                    val target = if (tray.width > 0f) tray.width / maxOf(size.width, size.height) else 0.3f
                    val s = 1f + (target - 1f) * f
                    scaleX = s
                    scaleY = s
                    rotationZ = job.degrees + (if (kind == PrintKind.SCREEN) 0f else 2.2f * e) * (1f - f) - 4f * f
                    alpha = if (kind == PrintKind.SCREEN) e else 1f
                    shadowElevation = if (kind == PrintKind.SCREEN) 0f else 10.dp.toPx() * e
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(3.dp)
                }
                .size(with(density) { geometry.width.toDp() }, with(density) { geometry.height.toDp() })
                // No clickable at all while the paper is inside the camera or flying: it would sit invisibly over the keys.
                // Nor before the picture is there: opening the gallery releases the camera, which would abort the capture.
                .then(
                    if (atRest && job.picture != null) {
                        Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onOpen)
                    } else {
                        Modifier
                    },
                )
                .semantics {
                    contentDescription = label
                    if (job.picture == null) stateDescription = developing
                },
        ) {
            Canvas(Modifier.fillMaxSize()) { print(geometry, job.picture, develop.value, kind) }
        }
    }
}

private val Paper = Color(0xFFF7F5EF)

private fun DrawScope.print(g: PrintGeometry, picture: ImageBitmap?, t: Float, kind: PrintKind) {
    if (kind != PrintKind.SCREEN) {
        drawRoundRect(Paper, cornerRadius = CornerRadius(3.dp.toPx()))
        drawRoundRect(
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.5f), Color.Transparent, Color.Black.copy(alpha = 0.07f))),
            cornerRadius = CornerRadius(3.dp.toPx()),
        )
    }
    val topLeft = Offset(g.left, g.top)
    val area = Size(g.pictureWidth, g.pictureHeight)
    drawRect(blank(kind), topLeft, area)
    if (picture != null && t > 0f) {
        drawImage(
            picture, IntOffset.Zero, IntSize(picture.width, picture.height),
            IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()), IntSize(area.width.roundToInt(), area.height.roundToInt()),
            alpha = if (kind == PrintKind.SCREEN) 1f else (t * 2.2f).coerceAtMost(1f),
            colorFilter = developed(kind, t),
        )
    }
    if (kind == PrintKind.SCREEN) {
        drawRect(Color.White, topLeft, area, style = Stroke(2.dp.toPx()))
    } else {
        // Gloss of the print and the edge of the picture window.
        drawRect(
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.20f), 0.35f to Color.White.copy(alpha = 0.04f), 0.36f to Color.Transparent,
                start = topLeft, end = topLeft + Offset(area.width, area.height),
            ),
            topLeft, area,
        )
        drawRect(Color.Black.copy(alpha = 0.22f), topLeft, area, style = Stroke(0.7.dp.toPx()))
    }
}

/** The undeveloped picture area. */
private fun blank(kind: PrintKind) = when (kind) {
    PrintKind.INSTANT -> Color(0xFF55615B) // opacifier still covers the dyes
    PrintKind.FILM -> Color(0xFF3B1E12)    // unexposed film base
    PrintKind.SCREEN -> Color(0xFF05070A)
}

/**
 * Instant: a flat, cold ghost that gains contrast first and colour last, as the dyes migrate. Film: the orange negative
 * turns over into the positive. Screen: no change.
 */
private fun developed(kind: PrintKind, t: Float): ColorFilter? = when {
    t >= 1f || kind == PrintKind.SCREEN -> null
    kind == PrintKind.INSTANT -> {
        val m = ColorMatrix().apply { setToSaturation(t * t) }
        val c = 0.30f + 0.70f * t
        val lift = (1f - t) * 92f
        ColorFilter.colorMatrix(ColorMatrix(FloatArray(20) { i -> m.values[i] * (if (i % 5 < 3 && i < 15) c else 1f) }).apply {
            values[4] = lift * 0.92f; values[9] = lift * 1.05f; values[14] = lift
        })
    }
    else -> {
        val base = lerp(Color(0xFFE88A4A), Color.White, t)
        val k = 2f * t - 1f // -1 negative .. +1 positive
        val o = (1f - t) * 255f
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    k * base.red, 0f, 0f, 0f, o * base.red,
                    0f, k * base.green, 0f, 0f, o * base.green,
                    0f, 0f, k * base.blue, 0f, o * base.blue,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
    }
}

private const val DEVELOP_TIMEOUT_MS = 15_000L
