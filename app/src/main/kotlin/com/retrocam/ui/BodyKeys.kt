package com.retrocam.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retrocam.CameraScreenState
import com.retrocam.R
import com.retrocam.camera.Facing
import com.retrocam.camera.FlashMode
import com.retrocam.data.TimerSetting
import com.retrocam.logic.FlashLogic
import com.retrocam.ui.skin.Fonts
import com.retrocam.ui.skin.HousingKey

class BodyKeyActions(
    val onFlash: () -> Unit,
    val onFilmFlash: () -> Unit,
    val onTimer: () -> Unit,
    val onDate: () -> Unit,
    val onEffects: () -> Unit,
    val onSettings: () -> Unit,
)

/** Flash, film flash, timer, date stamp, effects and menu: one labelled key each, with a lamp that shows what is on. */
@Composable
fun BodyKeys(state: CameraScreenState, rotation: () -> Float, actions: BodyKeyActions, modifier: Modifier = Modifier, effectsOpen: Boolean = false) {
    val s = state.settings
    val facing = state.camera?.facing ?: Facing.BACK
    val hasFlash = state.camera?.let { FlashLogic.available(it.facing, it.hasFlashUnit) } == true
    val flash = FlashLogic.displayMode(s.flash, facing, state.camera?.hasFlashUnit ?: true)
    val off = stringResource(R.string.state_off)
    val on = stringResource(R.string.state_on)

    Row(modifier.fillMaxWidth()) {
        val flashState = when (flash) {
            FlashMode.OFF -> off
            FlashMode.AUTO -> stringResource(R.string.state_auto)
            FlashMode.ON -> on
        }
        HousingKey(
            stringResource(R.string.key_flash),
            if (hasFlash) stringResource(R.string.desc_flash, flashState) else stringResource(R.string.desc_flash_unavailable),
            active = hasFlash && flash != FlashMode.OFF, enabled = hasFlash, onClick = actions.onFlash, modifier = Modifier.weight(1f),
        ) {
            KeyIcon(
                when (flash) {
                    FlashMode.OFF -> Icons.Outlined.FlashOff
                    FlashMode.AUTO -> Icons.Outlined.FlashAuto
                    FlashMode.ON -> Icons.Outlined.FlashOn
                },
                it, rotation,
            )
        }
        HousingKey(
            stringResource(R.string.key_film_flash), stringResource(R.string.desc_film_flash) + ", " + if (s.filmFlash) on else off,
            active = s.filmFlash, onClick = actions.onFilmFlash, modifier = Modifier.weight(1f),
        ) { KeyIcon(Icons.Outlined.AutoAwesome, it, rotation) }
        HousingKey(
            stringResource(R.string.key_timer),
            stringResource(
                R.string.desc_timer,
                when (s.timer) {
                    TimerSetting.OFF -> off
                    TimerSetting.THREE -> stringResource(R.string.state_timer_3)
                    TimerSetting.TEN -> stringResource(R.string.state_timer_10)
                },
            ),
            active = s.timer != TimerSetting.OFF, onClick = actions.onTimer, modifier = Modifier.weight(1f),
        ) { ink ->
            if (s.timer == TimerSetting.OFF) {
                KeyIcon(Icons.Outlined.Timer, ink, rotation)
            } else {
                Text("${s.timer.seconds}s", Modifier.uiRotate(rotation), color = ink, fontSize = 14.sp, fontFamily = Fonts.Barlow, fontWeight = FontWeight.Bold)
            }
        }
        HousingKey(
            stringResource(R.string.key_date), stringResource(R.string.desc_date, if (s.dateStamp) on else off),
            active = s.dateStamp, onClick = actions.onDate, modifier = Modifier.weight(1f),
        ) { KeyIcon(Icons.Outlined.CalendarToday, it, rotation) }
        HousingKey(
            stringResource(R.string.key_fx), stringResource(R.string.desc_fx),
            active = effectsOpen || s.strengthFor(state.selected?.id) != 100, onClick = actions.onEffects, modifier = Modifier.weight(1f),
        ) { KeyIcon(Icons.Outlined.Tune, it, rotation) }
        HousingKey(
            stringResource(R.string.key_menu), stringResource(R.string.desc_settings),
            active = null, onClick = actions.onSettings, modifier = Modifier.weight(1f),
        ) { KeyIcon(Icons.Outlined.Settings, it, rotation) }
    }
}

@Composable
internal fun KeyIcon(icon: ImageVector, ink: Color, rotation: () -> Float, size: Int = 18) {
    Icon(icon, null, tint = ink, modifier = Modifier.size(size.dp).uiRotate(rotation))
}
