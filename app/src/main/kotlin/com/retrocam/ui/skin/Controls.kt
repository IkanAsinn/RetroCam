package com.retrocam.ui.skin

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retrocam.R

/** Sprites of a key, up and down. [tint] false = the sprite already has its final colour. */
enum class KeyShape(@DrawableRes val up: Int, @DrawableRes val down: Int, val aspect: Float, val tint: Boolean) {
    RECT(R.drawable.key_rect_up, R.drawable.key_rect_down, 300f / 190f, true),
    ROUND_METAL(R.drawable.key_round_metal_up, R.drawable.key_round_metal_down, 1f, false),
    SHUTTER_RED(R.drawable.shutter_red_up, R.drawable.shutter_red_down, 1f, false),
    SHUTTER_CHROME(R.drawable.shutter_chrome_up, R.drawable.shutter_chrome_down, 1f, false),
    SHUTTER_COLOR(R.drawable.shutter_color_up, R.drawable.shutter_color_down, 1f, true),
}

private val CapLight = Color(0xFFEDE9DF)
private val CapDark = Color(0xFF38383B)

/** Caps contrast with the housing: dark keys on a light body, ivory keys on a dark one. */
@Composable
fun capColor(): Color = if (LocalSurface.current.light) CapDark else CapLight

/** What is printed on a cap of [cap]. */
fun capInk(cap: Color): Color = if (cap.luminance() > 0.19f) Color(0xFF222120) else Color(0xFFF2EFE6)

/** The baked cap only: sinks while [pressed]; [content] (the printed icon) moves with it. */
@Composable
fun KeyCap(shape: KeyShape, pressed: Boolean, modifier: Modifier = Modifier, color: Color = CapLight, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Image(
            painterResource(if (pressed) shape.down else shape.up), null, Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
            colorFilter = if (shape.tint) ColorFilter.tint(color, androidx.compose.ui.graphics.BlendMode.Modulate) else null,
        )
        val sink by animateFloatAsState(if (pressed) 1f else 0f, tween(60), label = "sink")
        Box(Modifier.graphicsLayer { translationY = sink * 1.dp.toPx(); val s = 1f - 0.03f * sink; scaleX = s; scaleY = s }, contentAlignment = Alignment.Center, content = content)
    }
}

/** Small lamp: dark glass when off, glowing when on. */
@Composable
fun Led(on: Boolean, modifier: Modifier = Modifier, color: Color = Color(0xFFFF4A2E), size: Dp = 5.dp) {
    val level by animateFloatAsState(if (on) 1f else 0f, tween(120), label = "led")
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2f
        if (level > 0f) {
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.55f * level), Color.Transparent), center, r * 3.4f), r * 3.4f)
        }
        drawCircle(Color.Black.copy(alpha = 0.7f), r * 1.25f)
        drawCircle(Color(0xFF3A1A16), r)
        drawCircle(color.copy(alpha = level), r)
        drawCircle(Color.White.copy(alpha = 0.25f + 0.55f * level), r * 0.35f, center - Offset(r * 0.25f, r * 0.3f))
    }
}

/**
 * Labelled key of the housing: lamp ([active]; null = this key has none), cap with [icon] and the printed [label]. The whole slot (label included) is the
 * touch target. A disabled key stays visible but is dimmed.
 */
@Composable
fun HousingKey(
    label: String,
    description: String,
    active: Boolean?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: KeyShape = KeyShape.RECT,
    capHeight: Dp = 32.dp,
    icon: @Composable (ink: Color) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val cap = capColor()
    Column(
        modifier
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .alpha(if (enabled) 1f else 0.4f)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (active != null) Led(active) else Spacer(Modifier.height(5.dp))
        KeyCap(shape, pressed, Modifier.padding(top = 2.dp).size(capHeight * shape.aspect, capHeight), cap) { icon(if (shape.tint) capInk(cap) else Color(0xFF222120)) }
        EngravedText(label, Modifier.padding(top = 2.dp), size = 8.sp)
    }
}

/** Row of positions in a dark slot; the chosen one is lit. Used for grain, flare, leaks, ratio and formats. */
@Composable
fun Selector(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, accent: Color = Color(0xFFF2B544)) {
    Row(modifier.fillMaxWidth().height(44.dp).padding(vertical = 4.dp).recess(7.dp).padding(3.dp).selectableGroup()) {
        options.forEachIndexed { i, text ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(5.dp))
                    .then(
                        if (on) {
                            Modifier.background(Brush.verticalGradient(listOf(Color(0xFFF8F4E9), Color(0xFFD2CBBB))))
                        } else {
                            Modifier
                        },
                    )
                    .selectable(on, role = Role.RadioButton) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text, maxLines = 1, softWrap = false, fontFamily = Fonts.Barlow, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    color = if (on) Color(0xFF26231F) else Color(0xFFB9B3A6),
                )
                if (on) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).size(12.dp, 2.dp).background(accent, RoundedCornerShape(1.dp)))
            }
        }
    }
}

/** Sliding switch with a ribbed metal knob; purely visual, the row around it is the toggle. */
@Composable
fun SlideSwitch(on: Boolean, modifier: Modifier = Modifier) {
    val x by animateDpAsState(if (on) 24.dp else 0.dp, tween(140), label = "switch")
    Box(modifier.size(54.dp, 28.dp).recess(6.dp), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier.fillMaxSize().padding(4.dp).clip(RoundedCornerShape(4.dp))
                .background(if (on) Color(0xFF3FA45B).copy(alpha = 0.85f) else Color.Transparent),
        )
        Knob(Modifier.offset(x = x).padding(2.dp).size(26.dp, 24.dp))
    }
}

/** Ribbed metal knob of switches and sliders. */
@Composable
fun Knob(modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawBehind {
            val r = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
            drawRoundRect(Color.Black.copy(alpha = 0.5f), Offset(0f, 1.5.dp.toPx()), size, r)
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFF4F5F6), Color(0xFFB2B6BA), Color(0xFF8A8E93))), cornerRadius = r)
            val step = 3.dp.toPx()
            for (i in -2..2) {
                val cx = size.width / 2f + i * step
                drawLine(Color.Black.copy(alpha = 0.45f), Offset(cx, size.height * .24f), Offset(cx, size.height * .76f), 1.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.7f), Offset(cx + 1.dp.toPx(), size.height * .24f), Offset(cx + 1.dp.toPx(), size.height * .76f), 0.6.dp.toPx())
            }
        },
    )
}
