package com.retrocam.ui.skin

import android.graphics.Matrix
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retrocam.R
import com.retrocam.profiles.BodyMaterial
import com.retrocam.profiles.CameraProfile
import com.retrocam.profiles.CardBody
import com.retrocam.profiles.CardSpec
import com.retrocam.profiles.parseHexArgb

object Fonts {
    val Barlow = FontFamily(Font(R.font.barlow_semibold, FontWeight.Normal), Font(R.font.barlow_semibold, FontWeight.SemiBold), Font(R.font.barlow_bold, FontWeight.Bold))
    val Lcd = FontFamily(Font(R.font.share_tech_mono))
    val Osd = FontFamily(Font(R.font.vt323))
}

/** One covering of the housing: a baked neutral texture tinted with [color]. [ink] is what gets printed on it. */
@Immutable
data class SurfaceSkin(val material: BodyMaterial, val color: Color) {
    val light: Boolean get() = color.luminance() > 0.19f
    val ink: Color get() = if (light) Color(0xFF1D1C1A) else Color(0xFFF2EFE6)
}

/** Which shutter the finder shows when a photo is taken. */
enum class ShutterKind { IRIS, CURTAIN, ROTARY, SENSOR, TAPE }

/** What comes out of the camera after a photo. */
enum class PrintKind { INSTANT, FILM, SCREEN }

/** The whole screen dressed as one camera type. */
@Immutable
data class BodySkin(
    val body: CardBody,
    val shell: SurfaceSkin,
    val top: SurfaceSkin,
    val bottom: SurfaceSkin,
    val accent: Color,
    val shutter: ShutterKind,
    val print: PrintKind,
) {
    /** Electronic cameras get a glowing display, film cameras a reflective LCD. */
    val glowingLcd: Boolean get() = body == CardBody.DIGITAL || body == CardBody.PHONE || body == CardBody.CAMCORDER

    companion object {
        private val Chrome = Color(0xFFC4C7CB)
        private val Black = Color(0xFF242427)

        fun of(card: CardSpec): BodySkin {
            val color = Color(parseHexArgb(card.bodyColor))
            val accent = Color(parseHexArgb(card.accentColor))
            val shell = SurfaceSkin(card.material, color)
            val metal = SurfaceSkin(BodyMaterial.BRUSHED, Chrome)
            val darkTop = SurfaceSkin(BodyMaterial.SATIN, lerp(color, Black, 0.72f))
            val (top, bottom) = when (card.body) {
                CardBody.RANGEFINDER -> metal to metal
                CardBody.SLR -> darkTop to darkTop
                CardBody.DISPOSABLE -> shell to SurfaceSkin(card.material, accent)
                CardBody.TOY -> SurfaceSkin(BodyMaterial.SOFT, Black) to shell
                CardBody.FOLDING -> if (card.material == BodyMaterial.WOOD) shell to shell else metal to shell
                CardBody.DIGITAL -> shell to SurfaceSkin(card.material, lerp(color, Color.Black, 0.18f))
                CardBody.CAMCORDER -> shell to SurfaceSkin(BodyMaterial.SOFT, lerp(color, Black, 0.6f))
                CardBody.COMPACT, CardBody.INSTANT, CardBody.MOVIE, CardBody.PHONE -> shell to shell
            }
            return BodySkin(
                body = card.body, shell = shell, top = top, bottom = bottom, accent = accent,
                shutter = when (card.body) {
                    CardBody.RANGEFINDER, CardBody.SLR -> ShutterKind.CURTAIN
                    CardBody.MOVIE -> ShutterKind.ROTARY
                    CardBody.DIGITAL, CardBody.PHONE -> ShutterKind.SENSOR
                    CardBody.CAMCORDER -> ShutterKind.TAPE
                    else -> ShutterKind.IRIS
                },
                print = when (card.body) {
                    CardBody.INSTANT -> PrintKind.INSTANT
                    CardBody.DIGITAL, CardBody.PHONE, CardBody.CAMCORDER -> PrintKind.SCREEN
                    else -> PrintKind.FILM
                },
            )
        }

        /** Before the profiles are loaded, and for screens that belong to no camera. */
        val Default = of(CardSpec(CardBody.SLR, "#26262B", "#E2683A", BodyMaterial.LEATHER))
    }
}

/** The instant look of "Instant Classic" is a folding camera, yet it still ejects an instant print. */
fun skinOf(profile: CameraProfile?): BodySkin {
    if (profile == null) return BodySkin.Default
    val skin = BodySkin.of(profile.card)
    return if (profile.family == com.retrocam.profiles.CameraFamily.INSTANT) skin.copy(print = PrintKind.INSTANT) else skin
}

val LocalSkin = staticCompositionLocalOf { BodySkin.Default }

/** The covering directly under the content; labels take their ink from it. */
val LocalSurface = staticCompositionLocalOf { BodySkin.Default.shell }

/** Textures are baked at a mean brightness of 205, so the tint is lifted by the same amount. */
private const val TEXTURE_MEAN = 205f / 255f

private fun tintOf(color: Color) = ColorFilter.colorMatrix(
    ColorMatrix().apply { setToScale(color.red / TEXTURE_MEAN, color.green / TEXTURE_MEAN, color.blue / TEXTURE_MEAN, 1f) },
)

