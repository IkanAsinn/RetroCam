package com.retrocam

import androidx.test.core.app.ApplicationProvider
import com.retrocam.logic.WindSound
import com.retrocam.profiles.ProfileRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WindSoundTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val profiles = runBlocking { ProfileRepository(context).all() }

    @Test fun everyCameraSoundsLikeItsMechanism() {
        fun of(id: String) = WindSound.of(profiles.first { it.id == id })
        assertEquals(WindSound.THUMBWHEEL, of("mono_snap"))
        assertEquals(WindSound.MOTOR, of("street_400"))
        assertEquals(WindSound.LEVER, of("silver_100"))
        assertEquals(WindSound.EJECT, of("instant_square"))
        assertEquals("a folding body, but it still ejects a print", WindSound.EJECT, of("instant_classic"))
        assertEquals(WindSound.PLATE, of("plate_1900"))
        assertEquals(WindSound.REEL, of("super_8"))
        assertEquals(WindSound.TAPE, of("camcorder_vhs"))
        assertEquals(WindSound.CHIP, of("pocket_phone"))
        assertEquals("every sound is used", WindSound.entries.toSet(), profiles.map(WindSound::of).toSet())
    }

    @Test fun everySoundIsAnOggFile() {
        for (w in WindSound.entries) {
            val head = context.resources.openRawResource(w.res).use { s -> ByteArray(4).also { s.read(it) } }
            assertTrue("$w", String(head) == "OggS")
        }
    }
}
