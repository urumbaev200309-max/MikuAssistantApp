package com.miku.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.*

/** Круговое меню: кнопки по кольцу вокруг центральной. У каждой — своя нарисованная иконка и своя анимация. */
class RadialMenu(ctx: Context, private val items: List<Item>, private val center: Item, private val accent: Int, private val accent2: Int, private val dark: Int, private val title: String) : LinearLayout(ctx) {
    class Item(val ic: Ic, val label: String, val action: () -> Unit)

    companion object {
        fun sizePx(ctx: Context): Int { val m = ctx.resources.displayMetrics; return min(m.widthPixels * 0.96f, 380f * m.density).toInt() }
    }

    private val d = ctx.resources.displayMetrics.density
    private val S = sizePx(ctx)
    private val b = S * 0.155f
    private val R = S / 2f - b / 2f - 6f * d
    private var t = 0f
    private var running = false
    private var last = 0L
    private val btns = ArrayList<Btn>()
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }

    private val frame = object : FrameLayout(ctx) {
        override fun dispatchDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f
            ringP.style = Paint.Style.FILL
            ringP.shader = RadialGradient(cx, cy, S / 2f, intArrayOf(Theme.alpha(dark, 0xF2), Theme.alpha(dark, 0xD8), Theme.alpha(accent, 0x55)), floatArrayOf(0f, 0.8f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, S / 2f - 2f * d, ringP); ringP.shader = null
            ringP.style = Paint.Style.STROKE; ringP.strokeWidth = 2.2f * d; ringP.color = Theme.alpha(accent, 0xB0)
            c.drawCircle(cx, cy, S / 2f - 2f * d, ringP)
            // вращающееся пунктирное кольцо между центром и кнопками
            ringP.strokeWidth = 1.6f * d; ringP.color = Theme.alpha(accent2, 0x70)
            ringP.pathEffect = DashPathEffect(floatArrayOf(7f * d, 9f * d), t * 40f * d)
            c.drawCircle(cx, cy, R - b * 0.72f, ringP); ringP.pathEffect = null
            // имя агента
            txt.textSize = 13f * d; txt.color = Theme.alpha(Color.WHITE, 230)
            c.drawText(title, cx, cy + b * 1.32f, txt)
            super.dispatchDraw(c)
        }
    }.apply { setWillNotDraw(false) }

    private val tick = object : Choreographer.FrameCallback {
        override fun doFrame(ns: Long) {
            if (!running) return
            if (last != 0L) t += ((ns - last) / 1e9f).coerceAtMost(0.1f)
            last = ns
            frame.invalidate(); btns.forEach { it.t = t; it.invalidate() }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER
        addView(frame, LayoutParams(S, S))
        val n = items.size
        items.forEachIndexed { i, it ->
            val bt = Btn(ctx, it, b.toInt(), accent, accent2, dark) { dismissAnd(it.action) }
            val a = Math.toRadians(-90.0 + i * 360.0 / n)
            val x = S / 2f + (R * cos(a)).toFloat() - b / 2f; val y = S / 2f + (R * sin(a)).toFloat() - b / 2f
            frame.addView(bt, FrameLayout.LayoutParams(b.toInt(), b.toInt()).apply { leftMargin = x.toInt(); topMargin = y.toInt() })
            btns.add(bt)
            // вылет из центра по очереди, с пружинкой
            bt.alpha = 0f; bt.scaleX = 0.2f; bt.scaleY = 0.2f
            bt.translationX = S / 2f - b / 2f - x; bt.translationY = S / 2f - b / 2f - y
            bt.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setStartDelay(40L + i * 28L).setDuration(460).setInterpolator(OvershootInterpolator(1.7f)).start()
        }
        val cb = Btn(ctx, center, (b * 1.3f).toInt(), accent2, accent, dark) { dismissAnd(center.action) }
        frame.addView(cb, FrameLayout.LayoutParams((b * 1.3f).toInt(), (b * 1.3f).toInt(), Gravity.CENTER))
        btns.add(cb)
        cb.scaleX = 0f; cb.scaleY = 0f; cb.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(OvershootInterpolator(2.4f)).start()
    }

    /** Действие запускается чуть позже, чтобы успела проиграться анимация кнопки. */
    private fun dismissAnd(a: () -> Unit) { postDelayed({ a() }, 230L) }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; last = 0L; Choreographer.getInstance().postFrameCallback(tick) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); running = false }

    /** Круглая кнопка: свечение, градиент, волна, иконка (idle + реакция на клик) и подпись. */
    private class Btn(ctx: Context, val item: Item, val size: Int, val c1: Int, val c2: Int, val dark: Int, val onClickDone: () -> Unit) : View(ctx) {
        var t = 0f
        private var pulse = 0f; private var wave = -1f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; textSize = size * 0.155f }
        init { isClickable = true; contentDescription = item.label }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { animate().scaleX(0.86f).scaleY(0.86f).setDuration(70).start(); performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    ValueAnimator.ofFloat(0f, 1f).apply { duration = 520; addUpdateListener { wave = it.animatedValue as Float; if (wave >= 1f) wave = -1f; invalidate() }; start() } }
                MotionEvent.ACTION_UP -> { animate().scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(OvershootInterpolator(3.2f)).start()
                    ValueAnimator.ofFloat(0f, 1f).apply { duration = 700; addUpdateListener { pulse = it.animatedValue as Float }; start() }
                    if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) onClickDone() }
                MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(200).start()
            }
            return true
        }
        override fun onDraw(c: Canvas) {
            val s = size.toFloat(); val cx = s / 2; val cy = s / 2; val r = s / 2f - 3f
            p.style = Paint.Style.FILL
            p.shader = RadialGradient(cx, cy, s / 2f, intArrayOf(Theme.alpha(c1, 0x90), 0), null, Shader.TileMode.CLAMP); c.drawCircle(cx, cy, s / 2f, p)
            p.shader = LinearGradient(0f, 0f, s, s, Theme.mix(c1, Color.BLACK, 0.45f), Theme.mix(c2, dark, 0.55f), Shader.TileMode.CLAMP); c.drawCircle(cx, cy, r * 0.92f, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = Theme.alpha(c1, (170 + 60 * sin(t * 2.2f)).toInt()); c.drawCircle(cx, cy, r * 0.92f, p)
            if (wave >= 0f) { p.color = Theme.alpha(c2, ((1f - wave) * 200).toInt()); p.strokeWidth = 3f; c.drawCircle(cx, cy, r * 0.92f + wave * s * 0.28f, p) }
            // блик
            p.style = Paint.Style.FILL; p.color = Theme.alpha(Color.WHITE, 40); c.drawOval(cx - r * 0.6f, cy - r * 0.85f, cx + r * 0.6f, cy - r * 0.15f, p)
            c.save(); c.translate(cx, cy - s * 0.07f); val k = s * 0.19f; c.scale(k, k)
            IconArt.draw(c, item.ic, pulse, t); c.restore()
            c.drawText(item.label, cx, s * 0.84f, tp)
        }
    }
}
