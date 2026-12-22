package com.retrocam.filmengine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * "Film flash": a simulated on-camera flash applied only when the photo is developed (capture path). Pure Kotlin so the
 * model is unit-testable; [RelightMath.apply] is the CPU reference of the shader's relight stage and the constants below
 * are interpolated into the shader source, so both stay in lock-step.
 *
 * Model (linear light, gamma 2.2 like the rest of the pipeline):
 *  1. A small, edge-aware-blurred copy of the frame ([IllumMap]) estimates the AMBIENT illumination per pixel.
 *  2. Reflectance (albedo) = linear colour / illumination (Retinex), clamped.
 *  3. The flash light is a broad inverse-square-like falloff `1 / (1 + (d/R)^2)` centred on the subject
 *     ([FlashSubject]: faces when found, otherwise a gentle spot slightly above the frame centre), times the natural
 *     corner fall-off of a small flash's coverage. No circle edge, no hotspot.
 *     A PROXIMITY map ([IllumMap.near]: faces and the body below them, else centre + ground plane, snapped to image edges)
 *     adds the inverse-square drop between a near subject and a far background, a sheen on near, glossy parts and the
 *     short hard-edged shadow a flash beside the lens throws on whatever is behind the subject.
 *  4. out = ambient * (1 - ambientDrop * (1 - light)) + strength * light * albedo * flashColour
 *     (shadows are filled because the flash term follows reflectance, not the shadowed pixel value).
 *  5. A hue-preserving soft shoulder rolls highlights off so skin and white objects do not clip flat.
 */
data class FaceBox(val cx: Float, val cy: Float, val size: Float) // 0..1 of the frame, y down; size = face height / frame height

/** Where the flash light is centred, in 0..1 UV (y down); [radius] in units of frame height. */
data class FlashSubject(val cx: Float, val cy: Float, val radius: Float, val faceCount: Int) {
    companion object {
        /** No face found: a wide, gentle falloff centred slightly above the frame centre. */
        val DEFAULT = FlashSubject(0.5f, 0.44f, 0.95f, 0)
        private const val FACE_PULL = 0.65f   // how far the light centre moves from the frame centre toward the faces
        private const val MIN_RADIUS = 0.8f
        private const val MAX_RADIUS = 1.25f
        private const val RADIUS_PER_FACE = 2.8f

        fun fromFaces(faces: List<FaceBox>): FlashSubject {
            val usable = faces.filter { it.size > 0f && it.cx in 0f..1f && it.cy in 0f..1f }
            if (usable.isEmpty()) return DEFAULT
            var wsum = 0f
            var fx = 0f
            var fy = 0f
            var biggest = 0f
            for (f in usable) {
                val w = f.size * f.size
                wsum += w
                fx += f.cx * w
                fy += f.cy * w
                biggest = max(biggest, f.size)
            }
            fx /= wsum
            fy /= wsum
            return FlashSubject(
                cx = 0.5f + (fx - 0.5f) * FACE_PULL,
                cy = 0.5f + (fy - 0.5f) * FACE_PULL,
                radius = (biggest * RADIUS_PER_FACE).coerceIn(MIN_RADIUS, MAX_RADIUS),
                faceCount = usable.size,
            )
        }
    }
}

/**
 * Per-profile film-flash look (from the profile's flash spec) plus the per-shot analysis result.
 * [strength] is the BASE flash amount; [ambientLuma] (mean linear luminance of the scene) scales it down for bright scenes.
 */
data class RelightLook(
    val kelvin: Float,
    val gel: Rgb? = null,
    val strength: Float,
    val ambientDrop: Float,      // 0..1: how far ambient light drops where the flash does not reach
    val reach: Float = 1f,       // multiplier of the subject radius: < 1 = punchier falloff
    val subject: FlashSubject = FlashSubject.DEFAULT,
    val ambientLuma: Float = 0.1f,
    val depth: Float = 0.8f,     // 0..1: how strongly the estimated distance dims the flash on the background
    val shadow: Float = 0.55f,   // 0..1: density of the cast shadow beside the subject
)

/**
 * Small ambient-illumination map: linear RGB floats, [width] x [height], row 0 = image top.
 * [near] is the estimated proximity per cell (1 = at the subject, 0 = far background); null = everything at the subject.
 */
class IllumMap(val width: Int, val height: Int, val linear: FloatArray, val near: FloatArray? = null) {
    init {
        require(linear.size == width * height * 3)
        require(near == null || near.size == width * height)
    }

