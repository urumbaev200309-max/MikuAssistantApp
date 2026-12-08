package com.miku.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.*

/** Нижняя плавающая панель вкладок: «капля» плавно скользит, иконка выбранной вкладки оживает. */
class TabBar(ctx: Context, private val tabs: List<Pair<Ic, String>>, private val accent: Int, private val accent2: Int, private val dark: Int, private val onSelect: (Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; textSize = 11f * d }
    private var pos = 0f; private var sel = 0; private var pulse = 0f
    private val t0 = System.nanoTime()

    fun select(i: Int, notify: Boolean = true) {
        if (i == sel && pos == i.toFloat()) return
        sel = i; performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        ValueAnimator.ofFloat(pos, i.toFloat()).apply { duration = 380; interpolator = OvershootInterpolator(1.2f); addUpdateListener { pos = it.animatedValue as Float; invalidate() }; start() }
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 700; addUpdateListener { pulse = it.animatedValue as Float }; start() }
        if (notify) onSelect(i)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) select((e.x / (width / tabs.size)).toInt().coerceIn(0, tabs.size - 1))
        return true
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2f - 2 * d
        val rect = RectF(2 * d, 2 * d, w - 2 * d, h - 2 * d)
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, 0f, 0f, h, Theme.alpha(Ui.lighten(dark, 0.12f), 0xF4), Theme.alpha(dark, 0xF4), Shader.TileMode.CLAMP); c.drawRoundRect(rect, r, r, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.color = Theme.alpha(accent, 0x90); c.drawRoundRect(rect, r, r, p)
        val tw = w / tabs.size; val cx = tw * (pos + 0.5f)
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, h / 2, tw * 0.62f, intArrayOf(Theme.alpha(accent, 0x70), 0), null, Shader.TileMode.CLAMP); c.drawCircle(cx, h / 2, tw * 0.62f, p)
        p.shader = LinearGradient(cx - tw / 2, 0f, cx + tw / 2, h, accent, accent2, Shader.TileMode.CLAMP)
        c.drawRoundRect(cx - tw * 0.44f, 6 * d, cx + tw * 0.44f, h - 6 * d, r, r, p); p.shader = null
        val t = (System.nanoTime() - t0) / 1e9f
        tabs.forEachIndexed { i, (ic, label) ->
            val on = i == sel; val x = tw * (i + 0.5f)
            c.save(); c.translate(x, h * 0.40f); val k = 9.5f * d; c.scale(k, k)
            IconArt.draw(c, ic, if (on) pulse else 0f, if (on) t else 0f); c.restore()
            tp.color = if (on) Color.WHITE else Theme.alpha(Color.WHITE, 150); c.drawText(label, x, h * 0.82f, tp)
        }
        if (isShown) postInvalidateDelayed(40)
    }
}

object ModulesUi {
    private class Badge(ctx: Context, val ic: Ic, val c1: Int, val c2: Int) : View(ctx) {
        var on = false; private var pulse = 0f; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val t0 = System.nanoTime()
        fun burst() { ValueAnimator.ofFloat(0f, 1f).apply { duration = 800; addUpdateListener { pulse = it.animatedValue as Float }; start() } }
        override fun onDraw(c: Canvas) {
            val s = width.toFloat(); val t = (System.nanoTime() - t0) / 1e9f
            p.shader = LinearGradient(0f, 0f, s, s, if (on) c1 else Theme.mix(c1, Color.GRAY, 0.6f), if (on) c2 else Theme.mix(c2, Color.GRAY, 0.7f), Shader.TileMode.CLAMP)
            c.drawRoundRect(0f, 0f, s, s, s * 0.32f, s * 0.32f, p); p.shader = null
            c.save(); c.translate(s / 2, s / 2); val k = s * 0.26f; c.scale(k, k); IconArt.draw(c, ic, pulse, if (on) t else 0f); c.restore()
            if (isShown) postInvalidateDelayed(if (on || pulse in 0.01f..0.99f) 33 else 400)
        }
    }

