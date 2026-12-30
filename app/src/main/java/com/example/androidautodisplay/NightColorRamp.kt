package com.example.androidautodisplay

import java.util.Locale
import kotlin.math.roundToInt

/** Local color preferences only. Pure RGB arithmetic for deterministic tests. */
internal object NightColorRamp {
    const val POSITION_MAX = 1000
    const val DEFAULT_POSITION = 420
    const val MIN_INTENSITY = 65
    const val DEFAULT_INTENSITY = 100
    val WHITE: Int = 0xFFF4F6F6.toInt()
    private val ramp = intArrayOf(
        0xFFFFF9DD.toInt(), // almost-white pale yellow
        0xFFFAF4BF.toInt(),
        0xFFE8F0A9.toInt(),
        0xFFD0EC88.toInt(),
        0xFFB1E66B.toInt(),
        0xFF94E04D.toInt(),
        0xFF7CDF30.toInt()  // lime green
    )

    fun stops(): IntArray = ramp.copyOf()

    fun mix(a: Int, b: Int, fraction: Double): Int {
        val t = fraction.coerceIn(0.0, 1.0)
        fun channel(shift: Int): Int {
            val x = (a ushr shift) and 255
            val y = (b ushr shift) and 255
            return (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        }
        return 0xFF000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    fun colorAt(position: Int, intensity: Int = DEFAULT_INTENSITY): Int {
        val x = position.coerceIn(0, POSITION_MAX).toDouble() * (ramp.size - 1) / POSITION_MAX
        val index = x.toInt().coerceIn(0, ramp.lastIndex - 1)
        val base = mix(ramp[index], ramp[index + 1], x - index)
        return mix(0xFF000000.toInt(), base, intensity.coerceIn(MIN_INTENSITY, 100) / 100.0)
    }

    fun foreground(custom: Boolean, position: Int, intensity: Int): Int =
        if (custom) colorAt(position, intensity) else WHITE

    fun hex(color: Int): String = String.format(Locale.US, "#%06X", color and 0xFFFFFF)
}