    /** Mean linear luminance. */
    val meanLuma: Float
        get() {
            var s = 0.0
            for (i in 0 until width * height) {
                s += FilmMath.luma(linear[i * 3], linear[i * 3 + 1], linear[i * 3 + 2])
            }
            return (s / (width * height)).toFloat()
        }

    /** RGBA8 bytes for the GL texture: gamma-encoded RGB plus proximity in alpha, row 0 first. */
    fun toRgbaBytes(): ByteArray {
        val rgb = toGammaBytes()
        val out = ByteArray(width * height * 4)
        for (i in 0 until width * height) {
            out[i * 4] = rgb[i * 3]
            out[i * 4 + 1] = rgb[i * 3 + 1]
            out[i * 4 + 2] = rgb[i * 3 + 2]
            out[i * 4 + 3] = ((near?.get(i) ?: 1f).coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
        }
        return out
    }

    /** RGB8 bytes (gamma encoded), row 0 first. */
    fun toGammaBytes(): ByteArray {
        val out = ByteArray(linear.size)
        for (i in linear.indices) {
            out[i] = (linear[i].coerceIn(0f, 1f).pow(1f / FilmMath.GAMMA) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return out
    }
}

object IllumMapper {
    const val LONG_SIDE = 96
    private const val SPATIAL_SIGMA = 0.12f   // of the long side
    private const val RANGE_SIGMA = 0.8f      // in ln(luminance) units: stronger edges are not blurred across
    private const val STEP = 2

    /**
     * [argb] w*h pixels (sRGB). Returns a map of [longSide] px on the long edge: box downscale in linear light, then an
     * edge-aware blur. [mean] is the mean linear luminance of the unblurred downscale.
     */
    fun fromArgb(argb: IntArray, w: Int, h: Int, longSide: Int = LONG_SIDE, faces: List<FaceBox> = emptyList()): IllumMap {
        require(w > 0 && h > 0 && argb.size >= w * h)
        val k = min(1f, longSide.toFloat() / max(w, h))
        val dw = max(1, (w * k).toInt())
        val dh = max(1, (h * k).toInt())
        val small = FloatArray(dw * dh * 3)
        for (y in 0 until dh) {
            val y0 = y * h / dh
            val y1 = max(y0 + 1, (y + 1) * h / dh)
            for (x in 0 until dw) {
                val x0 = x * w / dw
                val x1 = max(x0 + 1, (x + 1) * w / dw)
                var r = 0f
                var g = 0f
                var b = 0f
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    val p = argb[yy * w + xx]
                    r += LIN[(p shr 16) and 0xFF]
                    g += LIN[(p shr 8) and 0xFF]
                    b += LIN[p and 0xFF]
                }
                val n = ((y1 - y0) * (x1 - x0)).toFloat()
                val o = (y * dw + x) * 3
                small[o] = r / n
                small[o + 1] = g / n
                small[o + 2] = b / n
            }
        }
        return IllumMap(dw, dh, bilateral(small, dw, dh), ProximityMapper.estimate(small, dw, dh, faces))
    }

    private val LIN = FloatArray(256) { (it / 255f).pow(FilmMath.GAMMA) }

    private fun bilateral(src: FloatArray, w: Int, h: Int): FloatArray {
        val sigma = max(1f, SPATIAL_SIGMA * max(w, h))
        val rad = (2f * sigma).toInt()
        val logL = FloatArray(w * h) { ln(max(FilmMath.luma(src[it * 3], src[it * 3 + 1], src[it * 3 + 2]), 0.004f)) }
        val inv2s = 1f / (2f * sigma * sigma)
        val inv2r = 1f / (2f * RANGE_SIGMA * RANGE_SIGMA)
        val out = FloatArray(src.size)
        for (y in 0 until h) for (x in 0 until w) {
            val c = logL[y * w + x]
            var ws = 0f
            var r = 0f
            var g = 0f
            var b = 0f
            var yy = max(0, y - rad)
            while (yy <= min(h - 1, y + rad)) {
                var xx = max(0, x - rad)
                while (xx <= min(w - 1, x + rad)) {
                    val dx = (xx - x).toFloat()
                    val dy = (yy - y).toFloat()
                    val dl = logL[yy * w + xx] - c
                    val wt = exp(-(dx * dx + dy * dy) * inv2s - dl * dl * inv2r)
                    val o = (yy * w + xx) * 3
                    ws += wt
                    r += src[o] * wt
                    g += src[o + 1] * wt
                    b += src[o + 2] * wt
                    xx += STEP
                }
                yy += STEP
            }
            val o = (y * w + x) * 3
            out[o] = r / ws
            out[o + 1] = g / ws
            out[o + 2] = b / ws
        }
        return out
    }
}

/**
 * Guesses how near each part of the frame is, from a single photo. People come first: a face and the body under it are
 * near, everything else far. Without a face, the middle of the frame and the ground at the bottom are near, and bright
 * areas at the top (sky, windows, lamps) are far. The rough guess is then snapped to the picture's own edges so the flash
 * light stops at the subject's outline instead of fading out in a circle.
 */
object ProximityMapper {
    private const val PASSES = 2
    private const val SPATIAL_SIGMA = 0.11f
    private const val RANGE_SIGMA = 0.13f
    private const val GUIDE_MEAN = 0.45f
    private const val NO_FACE_FLOOR = 0.4f // without a face the depth is a guess, so nothing falls fully into the dark
    private const val STEP = 2

    fun estimate(linear: FloatArray, w: Int, h: Int, faces: List<FaceBox> = emptyList()): FloatArray {
        val guide = FloatArray(w * h * 3) { max(linear[it], 0f).pow(1f / FilmMath.GAMMA) }
        // A dim room has weak edges: normalise so they still separate the subject from the wall.
        val gain = (GUIDE_MEAN / max(guide.average().toFloat(), 0.02f)).coerceIn(1f, 4f)
        for (i in guide.indices) guide[i] *= gain
        val aspect = w.toFloat() / h
        val usable = faces.filter { it.size > 0f && it.cx in 0f..1f && it.cy in 0f..1f }
        var p = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            p[i] = prior((x + 0.5f) / w, (y + 0.5f) / h, aspect, usable, FilmMath.luma(guide[i * 3], guide[i * 3 + 1], guide[i * 3 + 2]))
        }
        repeat(PASSES) { p = snapToEdges(p, guide, w, h) }
        // The face itself is certain: hair, glasses or shadows on it must not look like a hole in the distance.
        for (f in usable) for (y in 0 until h) for (x in 0 until w) {
            val dx = ((x + 0.5f) / w - f.cx) * aspect / (0.42f * f.size)
            val dy = ((y + 0.5f) / h - f.cy) / (0.52f * f.size)
            val i = y * w + x
            p[i] = max(p[i], 1f - smooth(0.7f, 1f, sqrt(dx * dx + dy * dy)))
        }
        for (i in p.indices) p[i] = smooth(0.12f, 0.78f, p[i]).let { if (usable.isEmpty()) NO_FACE_FLOOR + (1f - NO_FACE_FLOOR) * it else it }
        return soften(p, w, h)
    }

    /** One 3x3 binomial blur: the map is small, its pixels must not show as steps in the cast shadow. */
    private fun soften(p: FloatArray, w: Int, h: Int): FloatArray = FloatArray(p.size) { i ->
        val x = i % w
        val y = i / w
        var acc = 0f
        for (dy in -1..1) for (dx in -1..1) {
            val k = (2 - abs(dx)) * (2 - abs(dy))
            acc += k * p[(y + dy).coerceIn(0, h - 1) * w + (x + dx).coerceIn(0, w - 1)]
        }
        acc / 16f
    }

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun prior(u: Float, v: Float, aspect: Float, faces: List<FaceBox>, luma: Float): Float {
        val ground = 0.55f * smooth(0.6f, 1f, v)
        if (faces.isEmpty()) {
            val dx = (u - 0.5f) * aspect / (0.34f * max(1f, aspect))
            val dy = (v - 0.52f) / 0.36f
            val centre = exp(-(dx * dx + dy * dy) * 0.8f)
            val sky = smooth(0.55f, 0.9f, luma) * smooth(0.45f, 0.1f, v)
            return max(centre, ground) * (1f - 0.7f * sky)
        }
        var best = 0.3f * ground
        for (f in faces) {
            val s = f.size
            val dx = (u - f.cx) * aspect
            val dy = v - f.cy
            // Head (hair included): a little larger than the detected face.
            val head = sqrt((dx / (0.62f * s)) * (dx / (0.62f * s)) + (dy / (0.85f * s)) * (dy / (0.85f * s)))
            var near = 1f - smooth(0.85f, 1.45f, head)
            // Shoulders and body widen below the chin down to the frame edge.
            val below = dy - 0.45f * s
            if (below > 0f) {
                val half = s * (0.36f + 1.14f * smooth(0.2f * s, 0.95f * s, below))
                near = max(near, 1f - smooth(0.85f, 1.35f, abs(dx) / half))
            }
            best = max(best, near)
        }
        return best
    }

    /** Joint bilateral filter of [p] guided by the (gamma-encoded) picture. */
    private fun snapToEdges(p: FloatArray, guide: FloatArray, w: Int, h: Int): FloatArray {
        val sigma = max(1f, SPATIAL_SIGMA * max(w, h))
        val rad = (1.8f * sigma).toInt()
        val inv2s = 1f / (2f * sigma * sigma)
        val inv2r = 1f / (2f * RANGE_SIGMA * RANGE_SIGMA)
        val out = FloatArray(p.size)
        for (y in 0 until h) for (x in 0 until w) {
            val c = (y * w + x) * 3
            var ws = 0f
            var acc = 0f
            var yy = max(0, y - rad)
            while (yy <= min(h - 1, y + rad)) {
                var xx = max(0, x - rad)
                while (xx <= min(w - 1, x + rad)) {
                    val o = (yy * w + xx) * 3
                    val dr = guide[o] - guide[c]
                    val dg = guide[o + 1] - guide[c + 1]
                    val db = guide[o + 2] - guide[c + 2]
                    val dx = (xx - x).toFloat()
                    val dy = (yy - y).toFloat()
                    val wt = exp(-(dx * dx + dy * dy) * inv2s - (dr * dr + dg * dg + db * db) * inv2r)
                    ws += wt
                    acc += p[yy * w + xx] * wt
                    xx += STEP
                }
                yy += STEP
            }
            out[y * w + x] = if (ws > 1e-6f) acc / ws else p[y * w + x]
        }
        return out
    }
}

object RelightMath {
    // ---- tuning (shared with the shader) ----
    const val ILLUM_FLOOR = 0.05f      // illumination below this counts as this (no divide-by-zero, no night-time blow-up)
    const val CHROMA_KEEP = 1.0f      // 1 = per-channel illumination (full ambient white-balance pull), 0 = luminance only
    const val ALBEDO_MAX = 1.7f
    const val COVER_DROP = 0.3f        // corner fall-off of the small flash's coverage
    const val SHOULDER_KNEE = 0.5f    // highlight roll-off starts here (linear)
    const val ROLL_DESAT = 0.4f        // rolled-off highlights lose this much saturation
    const val NO_FACE_GAIN = 1.4f      // nothing to protect from clipping, so the flash may be as strong as a real one
    const val MIN_RADIUS = 0.25f
    const val DEPTH_RATIO = 2.4f       // the far background sits this many subject distances further away
    const val SHEEN = 0.55f            // direct reflection on near, glossy parts (skin, eyes, foil)
    const val SHADOW_X = 0.022f        // offset of the cast shadow, in frame heights: the flash sits left of and above the lens
    const val SHADOW_Y = 0.012f
    // adaptation to scene brightness: mean linear luminance LO or darker = full flash, HI or brighter = gentle fill
    const val ADAPT_LO = 0.02f
    const val ADAPT_HI = 0.30f
    const val ADAPT_BRIGHT_STRENGTH = 0.3f
    const val ADAPT_BRIGHT_DROP = 0.35f

