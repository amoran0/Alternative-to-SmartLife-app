package com.home.lights

import android.graphics.Color
import androidx.annotation.StringRes
import kotlin.math.pow
import kotlin.math.roundToInt

/** Approximates the color of the real light, to tint the screen and the widget. */
object LightColor {
    private val tones = listOf(0f to 0xFFFFB25C.toInt(), 0.35f to 0xFFFFD39A.toInt(), 0.65f to 0xFFFFEEDB.toInt(), 1f to 0xFFD9E8FF.toInt())

    private fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt())

    fun ofTone(tone: Int): Int {
        val x = (tone / 1000f).coerceIn(0f, 1f)
        val i = tones.indexOfLast { it.first <= x }.coerceAtMost(tones.size - 2)
        val (a, ca) = tones[i]; val (b, cb) = tones[i + 1]
        return mix(ca, cb, (x - a) / (b - a))
    }

    /** Background for a bulb: the color of its light, closer to [off] the dimmer it is. */
    fun background(b: Bulb, off: Int) =
        if (!b.on) off else mix(off, ofTone(b.tone), 0.4f + 0.6f * (b.brightness / 1000f).pow(0.6f))

    /** Dark or light text, whichever has more contrast on [background]. */
    fun ink(background: Int): Int {
        fun c(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        val l = 0.2126 * c(Color.red(background)) + 0.7152 * c(Color.green(background)) + 0.0722 * c(Color.blue(background))
        return if (l > 0.19) 0xFF14181D.toInt() else 0xFFF3F6F9.toInt()
    }

    @StringRes fun toneName(tone: Int) = when {
        tone < 150 -> R.string.tone_very_warm
        tone < 400 -> R.string.tone_warm
        tone < 650 -> R.string.tone_neutral
        tone < 875 -> R.string.tone_cool
        else -> R.string.tone_very_cool
    }

    fun percent(brightness: Int) = (brightness / 10f).roundToInt().coerceIn(1, 100)
}
