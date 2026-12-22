package com.retrocam.capture

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaActionSound
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.retrocam.R

/** Shutter click (MediaActionSound), the motor pushing out the print and a light haptic tick. Every call is best-effort. */
class ShutterFeedback(context: Context) {
    private val appContext = context.applicationContext
    private var sound: MediaActionSound? = null
    private var pool: SoundPool? = null
    private var ejectId = 0
    private var playing = 0

    /** Loads the motor sound ahead of time: SoundPool decodes in the background and stays silent until it is done. */
    fun prepare() {
        if (pool != null) return
        try {
            val p = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
                AudioAttributes.Builder() // follows the ringer: a phone on silent stays silent
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            ).build()
            pool = p
            ejectId = p.load(appContext, R.raw.print_eject, 1)
        } catch (_: Throwable) {
        }
    }

    fun eject() {
        prepare()
        try {
            playing = pool?.play(ejectId, EJECT_VOLUME, EJECT_VOLUME, 1, 0, 1f) ?: 0
        } catch (_: Throwable) {
        }
    }

    fun stopEject() {
        try {
            if (playing != 0) pool?.stop(playing)
        } catch (_: Throwable) {
        }
        playing = 0
    }

    private val vibrator: Vibrator? by lazy {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun click(playSound: Boolean) {
        if (playSound) {
            try {
                val s = sound ?: MediaActionSound().also {
                    it.load(MediaActionSound.SHUTTER_CLICK)
                    sound = it
                }
                s.play(MediaActionSound.SHUTTER_CLICK)
            } catch (_: Throwable) {
            }
        }
        haptic()
    }

    private fun haptic() {
        try {
            val v = vibrator ?: return
            if (!v.hasVibrator()) return
            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            } else {
                VibrationEffect.createOneShot(20L, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            v.vibrate(effect)
        } catch (_: Throwable) {
        }
    }

    fun release() {
        try {
            sound?.release()
        } catch (_: Throwable) {
        }
        sound = null
        try {
            pool?.release()
        } catch (_: Throwable) {
        }
        pool = null
        ejectId = 0
        playing = 0
    }

    private companion object {
        const val EJECT_VOLUME = 0.7f // quieter than the click
    }
}