    private fun clamp01(x: Float) = min(1f, max(0f, x))

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = clamp01((x - e0) / (e1 - e0))
        return t * t * (3f - 2f * t)
    }

    /** 1 for dark scenes down to [ADAPT_BRIGHT_STRENGTH] for bright ones. */
    fun strengthAdapt(meanLuma: Float): Float =
        1f + (ADAPT_BRIGHT_STRENGTH - 1f) * smoothstep(ADAPT_LO, ADAPT_HI, if (meanLuma.isNaN()) 0.1f else meanLuma)

    fun dropAdapt(meanLuma: Float): Float =
        1f + (ADAPT_BRIGHT_DROP - 1f) * smoothstep(ADAPT_LO, ADAPT_HI, if (meanLuma.isNaN()) 0.1f else meanLuma)

    /** Effective flash amount for the shader (0 = skipped). */
    fun effectiveStrength(look: RelightLook): Float =
        max(0f, look.strength) * strengthAdapt(look.ambientLuma) * (if (look.subject.faceCount == 0) NO_FACE_GAIN else 1f)

    fun effectiveDrop(look: RelightLook): Float = clamp01(look.ambientDrop) * dropAdapt(look.ambientLuma)

    /** Light reaching a point at normalised distance [d] (distance / radius) from the subject: 1 at the subject, 0.25 at d = 1 (inverse-square-like: (1/(1+d^2))^2). */
    fun falloff(d: Float): Float { val q = 1f / (1f + d * d); return q * q }