    fun build(ctx: Context, th: Theme.C, prefs: PrefsManager, importFile: () -> Unit, copyPrompt: () -> Unit, rebuild: () -> Unit): View {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), dp(22f), dp(14f), dp(120f)) }
        col.addView(TextView(ctx).apply { text = "🧩 Модули"; textSize = 26f; setTextColor(th.inkDark); typeface = Typeface.DEFAULT_BOLD })
        col.addView(TextView(ctx).apply { text = "Устанавливай навыки для ${Theme.agentName()}: установленный модуль сразу добавляется в её «мозг». Свои модули можно собрать с ИИ и подключить из .json."
            textSize = 13f; setTextColor(th.inkMid); setPadding(0, dp(4f), 0, dp(14f)) })
        val list = Modules.all(prefs)
        var idx = 0
        for (m in list) {
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = Ui.shape(th.cardFill, if (Modules.isOn(prefs, m.id)) Theme.alpha(th.accent, 0xCC) else th.stroke, dp(22f).toFloat(), 3)
                setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            }
            val badge = Badge(ctx, m.ic, th.accent, th.accent2).apply { on = Modules.isOn(prefs, m.id) }
            card.addView(badge, LinearLayout.LayoutParams(dp(52f), dp(52f)))
            val info = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            info.addView(TextView(ctx).apply { text = m.title + if (m.custom) "  · свой" else ""; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
            info.addView(TextView(ctx).apply { text = m.desc; textSize = 12f; setTextColor(Ui.lighten(th.accent, 0.55f)); setPadding(0, dp(2f), 0, 0) })
            val bar = View(ctx).apply { background = GradientDrawable().apply { setColor(Theme.alpha(th.accent, 0x30)); cornerRadius = dp(3f).toFloat() }; visibility = View.GONE }
            val fillBar = View(ctx).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(th.accent, th.accent2)).apply { cornerRadius = dp(3f).toFloat() } }
            val barBox = android.widget.FrameLayout(ctx).apply { addView(bar, android.widget.FrameLayout.LayoutParams(-1, -1)); addView(fillBar, android.widget.FrameLayout.LayoutParams(0, -1)); visibility = View.GONE }
            info.addView(barBox, LinearLayout.LayoutParams(-1, dp(5f)).apply { topMargin = dp(8f) })
            card.addView(info, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12f); rightMargin = dp(8f) })
            val btn = TextView(ctx).apply { textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(dp(14f), dp(9f), dp(14f), dp(9f)) }
            fun style(on: Boolean) {
                btn.text = if (on) "✓ Установлен" else "Установить"
                btn.setTextColor(if (on) th.accent else Color.WHITE)
                btn.background = if (on) Ui.shape(Theme.alpha(th.accent, 0x22), th.accent, dp(16f).toFloat(), 2)
                    else GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(th.accent, th.accent2)).apply { cornerRadius = dp(16f).toFloat() }
            }
            style(badge.on)
            btn.setOnClickListener {
                if (badge.on) {
                    if (m.custom) { Modules.removeCustom(prefs, m.id); rebuild() }
                    else { Modules.setOn(prefs, m.id, false); badge.on = false; style(false); card.background = Ui.shape(th.cardFill, th.stroke, dp(22f).toFloat(), 3); badge.burst() }
                } else {
                    btn.isEnabled = false; btn.text = "Установка…"; barBox.visibility = View.VISIBLE
                    ValueAnimator.ofFloat(0f, 1f).apply { duration = 900; interpolator = DecelerateInterpolator(); 
                        addUpdateListener { val w = ((barBox.width) * (it.animatedValue as Float)).toInt(); fillBar.layoutParams = fillBar.layoutParams.apply { width = w }; fillBar.requestLayout() }
                        addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) {
                            Modules.setOn(prefs, m.id, true); badge.on = true; badge.burst(); barBox.visibility = View.GONE; btn.isEnabled = true; style(true)
                            card.background = Ui.shape(th.cardFill, Theme.alpha(th.accent, 0xCC), dp(22f).toFloat(), 3); btn.performHapticFeedback(HapticFeedbackConstants.CONFIRM) } })
                        start() }
                }
            }
            card.addView(btn)
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
            card.alpha = 0f; card.translationY = dp(20f).toFloat(); card.animate().alpha(1f).translationY(0f).setStartDelay(idx++ * 55L).setDuration(340).start()
        }
        fun action(txt: String, ic: Ic, c: Int, f: () -> Unit) = FxButton.make(ctx, txt, c, Ui.tint(c, false), false, true) { f() }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) } }
        col.addView(action("➕ Подключить свой модуль (.json)", Ic.PLUG, th.accent2) { importFile() })
        col.addView(action("📋 Промпт: попросить ИИ собрать модуль", Ic.SPARK, th.accent) { copyPrompt() })
        return ScrollView(ctx).apply { addView(col); isVerticalScrollBarEnabled = false }
    }
}
