package com.retrocam.profiles

import com.retrocam.filmengine.FrameFormat
import kotlinx.serialization.Serializable

@Serializable
data class CameraProfile(
    val id: String,                 // snake_case, equals file names, e.g. "gold_snap"
    val name: String,               // in-app name, e.g. "Gold Snap" (no trademarks)
    val family: CameraFamily,
    val release: String,            // "1.0"; anything else stays hidden
    val exposureEv: Float = 0f,
    val blackLift: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val grain: GrainSpec,
    val vignette: VignetteSpec,
    val halation: HalationSpec,
    val chromaticAberration: Float = 0f,
    val edgeSoftness: Float = 0f,
    val flash: FlashSpec? = null,          // null = this camera has no flash look (Aqua, Plastic 120)
    val flareStyle: FlareStyleSpec = FlareStyleSpec.NONE,
    val frame: FrameFormat = FrameFormat.FULL,         // default frame; FULL unless the type is square/instant/half
    val dateStampColor: String = "#FF8A1F",     // "#RRGGBB"
    val randomColorShift: Float = 0f,      // 0..0.1, Cross Process / Expired 90s
    val leakBias: Float = 0f,              // 0..1 extra leak probability/strength (Plastic 120, Expired 90s)
    val bloom: Float = 0f,                 // 0..1 lens glow around bright areas
    val dust: Float = 0f,                  // 0..1 specks, hairs, scratches
    val video: VideoSpec? = null,          // analogue / DV tape cameras
    val digital: DigitalSpec? = null,      // early digital cameras
    val lens: Map<LensKind, LensScale> = emptyMap(),
    val monochrome: Boolean = false,       // black-and-white film: grain has no colour
    val card: CardSpec,
)

@Serializable data class GrainSpec(val amount: Float, val size: Float)

@Serializable data class VignetteSpec(val strength: Float, val softness: Float)

/** Pixel sizes are at the 1080 px reference short edge; [scanlines] and [noise] are 0..1. */
@Serializable data class VideoSpec(val chromaBleed: Float, val softness: Float, val scanlines: Float, val noise: Float)

/** [pixel] = size of one sensor pixel at the 1080 px reference short edge; the rest are 0..1. */
@Serializable data class DigitalSpec(val pixel: Float, val sharpen: Float, val chromaNoise: Float, val blocking: Float)

/** [tint] is "#RRGGBB". */
@Serializable data class HalationSpec(val strength: Float, val tint: String)

@Serializable
data class FlashSpec(
    val hotspotSize: Float,
    val falloff: Float,
    val kelvin: Float,
    val strength: Float,
    val gels: List<String> = emptyList(),
    val backgroundDrop: Float = 0.5f,     // optional in JSON: dark far background falls toward black under flash
)

@Serializable
data class LensScale(
    val vignette: Float = 1f,
    val edgeSoftness: Float = 1f,
    val chromaticAberration: Float = 1f,
)

/** [bodyColor] and [accentColor] are "#RRGGBB". */
@Serializable
data class CardSpec(
    val body: CardBody,
    val bodyColor: String,
    val accentColor: String,
    val material: BodyMaterial = BodyMaterial.PEBBLE,
)