    /** Inverse-square loss of the flash at proximity [near] (1 = subject distance: no loss); [depth] 0..1 blends it in. */
    fun depthFalloff(near: Float, depth: Float): Float {
        val dist = 1f + DEPTH_RATIO * (1f - clamp01(near))
        return 1f + (1f / (dist * dist) - 1f) * clamp01(depth)
    }

    /** Natural coverage of a small flash: 1 over most of the frame, dropping toward the corners ([r] 0 centre .. 1 corner). */
    fun coverage(r: Float): Float = 1f - COVER_DROP * smoothstep(0.55f, 1.1f, r)

    /** Total light at output position ([u], [v]) of an image with [aspect] = w/h, 0..1. */
    fun light(look: RelightLook, u: Float, v: Float, aspect: Float): Float {
        val s = look.subject
        val dx = (u - s.cx) * aspect
        val dy = v - s.cy
        val rad = max(MIN_RADIUS, s.radius * look.reach)
        val d = sqrt(dx * dx + dy * dy) / rad
        return falloff(d) * coverage(FilmMath.radius(u, v, aspect))
    }

    /** Hue-preserving soft shoulder on the brightest channel. */
    fun shoulder(r: Float, g: Float, b: Float): FloatArray {
        val m = max(r, max(g, b))
        if (m <= SHOULDER_KNEE) return floatArrayOf(r, g, b)
        val span = 1f - SHOULDER_KNEE
        val m2 = SHOULDER_KNEE + span * (1f - exp(-(m - SHOULDER_KNEE) / span))
        val k = m2 / m
        val y = FilmMath.luma(r * k, g * k, b * k)
        val d = ROLL_DESAT * smoothstep(SHOULDER_KNEE, 1.5f, m)
        return floatArrayOf(
            r * k + (y - r * k) * d,
            g * k + (y - g * k) * d,
            b * k + (y - b * k) * d,
        )
    }

