package com.retrocam.profiles

import kotlinx.serialization.Serializable

@Serializable enum class CameraFamily { DISPOSABLE, COMPACT, INSTANT, BLACK_AND_WHITE, SLIDE_CINEMA, TOY, DIGITAL, VIDEO }

@Serializable enum class LensKind { ULTRA_WIDE, MAIN, TELE, FRONT }

/** Multipliers 0, 0.5, 1, 1.6. */
enum class GrainLevel { OFF, LOW, NORMAL, HIGH }

enum class FlareMode { OFF, AUTO, ALWAYS }

enum class LeakMode { OFF, SUBTLE, STRONG }

@Serializable enum class FlareStyleSpec { NONE, WARM, RAINBOW, RANDOM }

/** Shape of the camera drawn for a type (see tools/ui/bake_assets.py). */
@Serializable enum class CardBody { DISPOSABLE, COMPACT, RANGEFINDER, SLR, INSTANT, FOLDING, TOY, MOVIE, DIGITAL, PHONE, CAMCORDER }

/** What the camera body is made of; the UI housing uses the same surface. */
@Serializable enum class BodyMaterial { CARD, PEBBLE, SATIN, BRUSHED, LEATHER, ENAMEL, SOFT, WOOD }
