package com.retrocam

import com.retrocam.logic.LevelMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class LevelMathTest {
    private val g = 9.81f

    /** Gravity as the phone feels it when turned [deg] clockwise. */
    private fun turned(deg: Double, z: Float = 0f): Float? {
        val r = Math.toRadians(deg)
        return LevelMath.angle((-sin(r) * g).toFloat(), (cos(r) * g).toFloat(), z)
    }

    @Test fun angleFollowsTheClockwiseTurn() {
        for (d in listOf(0.0, 3.0, -7.0, 90.0, -90.0, 175.0)) assertEquals(d.toFloat(), turned(d)!!, 0.01f)
    }

    @Test fun leaningBackDoesNotChangeTheAngle() = assertEquals(5f, turned(5.0, z = 9f)!!, 0.01f)

    @Test fun flatPhoneHasNoHorizon() {
        assertNull(LevelMath.angle(0.3f, 0.2f, g))
        assertNull(LevelMath.angle(0f, 0f, 0f))
    }

    @Test fun tiltIsMeasuredFromTheNearestHold() {
        assertEquals(-4f, LevelMath.tilt(86f), 0.001f)
        assertEquals(90f, LevelMath.hold(86f), 0f)
        assertEquals(3f, LevelMath.tilt(-87f), 0.001f)
        assertEquals(-2f, LevelMath.tilt(178f), 0.001f)
    }

    @Test fun levelNeedsMoreToLeaveThanToEnter() {
        assertFalse(LevelMath.isLevel(0.8f, was = false))
        assertTrue(LevelMath.isLevel(0.8f, was = true))
        assertTrue(LevelMath.isLevel(90.3f, was = false))
        assertFalse(LevelMath.isLevel(1.2f, was = true))
        assertFalse(LevelMath.isLevel(null, was = true))
    }
}
