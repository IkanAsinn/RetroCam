package com.retrocam

import android.graphics.Bitmap
import com.retrocam.capture.PrintPreview
import com.retrocam.data.Settings
import com.retrocam.data.toSettings
import com.retrocam.data.writeSettings
import com.retrocam.filmengine.FrameComposer
import com.retrocam.filmengine.FrameFormat
import com.retrocam.logic.PrintGeometry
import com.retrocam.ui.plannedAspect
import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** The print that leaves the camera shows the picture only, on paper with the proportions of the saved photo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrintTest {
    private val sizes = listOf(300 to 400, 400 to 300)

    @Test fun previewCutsTheInstantBorderAway() {
        for ((w, h) in sizes) for (format in listOf(FrameFormat.INSTANT_SQUARE, FrameFormat.INSTANT_MINI)) {
            val card = FrameComposer.apply(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), format)
            val r = PrintPreview.window(card.width, card.height, format)
            val aspect = r.width().toFloat() / r.height()
            val expected = if (format == FrameFormat.INSTANT_SQUARE) 1f else if (h > w) 46f / 62f else 62f / 46f
            assertTrue("$format $w x $h: $r in ${card.width} x ${card.height}", abs(aspect - expected) < 0.02f)
            assertEquals("side margins must match", r.left.toFloat(), (card.width - r.right).toFloat(), 2f)
        }
    }

    @Test fun borderlessFormatsKeepEverything() {
        for (format in listOf(FrameFormat.FULL, FrameFormat.SQUARE, FrameFormat.HALF_FRAME)) {
            val r = PrintPreview.window(300, 400, format)
            assertEquals(300 to 400, r.width() to r.height())
        }
    }

    @Test fun paperHasTheProportionsOfTheSavedCard() {
        val square = PrintGeometry.card(1f, 100f, instant = true, mini = false, borderless = false)
        assertEquals(1.114f / 1.354f, square.width / square.height, 0.002f)
        val mini = PrintGeometry.card(46f / 62f, 62f, instant = true, mini = true, borderless = false)
        assertEquals(54f / 86f, mini.width / mini.height, 0.002f)
        val screen = PrintGeometry.card(0.75f, 100f, instant = false, mini = false, borderless = true)
        assertEquals(75f, screen.width, 0.01f)
    }

    @Test fun blankPaperAlreadyHasTheShapeOfThePhoto() {
        assertEquals(0.75f, plannedAspect(null, FrameFormat.FULL, portrait = true), 1e-4f)
        assertEquals(4f / 3f, plannedAspect(null, FrameFormat.FULL, portrait = false), 1e-4f)
        assertEquals(1f, plannedAspect(1f, FrameFormat.SQUARE, portrait = false), 1e-4f)
        assertEquals(1.5f, plannedAspect(null, FrameFormat.HALF_FRAME, portrait = true), 1e-4f)
    }

    @Test fun frameCounterRunsFrom1To36AndSurvivesRestarts() {
        assertEquals(1, Settings().frameNumber)
        assertEquals(36, Settings(shotCount = 35).frameNumber)
        assertEquals(1, Settings(shotCount = 36).frameNumber)
        val s = Settings(shotCount = 77, captureAnimation = false)
        assertEquals(s, mutablePreferencesOf().also { it.writeSettings(s) }.toSettings())
    }
}
