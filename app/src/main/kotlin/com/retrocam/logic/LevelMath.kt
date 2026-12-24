package com.retrocam.logic

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How the phone is turned, from the direction of gravity in the phone's own axes (as Android's sensors report it). */
object LevelMath {
    /** Beyond this tilt the angle is clearly meant, so the level gets out of the way. */
    const val SHOWN_WITHIN = 30f
    private const val ENTER = 0.5f
    private const val LEAVE = 1f
    private const val MIN_UPRIGHT = 0.4f

    /** Clockwise turn in degrees, 0 = upright portrait; null while the phone lies too flat to have a horizon. */
    fun angle(x: Float, y: Float, z: Float): Float? {
        val total = sqrt(x * x + y * y + z * z)
        if (total < 0.01f || hypot(x, y) < MIN_UPRIGHT * total) return null
        return Math.toDegrees(atan2(-x, y).toDouble()).toFloat()
    }

    /** The upright or sideways hold nearest to [angle]. */
    fun hold(angle: Float): Float = (angle / 90f).roundToInt() * 90f

    /** Degrees away from that hold, -45..45. */
    fun tilt(angle: Float): Float = angle - hold(angle)

    /** Straight enough to call level; leaving takes a little more than entering, so a steady hand does not flicker. */
    fun isLevel(angle: Float?, was: Boolean): Boolean = angle != null && abs(tilt(angle)) <= if (was) LEAVE else ENTER
}