/** Covers the area with the material of [surface]; one texture tile is 170 dp, like the real grain at arm's length. */
@Composable
fun Modifier.housing(surface: SurfaceSkin): Modifier {
    val tile = ImageBitmap.imageResource(surface.material.texture())
    return drawWithCache { housing(tile, surface.color) }
}

private fun CacheDrawScope.housing(tile: ImageBitmap, color: Color): DrawResult {
    val shader = ImageShader(tile, TileMode.Repeated, TileMode.Repeated)
    val scale = 170.dp.toPx() / tile.width
    shader.setLocalMatrix(Matrix().apply { setScale(scale, scale) })
    val brush = ShaderBrush(shader)
    val filter = tintOf(color)
    return onDrawBehind { drawRect(brush, colorFilter = filter) }
}

/** Room light over the whole body: bright from above, darker towards the edges, so the flat screen reads as one solid object. */
fun Modifier.bodyLight(): Modifier = drawWithCache {
    val vertical = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.14f), 0.12f to Color.Transparent, 0.72f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.30f),
    )
    val w = 14.dp.toPx() / size.width.coerceAtLeast(1f)
    val sides = Brush.horizontalGradient(
        0f to Color.Black.copy(alpha = 0.38f), w to Color.Transparent, 1f - w to Color.Transparent, 1f to Color.Black.copy(alpha = 0.42f),
    )
    onDrawWithContent {
        drawContent()
        drawRect(vertical)
        drawRect(sides)
    }
}

/** A seam between two parts of the housing. */
fun DrawScope.groove(y: Float) {
    val t = 1.dp.toPx()
    drawRect(Color.Black.copy(alpha = 0.55f), Offset(0f, y - t), Size(size.width, t))
    drawRect(Color.White.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, t * 0.7f))
}

/** Cross-head screw sunk into the housing. */
fun DrawScope.screw(centre: Offset, radius: Float, degrees: Float) {
    drawCircle(Color.Black.copy(alpha = 0.55f), radius * 1.22f, centre)
    drawCircle(Color.White.copy(alpha = 0.20f), radius * 1.22f, centre + Offset(0f, radius * 0.12f), style = Stroke(radius * 0.1f))
    drawCircle(
        Brush.linearGradient(listOf(Color(0xFFE8EAEC), Color(0xFF7C8085), Color(0xFFB4B7BB)), centre - Offset(radius, radius), centre + Offset(radius, radius)),
        radius, centre,
    )
    val a = Math.toRadians(degrees.toDouble())
    val d = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat()) * (radius * 0.62f)
    val e = Offset(-d.y, d.x)
    for (v in listOf(d, e)) {
        drawLine(Color.White.copy(alpha = 0.5f), centre - v + Offset(0f, radius * .14f), centre + v + Offset(0f, radius * .14f), radius * 0.26f)
        drawLine(Color(0xFF2A2B2D), centre - v, centre + v, radius * 0.26f)
    }
}

/** A pocket cut into the housing: dark inside, shaded from the top edge, lit lip at the bottom. */
fun Modifier.recess(corner: Dp, fill: Color = Color(0xFF131315)): Modifier = drawWithCache {
    val r = CornerRadius(corner.toPx())
    val inner = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.75f), 0.22f to Color.Transparent, 1f to Color.White.copy(alpha = 0.05f))
    val lip = 1.dp.toPx()
    onDrawBehind {
        drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(0f, lip), size, r)
        drawRoundRect(Color.Black.copy(alpha = 0.6f), Offset(0f, -lip * 0.6f), size, r)
        drawRoundRect(fill, cornerRadius = r)
        drawRoundRect(inner, cornerRadius = r)
    }
}

/** Text pressed into the material: a light edge below dark ink, a dark edge above light ink. */
@Composable
fun EngravedText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 9.sp,
    color: Color = LocalSurface.current.ink,
    weight: FontWeight = FontWeight.Bold,
) {
    val light = color.luminance() > 0.4f
    Text(
        text = text,
        modifier = modifier,
        color = color,
        maxLines = 1,
        softWrap = false,
        style = LocalTextStyle.current.copy(
            fontFamily = Fonts.Barlow, fontWeight = weight, fontSize = size, lineHeight = size, letterSpacing = 0.06f.em(),
            shadow = Shadow(if (light) Color.Black.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.45f), Offset(0f, if (light) -1.5f else 1.5f), 0.5f),
        ),
    )
}

private fun Float.em() = androidx.compose.ui.unit.TextUnit(this, androidx.compose.ui.unit.TextUnitType.Em)

/** A dark leather panel for sheets and full-screen pages. */
val PanelSurface = SurfaceSkin(BodyMaterial.LEATHER, Color(0xFF2A292C))
val ShelfSurface = SurfaceSkin(BodyMaterial.WOOD, Color(0xFF6B4427))

@Composable
fun rememberSkin(profile: CameraProfile?): BodySkin = remember(profile?.id, profile?.card) { skinOf(profile) }

/** Content on a covering of its own, with the right ink. */
@Composable
fun Plate(surface: SurfaceSkin, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.housing(surface)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalSurface provides surface, content = content)
    }
}
