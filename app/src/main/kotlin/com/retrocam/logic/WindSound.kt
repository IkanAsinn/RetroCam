package com.retrocam.logic

import androidx.annotation.RawRes
import com.retrocam.R
import com.retrocam.profiles.CameraFamily
import com.retrocam.profiles.CameraProfile
import com.retrocam.profiles.CardBody

/** What the camera is heard doing after the click. [delayMs]: when the print starts to move (see PrintOverlay). */
enum class WindSound(@param:RawRes val res: Int, val delayMs: Long = 220) {
    THUMBWHEEL(R.raw.wind_thumbwheel),
    MOTOR(R.raw.wind_motor),
    LEVER(R.raw.wind_lever),
    EJECT(R.raw.wind_eject),
    REEL(R.raw.wind_reel),
    PLATE(R.raw.wind_plate),
    TAPE(R.raw.wind_tape, 60),
    CHIP(R.raw.wind_chip, 60),
    ;

    companion object {
        fun of(profile: CameraProfile): WindSound = when {
            profile.family == CameraFamily.INSTANT -> EJECT
            else -> when (profile.card.body) {
                CardBody.DISPOSABLE, CardBody.TOY -> THUMBWHEEL
                CardBody.COMPACT -> MOTOR
                CardBody.SLR, CardBody.RANGEFINDER -> LEVER
                CardBody.INSTANT -> EJECT
                CardBody.FOLDING -> PLATE
                CardBody.MOVIE -> REEL
                CardBody.CAMCORDER -> TAPE
                CardBody.DIGITAL, CardBody.PHONE -> CHIP
            }
        }
    }
}
