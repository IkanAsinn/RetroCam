package com.retrocam

import com.retrocam.logic.CaptureWait
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Opening the gallery while a photo is being exposed must not release the camera under it. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CaptureWaitTest {
    @Test fun nothingRunningReturnsAtOnce() = runTest {
        CaptureWait().untilIdle()
        assertEquals(0, currentTime)
    }

    @Test fun waitsForTheExposureAndForOneStartedMeanwhile() = runTest {
        val wait = CaptureWait()
        wait.track(launch { delay(1_200) })
        launch { delay(1_000); wait.track(launch { delay(900) }) }
        wait.untilIdle()
        assertEquals(1_900, currentTime)
    }

    @Test fun aStuckCameraDoesNotBlockTheGallery() = runTest {
        val wait = CaptureWait(timeoutMs = 6_000)
        val stuck = launch { awaitCancellation() }
        wait.track(stuck)
        wait.untilIdle()
        assertEquals(6_000, currentTime)
        stuck.cancel()
    }
}
