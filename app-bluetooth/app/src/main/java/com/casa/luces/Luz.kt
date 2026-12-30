package com.casa.luces

import android.graphics.Color
import kotlin.math.pow
import kotlin.math.roundToInt

/** Color aproximado de la luz real, para teñir la pantalla y el widget. */
object Luz {
    private val tonos = listOf(0f to 0xFFFFB25C.toInt(), 0.35f to 0xFFFFD39A.toInt(), 0.65f to 0xFFFFEEDB.toInt(), 1f to 0xFFD9E8FF.toInt())

    fun mezcla(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt())

    fun tono(t: Int): Int {
        val x = (t / 1000f).coerceIn(0f, 1f)
        val i = tonos.indexOfLast { it.first <= x }.coerceAtMost(tonos.size - 2)
        val (a, ca) = tonos[i]; val (b, cb) = tonos[i + 1]
        return mezcla(ca, cb, (x - a) / (b - a))
    }

    /** Fondo de una bombilla: el color de su luz, más apagado cuanto menos brillo. */
    fun fondo(b: Bombilla, apagado: Int) =
        if (!b.encendida) apagado else mezcla(apagado, tono(b.tono), 0.4f + 0.6f * (b.brillo / 1000f).pow(0.6f))

    /** Texto claro u oscuro, el que más contraste dé sobre [fondo]. */
    fun tinta(fondo: Int): Int {
        fun c(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        val l = 0.2126 * c(Color.red(fondo)) + 0.7152 * c(Color.green(fondo)) + 0.0722 * c(Color.blue(fondo))
        return if (l > 0.19) 0xFF14181D.toInt() else 0xFFF3F6F9.toInt()
    }

    fun nombreTono(t: Int) = when { t < 150 -> "muy cálido"; t < 400 -> "cálido"; t < 650 -> "neutro"; t < 875 -> "frío"; else -> "muy frío" }
    fun porcentaje(brillo: Int) = (brillo / 10f).roundToInt().coerceIn(1, 100)
}
