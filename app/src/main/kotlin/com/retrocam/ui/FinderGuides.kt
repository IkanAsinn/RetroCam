package com.retrocam.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.retrocam.logic.LevelMath
import com.retrocam.ui.theme.RetroColors
import kotlin.math.abs

/** Rule-of-thirds lines over the part of the finder that ends up in the photo. Drawn on the glass only, never on the photo. */
@Composable
fun GridLines(halfFrame: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (halfFrame) {
            // Two 3:4 pictures side by side, each cut from the middle of its half.
            val w = size.width / 2f
            val h = w * 4f / 3f
            val top = (size.height - h) / 2f
            thirds(Offset(0f, top), w, h)
            thirds(Offset(w, top), w, h)
        } else {
            thirds(Offset.Zero, size.width, size.height)
        }
    }
}

private fun DrawScope.thirds(at: Offset, w: Float, h: Float) {
    for (i in 1..2) {
        val x = at.x + w * i / 3f
        val y = at.y + h * i / 3f
        etched(Offset(x, at.y), Offset(x, at.y + h), RetroColors.Cream.copy(alpha = 0.55f), 1.dp.toPx())
        etched(Offset(at.x, y), Offset(at.x + w, y), RetroColors.Cream.copy(alpha = 0.55f), 1.dp.toPx())
    }
}

/** A line with a thin dark edge, so it reads on a bright sky as well as on a dark street. */
private fun DrawScope.etched(from: Offset, to: Offset, color: Color, width: Float) {
    drawLine(Color.Black.copy(alpha = 0.28f), from, to, width + 1.5.dp.toPx(), StrokeCap.Round)
    drawLine(color, from, to, width, StrokeCap.Round)
}

/**
 * The level: two fixed marks and a line between them that stays parallel to the horizon. When they line up they join into
 * one amber line and the phone gives a light tick. Works in portrait and landscape; [angle] is null while the phone lies flat.
 */
@Composable
fun LevelLine(angle: State<Float?>, modifier: Modifier = Modifier) {
    var level by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(angle) {
        snapshotFlow { angle.value }.collect {
            val now = LevelMath.isLevel(it, level)
            if (now && !level) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            level = now
        }
    }
    Canvas(modifier) {
        val a = angle.value ?: return@Canvas
        val tilt = LevelMath.tilt(a)
        if (abs(tilt) > LevelMath.SHOWN_WITHIN) return@Canvas
        val inner = 46.dp.toPx()
        val gap = 8.dp.toPx()
        val outer = 74.dp.toPx()
        val width = 2.dp.toPx()
        // The horizon turns against the phone.
        rotate(-LevelMath.hold(a)) {
            if (level) {
                etched(center - Offset(outer, 0f), center + Offset(outer, 0f), RetroColors.Amber, width)
            } else {
                etched(center - Offset(outer, 0f), center - Offset(inner + gap, 0f), RetroColors.Cream, width)
                etched(center + Offset(inner + gap, 0f), center + Offset(outer, 0f), RetroColors.Cream, width)
            }
        }
        if (!level) {
            rotate(-a) { etched(center - Offset(inner, 0f), center + Offset(inner, 0f), RetroColors.Cream, width) }
        }
    }
}

/** The phone's turn from the gravity sensor (gyroscope and accelerometer combined); listens only while on screen. */
@Composable
fun rememberLevelAngle(): State<Float?> {
    val context = LocalContext.current
    val angle = remember { mutableStateOf<Float?>(null) }
    LifecycleResumeEffect(context) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val gravity = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        // Phones without a gyroscope: the bare accelerometer, smoothed more because it also feels the hand shaking.
        val sensor = gravity ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val follow = if (gravity != null) 0.5f else 0.12f
        val listener = object : SensorEventListener {
            private var smooth: FloatArray? = null

            override fun onSensorChanged(event: SensorEvent) {
                val s = smooth ?: event.values.copyOf(3).also { smooth = it }
                for (i in 0..2) s[i] += (event.values[i] - s[i]) * follow
                angle.value = LevelMath.angle(s[0], s[1], s[2])
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensor != null) sensors?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onPauseOrDispose {
            sensors?.unregisterListener(listener)
            angle.value = null
        }
    }
    return angle
}
