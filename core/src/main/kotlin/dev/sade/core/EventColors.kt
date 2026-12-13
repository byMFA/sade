package dev.sade.core

import kotlin.math.pow
import kotlin.math.roundToInt

object EventColors {
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = -1

    fun foreground(background: Int): Int =
        if (contrast(BLACK, background) >= contrast(WHITE, background)) BLACK else WHITE

    /** Keep the chosen hue as close as possible when it is used as small text. */
    fun readableAccent(color: Int, background: Int): Int {
        if (contrast(color, background) >= 4.5) return color
        val target = foreground(background)
        var insufficient = 0f
        var readable = 1f
        repeat(9) {
            val midpoint = (insufficient + readable) / 2
            if (contrast(blend(color, target, midpoint), background) >= 4.5) readable = midpoint
            else insufficient = midpoint
        }
        return blend(color, target, readable)
    }

    private fun blend(from: Int, to: Int, fraction: Float): Int {
        fun channel(shift: Int): Int {
            val start = (from ushr shift) and 255
            val end = (to ushr shift) and 255
            return (start + (end - start) * fraction).roundToInt()
        }
        return BLACK or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun contrast(first: Int, second: Int): Double {
        val a = luminance(first) + 0.05
        val b = luminance(second) + 0.05
        return maxOf(a, b) / minOf(a, b)
    }

    private fun luminance(color: Int): Double {
        fun linear(shift: Int): Double {
            val value = ((color ushr shift) and 255) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }
}
