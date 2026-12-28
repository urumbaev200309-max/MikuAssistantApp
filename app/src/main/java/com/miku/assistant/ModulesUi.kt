package com.miku.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

class IconView(ctx: Context, private val ic: Ic, private val tone: Int, private val sizeDp: Float) : View(ctx) {
    override fun onMeasure(w: Int, h: Int) { val s = (sizeDp * resources.displayMetrics.density).toInt(); setMeasuredDimension(s, s) }
    override fun onDraw(c: Canvas) {
        val k = width / 2f * 0.72f
        c.translate(width / 2f, height / 2f); c.scale(k, k)
        IconArt.draw(c, ic, 0f, 0f, tone)
    }
}

class TabBar(ctx: Context, private val tabs: List<Pair<Ic, String>>, private val accent: Int, private val accent2: Int, private val dark: Int, private val onSelect: (Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); textSize = 11f * d }
    private val muted = Color.rgb(118, 126, 132)
    private var pos = 0f; private var sel = 0

    fun select(i: Int, notify: Boolean = true) {
        if (i == sel && pos == i.toFloat()) return
        sel = i
        ValueAnimator.ofFloat(pos, i.toFloat()).apply { duration = 220; interpolator = DecelerateInterpolator(); addUpdateListener { pos = it.animatedValue as Float; invalidate() }; start() }
        if (notify) onSelect(i)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) select((e.x / (width / tabs.size)).toInt().coerceIn(0, tabs.size - 1))
        return true
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(dark)
        p.style = Paint.Style.FILL; p.color = Theme.alpha(Color.WHITE, 22); c.drawRect(0f, 0f, w, d, p)
        val tw = w / tabs.size; val cx = tw * (pos + 0.5f)
        p.color = Theme.alpha(accent, 40); c.drawRoundRect(cx - 30 * d, h * 0.38f - 16 * d, cx + 30 * d, h * 0.38f + 16 * d, 16 * d, 16 * d, p)
        tabs.forEachIndexed { i, (ic, label) ->
            val x = tw * (i + 0.5f)
            val prox = (1f - abs(pos - i)).coerceIn(0f, 1f)
            val col = Theme.mix(muted, accent, prox)
            c.save(); c.translate(x, h * 0.38f); val k = 10f * d; c.scale(k, k)
            IconArt.draw(c, ic, 0f, 0f, col); c.restore()
            tp.color = col; c.drawText(label, x, h * 0.84f, tp)
        }
    }
}

object ModulesUi {
    fun build(ctx: Context, th: Theme.C, prefs: PrefsManager, importFile: () -> Unit, rebuild: () -> Unit): View {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20f), dp(32f), dp(20f), dp(110f)) }
        col.addView(TextView(ctx).apply { text = "Модули"; textSize = 28f; setTextColor(th.inkDark); typeface = medium })
        col.addView(TextView(ctx).apply { text = "Движки и навыки, которые Мику вызывает сама."; textSize = 13.5f; setTextColor(th.inkMid); setPadding(0, dp(6f), 0, dp(20f)) })

        fun toggle(m: Modules.M) {
            if (Modules.isOn(prefs, m.id)) {
                if (m.custom) Modules.removeCustom(prefs, m.id) else Modules.setOn(prefs, m.id, false)
                android.widget.Toast.makeText(ctx, "Отключён: ${m.title}", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                Modules.setOn(prefs, m.id, true)
                val warn = if (m.id == "chess" && !Engines.hasStockfish(ctx)) "\nВ этой сборке нет файла Stockfish — собери APK через GitHub Actions (см. README_ENGINE.md)." else ""
                android.widget.Toast.makeText(ctx, "Включён: ${m.title}$warn", android.widget.Toast.LENGTH_LONG).show()
            }
            rebuild()
        }

        fun chip(on: Boolean) = TextView(ctx).apply {
            text = if (on) "Включён" else "Добавить"; textSize = 12f; typeface = medium
            setTextColor(if (on) th.accent else th.inkMid)
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            background = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); if (on) setColor(Theme.alpha(th.accent, 40)) else setStroke(dp(1f), th.stroke) }
        }

        fun row(m: Modules.M): View {
            val on = Modules.isOn(prefs, m.id)
            val r = dp(18f).toFloat()
            val base = GradientDrawable().apply { setColor(if (on) Theme.mix(th.cardFill, th.accent, 0.10f) else th.cardFill); cornerRadius = r }
            val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = r }
            val icBox = LinearLayout(ctx).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(Theme.alpha(th.accent, if (on) 46 else 24)); cornerRadius = dp(13f).toFloat() }
                addView(IconView(ctx, m.ic, th.accent, 24f))
            }
            val txt = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply { text = m.title; textSize = 15f; setTextColor(th.inkDark); typeface = medium })
                addView(TextView(ctx).apply { text = m.desc; textSize = 12.5f; setTextColor(th.inkMid); maxLines = 3; setLineSpacing(0f, 1.1f); setPadding(0, dp(3f), 0, 0) })
            }
            return LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isClickable = true
                setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
                background = RippleDrawable(ColorStateList.valueOf(Color.argb(28, 255, 255, 255)), base, mask)
                addView(icBox, LinearLayout.LayoutParams(dp(44f), dp(44f)))
                addView(txt, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(14f); rightMargin = dp(10f) })
                addView(chip(on))
                setOnClickListener { toggle(m) }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) }
            }
        }

        fun section(title: String) = TextView(ctx).apply { text = title; textSize = 12f; setTextColor(th.inkMid); typeface = medium; letterSpacing = 0.04f; setPadding(dp(2f), dp(8f), 0, dp(10f)) }

        val list = Modules.all(prefs)
        val on = list.filter { Modules.isOn(prefs, it.id) }
        val off = list.filter { !Modules.isOn(prefs, it.id) }
        if (on.isNotEmpty()) { col.addView(section("Включены")); on.forEach { col.addView(row(it)) } }
        if (off.isNotEmpty()) { col.addView(section("Доступны")); off.forEach { col.addView(row(it)) } }
        col.addView(FxButton.make(ctx, "Добавить из файла (.json)", th.accent, Ui.tint(th.accent, false), false, false) { importFile() }
            .apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14f) } })
        return ScrollView(ctx).apply { addView(col); isVerticalScrollBarEnabled = false }
    }
}
