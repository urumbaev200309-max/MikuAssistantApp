package com.miku.assistant

import android.graphics.Color

object Theme {
    class C(val accent: Int, val cardFill: Int, val bg0: Int, val bg1: Int, val bg2: Int, val inkDark: Int, val inkMid: Int, val heroFill: Int, val stroke: Int, val heroStroke: Int, val accent2: Int)

    private fun hsv(h: Float, s: Float, v: Float) = Color.HSVToColor(floatArrayOf(h, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
    fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
    fun alpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    fun agentName(): String = if (ModelPack.active) ModelPack.name?.takeIf { it.isNotBlank() } ?: "Мику" else "Мику"

    val onAccent = Color.rgb(11, 13, 13)

    fun compute(): C {
        val base = ModelPack.dominantColor() ?: Color.parseColor("#00E5CC")
        val h = FloatArray(3); Color.colorToHSV(base, h)
        val accent = hsv(h[0], h[1].coerceIn(0.42f, 0.56f), 0.88f)
        val bg = hsv(h[0], 0.07f, 0.075f)
        val card = hsv(h[0], 0.07f, 0.115f)
        val line = hsv(h[0], 0.06f, 0.19f)
        return C(
            accent = accent,
            cardFill = card,
            bg0 = bg, bg1 = bg, bg2 = bg,
            inkDark = hsv(h[0], 0.04f, 0.93f),
            inkMid = hsv(h[0], 0.06f, 0.66f),
            heroFill = card,
            stroke = line,
            heroStroke = line,
            accent2 = accent
        )
    }
}
