package com.miku.assistant

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator

/** Общие эффекты нажатия: рябь, «пружинка», мягкая вибрация. */
object Ui {
    fun shape(fill: Int, stroke: Int, radius: Float, strokeW: Int = 2): GradientDrawable =
        GradientDrawable().apply { setColor(fill); setStroke(strokeW, stroke); cornerRadius = radius }

    /** Делает любую вьюху приятной при нажатии: ripple + сжатие с пружинкой + haptic. */
    fun pressFx(v: View, accent: Int, fill: Int, stroke: Int = accent, radius: Float = 36f) {
        val base = shape(fill, stroke, radius)
        val mask = shape(Color.WHITE, Color.WHITE, radius, 0)
        v.background = RippleDrawable(ColorStateList.valueOf(Color.argb(90, Color.red(accent), Color.green(accent), Color.blue(accent))), base, mask)
        v.setOnTouchListener { view, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    view.animate().scaleX(0.94f).scaleY(0.94f).alpha(0.92f).setDuration(80).start()
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).setInterpolator(OvershootInterpolator(2.2f)).start()
            }
            false
        }
    }

    fun lighten(c: Int, t: Float): Int = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * t).toInt(), (Color.green(c) + (255 - Color.green(c)) * t).toInt(), (Color.blue(c) + (255 - Color.blue(c)) * t).toInt())

    fun darken(c: Int, t: Float): Int = Color.rgb((Color.red(c) * (1 - t)).toInt(), (Color.green(c) * (1 - t)).toInt(), (Color.blue(c) * (1 - t)).toInt())

    /** Тёмная заливка кнопки в оттенке акцента. */
    fun tint(accent: Int, strong: Boolean = false): Int {
        val h = FloatArray(3); Color.colorToHSV(accent, h)
        return Color.HSVToColor(0xF0, floatArrayOf(h[0], minOf(h[1], 0.85f), if (strong) 0.42f else 0.24f))
    }
}