    /**
     * CPU reference of the shader's relight stage for one pixel. [r],[g],[b] are the sRGB-ish input, [illum] the LINEAR ambient
     * illumination at that pixel (for a flat colour it is the colour itself), [u],[v] the output position.
     * Returns sRGB-ish 0..1. Strength 0 returns the input unchanged.
     */
    fun apply(r: Float, g: Float, b: Float, illum: FloatArray, look: RelightLook, u: Float, v: Float, aspect: Float, near: Float = 1f): Rgb {
        val strength = effectiveStrength(look)
        if (strength <= 0f) return Rgb(r, g, b)
        val drop = effectiveDrop(look)
        val lin = floatArrayOf(max(r, 0f).pow(FilmMath.GAMMA), max(g, 0f).pow(FilmMath.GAMMA), max(b, 0f).pow(FilmMath.GAMMA))
        val il = FilmMath.luma(illum[0], illum[1], illum[2])
        val tint = FilmMath.relightTint(look)
        val light = light(look, u, v, aspect) * depthFalloff(near, look.depth)
        val o = FloatArray(3)
        for (c in 0..2) {
            val ill = max(il + (illum[c] - il) * CHROMA_KEEP, ILLUM_FLOOR)
            val alb = min(lin[c] / ill, ALBEDO_MAX)
            o[c] = lin[c] * (1f - drop * (1f - light)) + alb * tint[c] * (strength * light)
        }
        // Sheen: parts clearly brighter than their surroundings reflect the flash itself (no cast shadow on the CPU reference).
        val rel = FilmMath.luma(lin[0], lin[1], lin[2]) / max(il, ILLUM_FLOOR)
        val sheen = SHEEN * smoothstep(1.15f, 1.9f, rel) * clamp01(near) * strength * light
        for (c in 0..2) o[c] += tint[c] * sheen
        val s = shoulder(o[0], o[1], o[2])
        val inv = 1f / FilmMath.GAMMA
        return Rgb(clamp01(max(s[0], 0f).pow(inv)), clamp01(max(s[1], 0f).pow(inv)), clamp01(max(s[2], 0f).pow(inv)))
    }
}
