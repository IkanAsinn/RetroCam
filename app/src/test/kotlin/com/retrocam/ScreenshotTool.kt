package com.retrocam

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.retrocam.camera.ZoomStop
import com.retrocam.data.Settings
import com.retrocam.data.TimerSetting
import com.retrocam.profiles.CameraProfile
import com.retrocam.profiles.ProfileRepository
import com.retrocam.ui.*
import com.retrocam.gallery.FilmFrame
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import com.retrocam.ui.skin.PanelSurface
import com.retrocam.ui.skin.housing
import com.retrocam.ui.skin.ShutterKind
import com.retrocam.ui.skin.rememberSkin
import com.retrocam.ui.theme.RetroCamTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Not a check but a camera for the UI: set RETROCAM_SHOTS=<dir> (and optionally RETROCAM_PHOTO=<jpg> for the finder) and
 * run this class to get PNGs of the real composables. Skipped otherwise. See tools/ui/README.md.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class ScreenshotTool {
    @get:Rule val rule = createComposeRule()

    private val out = System.getenv("RETROCAM_SHOTS")?.let(::File)
    private val photo: ImageBitmap? by lazy { System.getenv("RETROCAM_PHOTO")?.let { BitmapFactory.decodeFile(it)?.asImageBitmap() } }
    private val profiles: List<CameraProfile> by lazy { runBlocking { ProfileRepository(ApplicationProvider.getApplicationContext()).all() } }

    private var view: android.view.View? = null

    private fun show(content: @Composable () -> Unit) = rule.setContent {
        view = androidx.compose.ui.platform.LocalView.current
        content()
    }

    private fun save(name: String) {
        out!!.mkdirs()
        rule.runOnUiThread {
            val v = view!!.rootView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp)) // captureToImage needs a real window
            File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Composable
    private fun Screen(index: Int, overlay: @Composable () -> Unit = {}, effects: Boolean = false, saving: Boolean = false, print: Boolean = false) {
        val p = profiles[index]
        val settings = Settings(cameraId = p.id, filmFlash = true, timer = TimerSetting.THREE, shotCount = 11, dateStamp = true)
        val state = CameraScreenState(true, profiles, index, settings)
        var slot by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Rect.Zero) }
        var tray by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Rect.Zero) }
        RetroCamTheme {
            Box(Modifier.fillMaxSize()) {
                CameraBody(
                    rememberSkin(p),
                    top = { LcdPanel(LcdInfo(p.name, "4:3", "±0", 12, saving, listOf("DATE")), {}, Modifier.padding(start = 14.dp, end = 14.dp, top = 30.dp, bottom = 6.dp)) },
                    bottom = { BottomBar(null, true, false, true, { 0f }, {}, {}, {}, {}, Modifier.padding(bottom = 20.dp), { tray = it }) },
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                        FinderFrame(Modifier.onGloballyPositioned { slot = it.boundsInRoot() }) {
                            photo?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            overlay()
                        }
                        if (effects) EffectsPanel(settings.toggles, 80, {}, {}, {}, p.dust > 0f, {}, {}, {}, Modifier.align(Alignment.BottomCenter).padding(6.dp))
                    }
                    ZoomChips(listOf(0.6f, 1f, 2f).map { ZoomStop(it, if (it == 0.6f) ".6x" else "${it.toInt()}x") }, 1, { 0f }, {}, ratio = RatioChip("4:3", false), exposure = ExposureChip("±0", false))
                    BodyKeys(state, { 0f }, BodyKeyActions({}, {}, {}, {}, {}, {}), Modifier.padding(horizontal = 6.dp))
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 5.dp)) { CameraStrip(profiles, index, {}, { 0f }) }
                }
                if (print) PrintOverlay(PrintJob(1, p, true, 0f, photo), slot, tray, 0.75f, {}, {})
            }
        }
    }

    private fun index(id: String) = profiles.indexOfFirst { it.id == id }.also { check(it >= 0) { id } }

    private fun shoot(id: String) {
        assumeTrue(out != null)
        show { Screen(index(id)) }
        rule.waitForIdle()
        save("screen_$id")
    }

    @Test fun goldSnap() = shoot("gold_snap")
    @Test fun silver() = shoot("silver_100")
    @Test fun instant() = shoot("instant_square")
    @Test fun night() = shoot("night_800t")
    @Test fun plate() = shoot("plate_1900")
    @Test fun tape() = shoot("camcorder_vhs")
    @Test fun phone() = shoot("pocket_phone")
    @Test fun toy() = shoot("plastic_120")
    @Config(qualifiers = "in-w360dp-h780dp-xhdpi")
    @Test fun indonesian() {
        assumeTrue(out != null)
        show { Screen(index("chrome_64"), effects = true, saving = true) }
        rule.waitForIdle()
        save("indonesian")
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun smallPhone() {
        assumeTrue(out != null)
        show { Screen(index("cinema_250"), saving = true) }
        rule.waitForIdle()
        save("small")
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun smallPhoneEffects() {
        assumeTrue(out != null)
        show { Screen(index("mono_snap"), effects = true) }
        rule.waitForIdle()
        save("small_effects")
    }

    @Test fun digital() = shoot("digicam_ccd")

    private fun guides(name: String, id: String, angle: Float) {
        assumeTrue(out != null)
        show {
            Screen(index(id), overlay = {
                GridLines(id == "half_frame", Modifier.fillMaxSize())
                LevelLine(androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(angle) }, Modifier.fillMaxSize())
            })
        }
        rule.waitForIdle()
        save(name)
    }

    @Test fun guidesTilted() = guides("guides_tilted", "gold_snap", 4f)
    @Test fun guidesLevel() = guides("guides_level", "gold_snap", 0.2f)
    @Test fun guidesLandscape() = guides("guides_landscape", "gold_snap", 86f)
    @Test fun guidesHalf() = guides("guides_half", "half_frame", -5f)

    @Test fun effects() {
        assumeTrue(out != null)
        show { Screen(index("gold_snap"), effects = true) }
        rule.waitForIdle()
        save("effects")
    }

    @Test fun shelf() {
        assumeTrue(out != null)
        show { RetroCamTheme { ShelfContent(profiles, "gold_snap", Modifier.fillMaxSize()) {} } }
        rule.waitForIdle()
        save("shelf")
    }

    @Test fun filmStrip() {
        assumeTrue(out != null)
        show {
            RetroCamTheme {
                Column(Modifier.fillMaxSize().housing(PanelSurface).padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(4) { r ->
                        Row {
                            repeat(3) { c ->
                                FilmFrame("${r * 3 + c + 1}", r == 1 && c == 1, Modifier.weight(1f)) {
                                    photo?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        save("gallery")
    }

    @Test fun settingsSheet() {
        assumeTrue(out != null)
        show { RetroCamTheme { SettingsContent(Settings(), "1.0", SettingsActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}), Modifier.fillMaxSize()) } }
        rule.waitForIdle()
        save("settings")
    }

    @Test fun permission() {
        assumeTrue(out != null)
        show { RetroCamTheme { Column { PermissionScreen(com.retrocam.logic.CameraPermissionUi.RATIONALE, {}, {}) } } }
        rule.waitForIdle()
        save("permission")
    }

    private fun printFrames(id: String, vararg times: Long) {
        assumeTrue(out != null)
        rule.mainClock.autoAdvance = false
        show { Screen(index(id), print = true) }
        var now = 0L
        for (t in times) {
            rule.mainClock.advanceTimeBy(t - now)
            now = t
            save("print_${id}_$t")
        }
    }

    @Test fun printInstant() = printFrames("instant_square", 700, 1800, 3400, 4700)
    @Test fun printFilm() = printFrames("street_400", 500, 1000, 1500, 2850)

    @Test fun shutters() {
        assumeTrue(out != null)
        rule.mainClock.autoAdvance = false
        val anim = ShutterAnimation()
        var kind by androidx.compose.runtime.mutableStateOf(ShutterKind.IRIS)
        show {
            androidx.compose.runtime.LaunchedEffect(kind) { anim.play(kind) }
            Screen(index("gold_snap"), overlay = { ShutterOverlay(anim, kind, Modifier.fillMaxSize()) })
        }
        for (k in ShutterKind.entries) {
            rule.runOnUiThread { kind = k; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeBy(48)
            save("shutter_$k")
            rule.mainClock.advanceTimeBy(1000)
        }
    }
}
