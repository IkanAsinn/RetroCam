package com.retrocam.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.retrocam.ui.skin.screw

/**
 * The eyepiece: a black moulded frame with four screws round the 3:4 picture. The rounded inner corners, the shadow the
 * frame throws on the glass and the glass reflection are painted over [content], because the preview surface cannot be clipped.
 */
@Composable
fun FinderFrame(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .drawWithCache {
                val r = CornerRadius(18.dp.toPx())
                val fill = Brush.verticalGradient(FrameTones)
                val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.16f)))
                val px = 1.dp.toPx()
                val s = 5.2.dp.toPx()
                onDrawBehind {
                    drawRoundRect(Color.Black.copy(alpha = 0.45f), Offset(0f, 3 * px), size, r)
                    drawRoundRect(Color.Black.copy(alpha = 0.6f), Offset(-px, -px), Size(size.width + 2 * px, size.height + 2 * px), r)
                    drawRoundRect(fill, cornerRadius = r)
                    drawRoundRect(rim, Offset(px, px), Size(size.width - 2 * px, size.height - 2 * px), r, style = Stroke(px))
                    val e = 9.dp.toPx()
                    screw(Offset(size.width / 2f - 62.dp.toPx(), e * .95f), s * .72f, 20f)
                    screw(Offset(size.width / 2f + 62.dp.toPx(), e * .95f), s * .72f, 65f)
                    screw(Offset(size.width / 2f - 62.dp.toPx(), size.height - e * .95f), s * .72f, 110f)
                    screw(Offset(size.width / 2f + 62.dp.toPx(), size.height - e * .95f), s * .72f, 40f)
                }
            }
            .padding(FRAME),
    ) {
        Box(
            Modifier.aspectRatio(3f / 4f).drawWithCache {
                val corner = CornerRadius(11.dp.toPx())
                val mask = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(androidx.compose.ui.geometry.Rect(-1f, -1f, size.width + 1f, size.height + 1f))
                    addRoundRect(RoundRect(0f, 0f, size.width, size.height, corner))
                }
                val d = 12.dp.toPx()
                val frame = Brush.verticalGradient(FrameTones, -FRAME.toPx(), size.height + FRAME.toPx()) // continues the frame outside
                val shadeTop = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent), 0f, d)
                val shadeLeft = Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent), 0f, d * 0.7f)
                val shadeRight = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.32f)), size.width - d * 0.7f, size.width)
                val glass = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.085f), 0.30f to Color.White.copy(alpha = 0.02f), 0.301f to Color.Transparent,
                    start = Offset.Zero, end = Offset(size.width, size.height * 0.75f),
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(shadeTop, size = Size(size.width, d))
                    drawRect(shadeLeft, size = Size(d, size.height))
                    drawRect(shadeRight, Offset(size.width - d, 0f), Size(d, size.height))
                    drawRect(glass)
                    drawPath(mask, frame)
                    drawRoundRect(Color.White.copy(alpha = 0.16f), cornerRadius = corner, style = Stroke(1.dp.toPx()))
                }
            },
        ) { Box(Modifier.fillMaxSize(), content = content) }
    }
}

private val FrameTones = listOf(Color(0xFF3A3A3D), Color(0xFF1C1C1E), Color(0xFF121213))
private val FRAME = 17.dp
