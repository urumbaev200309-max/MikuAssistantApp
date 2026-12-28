package com.miku.assistant

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView

class FxButton(ctx: Context, private val accent: Int, private val fill: Int, private val compact: Boolean = false) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()
    private val tile = Tile(ctx)
    private val label = TextView(ctx)
    private val pill = TextView(ctx)
    private val chev = Chev(ctx)
    var primary = false
        set(v) { field = v; restyle() }

    var text: String = ""
        set(v) { field = v; applyText(v) }

    private inner class Tile(ctx: Context) : View(ctx) {
        var ic: Ic = Ic.GEAR
        var tone: Int = accent
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            p.style = Paint.Style.FILL; p.color = Theme.alpha(tone, 38)
            c.drawRoundRect(RectF(0f, 0f, w, w), w * 0.3f, w * 0.3f, p)
            val k = w * 0.27f
            c.translate(w / 2f, w / 2f); c.scale(k, k)
            IconArt.draw(c, ic, 0f, 0f, tone)
        }
    }

    private class Chev(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Color.rgb(112, 120, 126) }
        private val path = Path()
        override fun onDraw(c: Canvas) {
            p.strokeWidth = 1.6f * resources.displayMetrics.density
            val w = width.toFloat(); val h = height.toFloat()
            path.reset(); path.moveTo(w * 0.38f, h * 0.28f); path.lineTo(w * 0.64f, h * 0.5f); path.lineTo(w * 0.38f, h * 0.72f)
            c.drawPath(path, p)
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        minimumHeight = dp(if (compact) 38f else 58f)
        setPadding(dp(if (compact) 12f else 12f), dp(if (compact) 0f else 8f), dp(if (compact) 12f else 12f), dp(if (compact) 0f else 8f))
        if (!compact) addView(tile, LayoutParams(dp(38f), dp(38f)).apply { rightMargin = dp(14f) })
        label.apply {
            textSize = if (compact) 13f else 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        pill.apply { textSize = 11.5f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(dp(10f), dp(4f), dp(10f), dp(4f)); visibility = View.GONE }
        addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8f) })
        if (!compact) addView(chev, LayoutParams(dp(20f), dp(20f)))
        restyle()
    }

    private fun restyle() {
        val r = dp(if (compact) 10f else 16f).toFloat()
        val base = GradientDrawable().apply { setColor(if (primary) accent else fill); cornerRadius = r }
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = r }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(if (primary) 60 else 30, 255, 255, 255)), base, mask)
        label.setTextColor(if (primary) Theme.onAccent else Color.rgb(232, 235, 237))
        tile.visibility = if (primary) View.GONE else View.VISIBLE
        chev.visibility = if (primary || compact || pill.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (primary) label.gravity = Gravity.CENTER
    }

    override fun setOnClickListener(l: OnClickListener?) { super.setOnClickListener(l) }

    private fun pick(t: String): Ic {
        val s = t.lowercase()
        return when {
            "профил" in s -> Ic.USER
            "календар" in s -> Ic.CAL
            "поверх" in s -> Ic.GRID
            "спец" in s -> Ic.SCAN
            "уведомл" in s -> Ic.BELL
            "api" in s || "ключ" in s -> Ic.KEY
            "энерго" in s -> Ic.TORCH
            "провайдер" in s -> Ic.PLUG
            "режим" in s -> Ic.SWAP
            "голос" in s || "микрофон" in s -> Ic.MIC
            "звук" in s || "писк" in s || "громк" in s -> Ic.SOUND
            "сохран" in s || "бэкап" in s || "резерв" in s -> Ic.SAVE
            "удал" in s || "забыть" in s || "очист" in s -> Ic.TRASH
            "модел" in s || "облик" in s || "персонаж" in s -> Ic.MASK
            "урок" in s -> Ic.BULB
            "файл" in s || "импорт" in s || "загруз" in s -> Ic.FOLDER
            "копир" in s || "промпт" in s -> Ic.COPY
            "провер" in s || "тест" in s -> Ic.CHECK
            "вызвать" in s -> Ic.PLAY
            "убрать" in s || "остановить" in s -> Ic.MOON
            "питани" in s || "ассистент" in s -> Ic.TORCH
            "камер" in s -> Ic.CAMERA
            "истори" in s -> Ic.HISTORY
            "заметк" in s -> Ic.NOTE
            "танц" in s || "музык" in s -> Ic.DANCE
            else -> Ic.GEAR
        }
    }

    private fun applyText(v: String) {
        val t = v.trim()
        var icon = ""; var body = t
        val sp = t.indexOf(' ')
        if (sp > 0) {
            val first = t.substring(0, sp)
            if (first.length <= 3 && first.endsWith(".") && first.dropLast(1).all { it.isDigit() }) { icon = first.dropLast(1); body = t.substring(sp + 1).trim() }
            else if (first.none { it.isLetterOrDigit() }) { icon = first; body = t.substring(sp + 1).trim() }
        }
        val ok = icon.startsWith("✅"); val warn = icon.startsWith("⚠")
        if (ok || warn) {
            body = body.substringBefore(" — нажми")
            val tone = if (ok) Color.rgb(104, 196, 150) else Color.rgb(224, 176, 84)
            pill.text = if (ok) "Готово" else "Включить"
            pill.setTextColor(tone)
            pill.background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(Theme.alpha(tone, 34)) }
            pill.visibility = View.VISIBLE
            tile.tone = tone
        } else { pill.visibility = View.GONE; tile.tone = accent }
        tile.ic = pick(body)
        tile.invalidate()
        restyle()
        label.text = body
    }

    fun playFx() {}

    fun appear(delayMs: Long) {
        alpha = 0f; translationY = dp(6f).toFloat()
        animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
    }

    companion object {
        private var seq = 0
        fun make(ctx: Context, text: String, accent: Int, fill: Int, compact: Boolean = false, animate: Boolean = true, onClick: (FxButton) -> Unit): FxButton =
            FxButton(ctx, accent, fill, compact).also { b ->
                b.text = text
                b.setOnClickListener { onClick(b) }
                if (animate) b.appear(minOf(seq++ * 25L, 250L))
            }

        fun makePrimary(ctx: Context, text: String, accent: Int, onClick: (FxButton) -> Unit): FxButton =
            FxButton(ctx, accent, accent, false).also { b ->
                b.primary = true
                b.text = text
                b.setOnClickListener { onClick(b) }
            }
    }
}
