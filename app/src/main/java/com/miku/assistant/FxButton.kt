package com.miku.assistant

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.*
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Кнопка со своим дизайном: градиент, круглый значок-бейдж, стрелка, волна от пальца,
 * блик, «пружинка» при нажатии и СВОЯ анимация значка для каждой кнопки.
 */
class FxButton(ctx: Context, private val accent: Int, private val fill: Int, private val compact: Boolean = false) : LinearLayout(ctx) {
    enum class Fx { BOUNCE, SPIN, SHAKE, PULSE, WOBBLE, POP }

    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()
    private val badge = TextView(ctx)
    private val label = TextView(ctx)
    private val arrow = TextView(ctx)
    private var fx = Fx.BOUNCE
    private var shine = -1f
    private var rippleT = -1f
    private var rx = 0f
    private var ry = 0f
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val rect = RectF()
    private val radius = dp(if (compact) 14f else 20f).toFloat()

    var text: String = ""
        set(v) { field = v; applyText(v) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        setWillNotDraw(false)
        val padH = dp(if (compact) 8f else 14f); val padV = dp(if (compact) 6f else 10f)
        setPadding(padH, padV, padH, padV)
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Ui.lighten(fill, 0.14f), fill)).apply {
            cornerRadius = radius
            setStroke(dp(1.5f), Color.argb(0xB0, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }
        val bs = dp(if (compact) 26f else 38f)
        badge.apply {
            gravity = Gravity.CENTER
            textSize = if (compact) 13f else 18f
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.lighten(accent, 0.25f), Ui.darken(accent, 0.55f))).apply { shape = GradientDrawable.OVAL }
        }
        addView(badge, LayoutParams(bs, bs))
        label.apply {
            setTextColor(Color.WHITE); textSize = if (compact) 12f else 14.5f
            typeface = Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(if (compact) 6f else 12f) })
        if (!compact) {
            arrow.apply { this.text = "›"; setTextColor(accent); textSize = 24f; typeface = Typeface.DEFAULT_BOLD }
            addView(arrow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6f) })
        }
        setOnTouchListener { v, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    rx = ev.x; ry = ev.y; startRipple()
                    v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start()
                    arrow.animate().translationX(dp(5f).toFloat()).setDuration(120).start()
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2.6f)).start()
                    arrow.animate().translationX(0f).setDuration(220).start()
                }
            }
            false
        }
    }

    override fun setOnClickListener(l: OnClickListener?) {
        super.setOnClickListener { v -> playFx(); startShine(); l?.onClick(v) }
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
        if (icon.isEmpty()) icon = when {
            t.startsWith("Режим") -> "🎚"; t.startsWith("Провайдер") -> "🔌"
            t.startsWith("Энерго") -> "🔋"; else -> "✦"
        }
        badge.text = icon; label.text = body
        fx = when (icon) {
            "▶" -> Fx.POP; "⏹", "🗑", "✖" -> Fx.SHAKE; "🎬", "💃", "⏱", "🎭" -> Fx.SPIN
            "🎤", "🎧", "🩺", "🧠" -> Fx.PULSE; "🔔", "🔦", "📷" -> Fx.WOBBLE; "💾", "✅", "✨" -> Fx.POP
            else -> Fx.values()[abs(icon.hashCode()) % Fx.values().size]
        }
    }

    /** Своя анимация значка — зависит от кнопки. */
    fun playFx() {
        badge.animate().cancel(); badge.rotation = 0f; badge.translationX = 0f; badge.translationY = 0f; badge.scaleX = 1f; badge.scaleY = 1f
        when (fx) {
            Fx.BOUNCE -> ObjectAnimator.ofFloat(badge, "translationY", 0f, -dp(10f).toFloat(), 0f).apply { duration = 480; interpolator = BounceInterpolator() }
            Fx.SPIN -> ObjectAnimator.ofFloat(badge, "rotation", 0f, 360f).apply { duration = 560; interpolator = DecelerateInterpolator() }
            Fx.SHAKE -> ObjectAnimator.ofFloat(badge, "translationX", 0f, -dp(5f).toFloat(), dp(5f).toFloat(), -dp(3f).toFloat(), dp(3f).toFloat(), 0f).apply { duration = 380 }
            Fx.WOBBLE -> ObjectAnimator.ofFloat(badge, "rotation", 0f, -22f, 18f, -12f, 8f, 0f).apply { duration = 520 }
            Fx.PULSE -> ObjectAnimator.ofPropertyValuesHolder(badge, PropertyValuesHolder.ofFloat("scaleX", 1f, 1.4f, 1f), PropertyValuesHolder.ofFloat("scaleY", 1f, 1.4f, 1f)).apply { duration = 420; interpolator = OvershootInterpolator(2f) }
            Fx.POP -> ObjectAnimator.ofPropertyValuesHolder(badge, PropertyValuesHolder.ofFloat("scaleX", 1f, 0.55f, 1.3f, 1f), PropertyValuesHolder.ofFloat("scaleY", 1f, 0.55f, 1.3f, 1f)).apply { duration = 440 }
        }.start()
    }

    /** Плавное появление (каскадом). */
    fun appear(delayMs: Long) {
        alpha = 0f; translationY = dp(18f).toFloat()
        animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(340).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun startShine() {
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 520; addUpdateListener { shine = it.animatedValue as Float; invalidate() }; addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { shine = -1f; invalidate() } }) }.start()
    }

    private fun startRipple() {
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 480; addUpdateListener { rippleT = it.animatedValue as Float; invalidate() }; addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { rippleT = -1f; invalidate() } }) }.start()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (shine < 0f && rippleT < 0f) return
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        clip.reset(); clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save(); canvas.clipPath(clip)
        if (rippleT >= 0f) {
            val maxR = hypot(width.toFloat(), height.toFloat())
            ripplePaint.color = Color.argb(((1f - rippleT) * 90).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawCircle(rx, ry, maxR * rippleT, ripplePaint)
        }
        if (shine >= 0f) {
            val bw = width * 0.30f
            shinePaint.shader = LinearGradient(0f, 0f, bw, 0f, intArrayOf(0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            canvas.translate(shine * (width + bw * 2) - bw, 0f); canvas.skew(-0.35f, 0f)
            canvas.drawRect(0f, 0f, bw, height.toFloat(), shinePaint)
        }
        canvas.restore()
    }

    companion object {
        private var seq = 0
        fun make(ctx: Context, text: String, accent: Int, fill: Int, compact: Boolean = false, animate: Boolean = true, onClick: (FxButton) -> Unit): FxButton =
            FxButton(ctx, accent, fill, compact).also { b ->
                b.text = text
                b.setOnClickListener { onClick(b) }
                if (animate) b.appear(minOf(seq++ * 40L, 480L))
            }
    }
}
