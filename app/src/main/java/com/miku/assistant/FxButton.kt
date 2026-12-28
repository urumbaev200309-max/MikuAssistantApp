package com.miku.assistant

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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
    private val dotV = View(ctx)
    private val label = TextView(ctx)
    private val chev = Chev(ctx)
    var primary = false
        set(v) { field = v; restyle() }

    var text: String = ""
        set(v) { field = v; applyText(v) }

    private class Chev(ctx: Context) : View(ctx) {
        var tone = Color.rgb(112, 120, 126)
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val path = Path()
        override fun onDraw(c: Canvas) {
            val u = resources.displayMetrics.density
            p.color = tone; p.strokeWidth = 1.6f * u
            val w = width.toFloat(); val h = height.toFloat()
            path.reset(); path.moveTo(w * 0.38f, h * 0.28f); path.lineTo(w * 0.64f, h * 0.5f); path.lineTo(w * 0.38f, h * 0.72f)
            c.drawPath(path, p)
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        minimumHeight = dp(if (compact) 38f else 52f)
        setPadding(dp(if (compact) 12f else 16f), 0, dp(if (compact) 12f else 10f), 0)
        addView(dotV, LayoutParams(dp(8f), dp(8f)).apply { rightMargin = dp(12f) })
        dotV.visibility = View.GONE
        label.apply {
            textSize = if (compact) 13f else 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(8f), 0, dp(8f))
        }
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (!compact) addView(chev, LayoutParams(dp(20f), dp(20f)))
        restyle()
    }

    private fun restyle() {
        val r = dp(if (compact) 10f else 14f).toFloat()
        val base = GradientDrawable().apply { setColor(if (primary) accent else fill); cornerRadius = r; if (!primary) setStroke(dp(1f), Ui.hair(accent)) }
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = r }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(if (primary) 60 else 30, 255, 255, 255)), base, mask)
        label.setTextColor(if (primary) Theme.onAccent else Color.rgb(232, 235, 237))
        chev.visibility = if (primary || compact) View.GONE else View.VISIBLE
    }

    override fun setOnClickListener(l: OnClickListener?) { super.setOnClickListener(l) }

    private fun applyText(v: String) {
        val t = v.trim()
        var icon = ""; var body = t
        val sp = t.indexOf(' ')
        if (sp > 0) {
            val first = t.substring(0, sp)
            if (first.length <= 3 && first.endsWith(".") && first.dropLast(1).all { it.isDigit() }) { icon = first.dropLast(1); body = t.substring(sp + 1).trim() }
            else if (first.none { it.isLetterOrDigit() }) { icon = first; body = t.substring(sp + 1).trim() }
        }
        val tone = when {
            icon.startsWith("✅") -> Color.rgb(104, 196, 150)
            icon.startsWith("⚠") -> Color.rgb(224, 176, 84)
            else -> 0
        }
        if (tone != 0) { dotV.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(tone) }; dotV.visibility = View.VISIBLE } else dotV.visibility = View.GONE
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
