package com.retrocam.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.retrocam.filmengine.PhotoRatio
import com.retrocam.logic.StrengthMath
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "retrocam_settings")

private object Keys {
    val cameraId = stringPreferencesKey("camera_id")
    val flash = stringPreferencesKey("flash")
    val filmFlash = booleanPreferencesKey("film_flash")
    val grain = stringPreferencesKey("grain")
    val flare = stringPreferencesKey("flare")
    val leaks = stringPreferencesKey("leaks")
    val dust = booleanPreferencesKey("dust")
    val dateStamp = booleanPreferencesKey("date_stamp")
    val dateFormat = stringPreferencesKey("date_format")
    val timer = stringPreferencesKey("timer")
    val shutterSound = booleanPreferencesKey("shutter_sound")
    val exifLocation = booleanPreferencesKey("exif_location")
    val zoomUnlocked = booleanPreferencesKey("zoom_unlocked")
    val facing = stringPreferencesKey("facing")
    val frameOption = booleanPreferencesKey("frame_option")
    val ratio = stringPreferencesKey("photo_ratio")
    val mirrorFront = booleanPreferencesKey("mirror_front")
    val captureAnimation = booleanPreferencesKey("capture_animation")
    val grid = booleanPreferencesKey("grid")
    val level = booleanPreferencesKey("level")
    val shotCount = intPreferencesKey("shot_count")
    val strengthPercent = stringPreferencesKey("strength_pct")
}

private const val LEGACY_FILM_FLASH = "FILM"

private inline fun <reified E : Enum<E>> Preferences.enumOr(key: Preferences.Key<String>, default: E): E {
    val name = this[key] ?: return default
    return enumValues<E>().firstOrNull { it.name == name } ?: default
}

/** Unknown or missing keys fall back to the defaults, so old or corrupt stores never crash. */
fun Preferences.toSettings(): Settings {
    val d = Settings()
    return Settings(
        cameraId = this[Keys.cameraId],
        flash = enumOr(Keys.flash, d.flash), // a v0.7 "FILM" is not a FlashMode any more: unknown -> OFF
        filmFlash = this[Keys.filmFlash] ?: (this[Keys.flash] == LEGACY_FILM_FLASH), // v0.7 stored the film flash as flash mode FILM
        grain = enumOr(Keys.grain, d.grain),
        flare = enumOr(Keys.flare, d.flare),
        leaks = enumOr(Keys.leaks, d.leaks),
        dust = this[Keys.dust] ?: d.dust,
        dateStamp = this[Keys.dateStamp] ?: d.dateStamp,
        dateFormat = enumOr(Keys.dateFormat, d.dateFormat),
        timer = enumOr(Keys.timer, d.timer),
        shutterSound = this[Keys.shutterSound] ?: d.shutterSound,
        exifLocation = this[Keys.exifLocation] ?: d.exifLocation,
        zoomUnlocked = this[Keys.zoomUnlocked] ?: d.zoomUnlocked,
        facing = enumOr(Keys.facing, d.facing),
        frameOption = this[Keys.frameOption] ?: d.frameOption,
        ratio = enumOr(Keys.ratio, PhotoRatio.R4_3),
        mirrorFront = this[Keys.mirrorFront] ?: d.mirrorFront,
        captureAnimation = this[Keys.captureAnimation] ?: d.captureAnimation,
        grid = this[Keys.grid] ?: d.grid,
        level = this[Keys.level] ?: d.level,
        shotCount = (this[Keys.shotCount] ?: d.shotCount).coerceAtLeast(0),
        strengthPercent = StrengthMath.decode(this[Keys.strengthPercent]),
    )
}

fun MutablePreferences.writeSettings(s: Settings) {
    val id = s.cameraId
    if (id == null) remove(Keys.cameraId) else this[Keys.cameraId] = id
    this[Keys.flash] = s.flash.name
    this[Keys.filmFlash] = s.filmFlash
    this[Keys.grain] = s.grain.name
    this[Keys.flare] = s.flare.name
    this[Keys.leaks] = s.leaks.name
    this[Keys.dust] = s.dust
    this[Keys.dateStamp] = s.dateStamp
    this[Keys.dateFormat] = s.dateFormat.name
    this[Keys.timer] = s.timer.name
    this[Keys.shutterSound] = s.shutterSound
    this[Keys.exifLocation] = s.exifLocation
    this[Keys.zoomUnlocked] = s.zoomUnlocked
    this[Keys.facing] = s.facing.name
    this[Keys.frameOption] = s.frameOption
    this[Keys.ratio] = s.ratio.name
    this[Keys.mirrorFront] = s.mirrorFront
    this[Keys.captureAnimation] = s.captureAnimation
    this[Keys.grid] = s.grid
    this[Keys.level] = s.level
    this[Keys.shotCount] = s.shotCount
    val strengths = StrengthMath.encode(s.strengthPercent)
    if (strengths.isEmpty()) remove(Keys.strengthPercent) else this[Keys.strengthPercent] = strengths
}

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    val settings: Flow<Settings> = store.data.map { it.toSettings() }

    suspend fun save(settings: Settings) {
        store.edit { it.writeSettings(settings) }
    }
}
