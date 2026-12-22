package com.retrocam.logic

/** Sizes in px of a print and of the picture on it; proportions of the instant cards are FrameComposer's. */
data class PrintGeometry(val width: Float, val height: Float, val left: Float, val top: Float, val pictureWidth: Float, val pictureHeight: Float) {
    companion object {
        /** A print whose picture has [aspect] (width / height) and a longer side of [longSide]. */
        fun card(aspect: Float, longSide: Float, instant: Boolean, mini: Boolean, borderless: Boolean): PrintGeometry {
            val a = aspect.coerceIn(0.4f, 2.5f)
            val w = if (a >= 1f) longSide else longSide * a
            val h = if (a >= 1f) longSide / a else longSide
            val short = minOf(w, h)
            val (side, top, bottom) = when {
                borderless -> Triple(0f, 0f, 0f)
                instant && mini -> Triple(short * 4 / 46f, short * 5 / 46f, short * 19 / 46f)
                instant -> Triple(short * 0.057f, short * 0.082f, short * 0.272f)
                else -> (short * 0.045f).let { Triple(it, it, it) }
            }
            return PrintGeometry(w + 2 * side, h + top + bottom, side, top, w, h)
        }
    }
}
