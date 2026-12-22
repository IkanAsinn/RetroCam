package com.retrocam

import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import com.retrocam.profiles.CameraFamily
import com.retrocam.profiles.ProfileRepository
import com.retrocam.ui.skin.PrintKind
import com.retrocam.ui.skin.cameraArt
import com.retrocam.ui.skin.skinOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

/** Every camera type has its own picture and text, and its printed labels stay readable on its housing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SkinTest {
    private val profiles = runBlocking { ProfileRepository(ApplicationProvider.getApplicationContext()).all() }

    @Test fun picturesAndDescriptionsAreUnique() {
        assertEquals(profiles.size, profiles.map { cameraArt(it.id).picture }.toSet().size)
        assertEquals(profiles.size, profiles.map { cameraArt(it.id).description }.toSet().size)
    }

    @Test fun labelsHaveEnoughContrast() {
        for (p in profiles) for (s in skinOf(p).let { listOf(it.shell, it.top, it.bottom) }) {
            val a = s.color.luminance() + 0.05f
            val b = s.ink.luminance() + 0.05f
            assertTrue("${p.id}: contrast ${max(a, b) / min(a, b)}", max(a, b) / min(a, b) >= 3.4f)
        }
    }

    @Test fun instantCamerasEjectAnInstantPrint() {
        for (p in profiles) assertEquals(p.id, p.family == CameraFamily.INSTANT, skinOf(p).print == PrintKind.INSTANT)
    }
}
