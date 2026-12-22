package com.retrocam.profiles

data class EffectToggles(val grain: GrainLevel, val flare: FlareMode, val leaks: LeakMode, val dust: Boolean = true)
