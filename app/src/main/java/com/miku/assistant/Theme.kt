package com.miku.assistant

import android.graphics.Color

/** Цветовая гамма приложения берётся из текущей модели Мику (или стандартная бирюзовая). */
object Theme {
    class C(val accent: Int, val cardFill: Int, val bg0: Int, val bg1: Int, val bg2: Int, val inkDark: Int, val inkMid: Int, val heroFill: Int, val stroke: Int, val heroStroke: Int, val accent2: Int)

    private fun hsv(h: Float, s: Float, v: Float) = Color.HSVToColor(floatArrayOf(h, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
    fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
    fun alpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    fun agentName(): String = if (ModelPack.active) ModelPack.name?.takeIf { it.isNotBlank() } ?: "Мику" else "Мику"

    fun compute(): C {
        val base = ModelPack.dominantColor() ?: Color.parseColor("#00E5CC")
        val h = FloatArray(3); Color.colorToHSV(base, h)
        val s = h[1].coerceIn(0.45f, 1f)
        val accent = hsv(h[0], s, 0.95f)
        return C(
            accent = accent,
            cardFill = alpha(hsv(h[0], minOf(s, 0.8f), 0.22f), 0xD9),
            bg0 = hsv(h[0], s * 0.85f, 0.95f),
            bg1 = mix(accent, Color.WHITE, 0.62f),
            bg2 = mix(accent, Color.WHITE, 0.94f),
            inkDark = hsv(h[0], 0.7f, 0.22f),
            inkMid = hsv(h[0], 0.65f, 0.30f),
            heroFill = alpha(hsv(h[0], 0.7f, 0.20f), 0xE6),
            stroke = alpha(accent, 0x44),
            heroStroke = alpha(accent, 0x66),
            accent2 = hsv((h[0] + 45f) % 360f, s, 0.98f)
        )
    }
}
