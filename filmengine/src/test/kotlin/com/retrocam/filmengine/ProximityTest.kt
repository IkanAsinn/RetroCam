package com.retrocam.filmengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProximityTest {
    private val w = 48
    private val h = 48

    /** A bright figure (head + body) in front of a darker wall. */
    private fun scene() = FloatArray(w * h * 3) { i ->
        val x = (i / 3) % w
        val y = (i / 3) / w
        if (inFigure(x, y)) 0.5f else 0.08f
    }

    private fun inFigure(x: Int, y: Int) = (x in 19..28 && y in 10..22) || (x in 12..35 && y > 22)

    @Test fun faceAndBodyAreNearTheWallIsFar() {
        val near = ProximityMapper.estimate(scene(), w, h, listOf(FaceBox(0.5f, 0.33f, 0.24f)))
        assertTrue(near[16 * w + 24] > 0.95f)   // face
        assertTrue(near[40 * w + 24] > 0.95f)   // chest
        assertTrue(near[16 * w + 3] < 0.1f)     // wall
        assertTrue(near[4 * w + 44] < 0.1f)
        assertTrue(near.all { it in 0f..1f })
    }

    @Test fun withoutAFaceNothingIsTreatedAsVeryFar() {
        val near = ProximityMapper.estimate(scene(), w, h)
        assertTrue(near.all { it >= 0.39f })
        assertTrue(near[24 * w + 24] > near[2 * w + 2])
    }

    @Test fun flashFallsOffWithDistanceAndDepthZeroTurnsThatOff() {
        assertEquals(1f, RelightMath.depthFalloff(1f, 1f), 1e-6f)
        assertEquals(1f, RelightMath.depthFalloff(0f, 0f), 1e-6f)
        assertTrue(RelightMath.depthFalloff(0f, 1f) < 0.12f)
        assertTrue(RelightMath.depthFalloff(0.5f, 1f) in 0.15f..0.35f)
    }

    @Test fun mapPacksProximityIntoAlpha() {
        val map = IllumMap(2, 1, floatArrayOf(1f, 1f, 1f, 0f, 0f, 0f), floatArrayOf(1f, 0.5f))
        val b = map.toRgbaBytes()
        assertEquals(8, b.size)
        assertEquals(255, b[3].toInt() and 0xFF)
        assertEquals(128, b[7].toInt() and 0xFF)
        assertEquals(255, b[0].toInt() and 0xFF)
    }
}
