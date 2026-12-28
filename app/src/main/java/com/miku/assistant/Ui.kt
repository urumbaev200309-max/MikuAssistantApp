package com.miku.assistant

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.MotionEvent
import android.view.View

object Ui {
    fun shape(fill: Int, stroke: Int, radius: Float, strokeW: Int = 2): GradientDrawable =
        GradientDrawable().apply { setColor(fill); if (strokeW > 0) setStroke(2, stroke); cornerRadius = minOf(radius * 0.55f, 44f) }

    fun pressFx(v: View, accent: Int, fill: Int, stroke: Int = accent, radius: Float = 36f) {
        val base = shape(fill, hair(accent), radius)
        val mask = shape(Color.WHITE, Color.WHITE, radius, 0)
        v.background = RippleDrawable(ColorStateList.valueOf(Color.argb(40, 255, 255, 255)), base, mask)
        v.setOnTouchListener { view, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> view.animate().alpha(0.82f).setDuration(60).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().alpha(1f).setDuration(140).start()
            }
            false
        }
    }

    fun lighten(c: Int, t: Float): Int = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * t).toInt(), (Color.green(c) + (255 - Color.green(c)) * t).toInt(), (Color.blue(c) + (255 - Color.blue(c)) * t).toInt())

    fun darken(c: Int, t: Float): Int = Color.rgb((Color.red(c) * (1 - t)).toInt(), (Color.green(c) * (1 - t)).toInt(), (Color.blue(c) * (1 - t)).toInt())

    fun tint(accent: Int, strong: Boolean = false): Int {
        val h = FloatArray(3); Color.colorToHSV(accent, h)
        return Color.HSVToColor(0xFF, floatArrayOf(h[0], 0.08f, if (strong) 0.17f else 0.125f))
    }

    fun hair(accent: Int): Int {
        val h = FloatArray(3); Color.colorToHSV(accent, h)
        return Color.HSVToColor(0xFF, floatArrayOf(h[0], 0.07f, 0.21f))
    }
}
