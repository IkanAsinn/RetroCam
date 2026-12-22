package com.retrocam

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.retrocam.profiles.ProfileRepository
import com.retrocam.ui.PrintOverlay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Regression: the print took taps while still hidden in the slot, and opened the gallery while the photo was being captured. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-mdpi")
class PrintOverlayTest {
    @get:Rule val rule = createComposeRule()

    private val profile = runBlocking { ProfileRepository(ApplicationProvider.getApplicationContext()).all() }.first { it.id == "instant_square" }
    private val slot = Rect(40f, 60f, 320f, 440f)
    private val belowSlot = Offset(180f, 500f) // where the timer and date keys are
    private val onPrint = Offset(180f, 380f)
    private var job by mutableStateOf(PrintJob(1, profile, portrait = true, degrees = 0f))
    private fun picture() = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap()
    private var opened = 0
    private var keys = 0

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Box(Modifier.fillMaxSize().testTag("screen")) {
                Box(Modifier.fillMaxSize().clickable { keys++ })
                PrintOverlay(job, slot, Rect(10f, 680f, 70f, 740f), 1f, onOpen = { opened++ }, onDone = {})
            }
        }
    }

    /** Returns once the click handler has run. */
    private fun tap(at: Offset) {
        rule.onNodeWithTag("screen").performTouchInput { down(at); up() }
        rule.mainClock.advanceTimeBy(48)
        rule.waitForIdle()
    }

    @Test fun keysBelowTheSlotStayReachableWhileThePaperIsInside() {
        job = job.copy(picture = picture())
        show()
        for (i in 1..8) {
            rule.mainClock.advanceTimeBy(100)
            tap(belowSlot)
            assertEquals("tap $i", i, keys)
        }
        assertEquals(0, opened)
    }

    @Test fun printOpensTheGalleryOnlyOnceThePictureIsThere() {
        show()
        rule.mainClock.advanceTimeBy(2_000)
        tap(onPrint)
        assertEquals("blank paper must not open the gallery", 0, opened)
        rule.runOnIdle { job = job.copy(picture = picture()) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300)
        tap(onPrint)
        assertEquals(1, opened)
    }
}
