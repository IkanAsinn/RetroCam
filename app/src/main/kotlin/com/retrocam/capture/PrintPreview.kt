package com.retrocam.capture

import android.graphics.Bitmap
import android.graphics.Rect
import com.retrocam.filmengine.FrameFormat
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Small picture for the print that slides out of the camera. */
object PrintPreview {
    private const val MAX_SIDE = 720

    /** Picture area of a finished photo: everything, or the window inside FrameComposer's instant card. */
    fun window(width: Int, height: Int, format: FrameFormat): Rect = when (format) {
        FrameFormat.INSTANT_SQUARE -> {
            val s = width / 1.114f
            rect(s * 0.057f, s * 0.082f, s, s, width, height)
        }
        FrameFormat.INSTANT_MINI -> {
            // Portrait card 54 x 86 units, landscape card 70 x 70 (picture 62 x 46).
            val portrait = height > width * 1.2f
            val unit = width / if (portrait) 54f else 70f
            rect(4 * unit, 5 * unit, (if (portrait) 46 else 62) * unit, (if (portrait) 62 else 46) * unit, width, height)
        }
        FrameFormat.FULL, FrameFormat.SQUARE, FrameFormat.HALF_FRAME -> Rect(0, 0, width, height)
    }

    private fun rect(x: Float, y: Float, w: Float, h: Float, maxW: Int, maxH: Int): Rect {
        val l = x.roundToInt().coerceIn(0, maxW - 1)
        val t = y.roundToInt().coerceIn(0, maxH - 1)
        return Rect(l, t, min(maxW, (x + w).roundToInt()).coerceAtLeast(l + 1), min(maxH, (y + h).roundToInt()).coerceAtLeast(t + 1))
    }

    /** Always a new bitmap: the caller recycles [finished]. */
    fun of(finished: Bitmap, format: FrameFormat): Bitmap {
        val r = window(finished.width, finished.height, format)
        val scale = min(1f, MAX_SIDE.toFloat() / max(r.width(), r.height()))
        val out = Bitmap.createBitmap(
            max(1, (r.width() * scale).roundToInt()), max(1, (r.height() * scale).roundToInt()), Bitmap.Config.ARGB_8888,
        )
        // Halving steps would be sharper, but the print is shown at about this size and moves.
        android.graphics.Canvas(out).drawBitmap(finished, r, Rect(0, 0, out.width, out.height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
