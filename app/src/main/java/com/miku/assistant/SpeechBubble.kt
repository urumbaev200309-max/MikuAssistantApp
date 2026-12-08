package com.miku.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.sin

/** Круглая кнопка с нарисованной иконкой (IconArt): пружинка, вибрация, «реакция» иконки на клик. */
class RoundIcon(ctx: Context, private val ic: Ic, private val c1: Int, private val c2: Int, private val px: Int, private val onClick: () -> Unit) : View(ctx) {
    private var pulse = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { isClickable = true }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(px, px)
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { animate().scaleX(0.84f).scaleY(0.84f).setDuration(70).start(); performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
            MotionEvent.ACTION_UP -> {
                animate().scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(OvershootInterpolator(3.2f)).start()
                ValueAnimator.ofFloat(0f, 1f).apply { duration = 600; addUpdateListener { pulse = it.animatedValue as Float; invalidate() }; start() }
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) onClick()
            }
            MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(200).start()
        }
        return true
    }
    override fun onDraw(c: Canvas) {
        val s = px.toFloat(); val r = s / 2f - 2f
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, s, s, Theme.mix(c1, Color.BLACK, 0.5f), Theme.mix(c2, Color.BLACK, 0.6f), Shader.TileMode.CLAMP)
        c.drawCircle(s / 2, s / 2, r, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = Theme.alpha(c1, 0xC0); c.drawCircle(s / 2, s / 2, r, p)
        p.style = Paint.Style.FILL; p.color = Theme.alpha(Color.WHITE, 36); c.drawOval(s / 2 - r * 0.6f, s / 2 - r * 0.9f, s / 2 + r * 0.6f, s / 2 - r * 0.1f, p)
        c.save(); c.translate(s / 2, s / 2); val k = s * 0.27f; c.scale(k, k); IconArt.draw(c, ic, pulse, 0f); c.restore()
    }
}

/** ScrollView, который не вырастает выше maxH (длинные реплики прокручиваются). */
private class CapScroll(ctx: Context) : ScrollView(ctx) {
    var maxH = Int.MAX_VALUE
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
}

/**
 * Реплика Мику: пузырь с хвостиком, который указывает на неё. Бегущий градиент по рамке и пульсирующий
 * индикатор, пока она говорит; имя и цвета — из модели. Стоп/закрыть — нарисованные кнопки.
 */
class SpeechBubbleView(ctx: Context, private val accent: Int, private val accent2: Int, private val fill: Int, title: String,
                       private val onStop: () -> Unit, private val onClose: () -> Unit) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()
    val textView = TextView(ctx)
    private val scroll = CapScroll(ctx)
    private val status = TextView(ctx)
    private val dot = View(ctx)
    private val stopBtn: RoundIcon
    private var tailDown = true
    private var tailX = 0.5f
    private val tailH = dp(11f).toFloat()
    private val radius = dp(22f).toFloat()
    private var phase = 0f
    private var speaking = false
    private var anim: ValueAnimator? = null
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f).toFloat() }
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(7f).toFloat() }
    private val path = Path()
    private val tri = Path()
    private val rect = RectF()
    private val mat = Matrix()
    private var strokeShader: LinearGradient? = null

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        setTail(true, 0.5f)
        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent2) }
        val chip = TextView(ctx).apply {
            text = title; setTextColor(Color.WHITE); textSize = 11f; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.12f
            setPadding(dp(10f), dp(3f), dp(10f), dp(3f)); maxLines = 1
            background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(Theme.alpha(accent, 0x38)); setStroke(dp(1f), Theme.alpha(accent, 0x90)) }
        }
        status.apply { textSize = 11f; setTextColor(Ui.lighten(accent, 0.55f)); setPadding(dp(8f), 0, 0, 0) }
        val bs = dp(30f)
        stopBtn = RoundIcon(ctx, Ic.STOP, accent2, accent, bs) { onStop() }
        val closeBtn = RoundIcon(ctx, Ic.CLOSE, accent, accent2, bs) { onClose() }
        val header = LinearLayout(ctx).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(dot, LayoutParams(dp(9f), dp(9f)).apply { rightMargin = dp(8f) })
            addView(chip)
            addView(status, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(stopBtn, LayoutParams(bs, bs).apply { rightMargin = dp(6f) })
            addView(closeBtn, LayoutParams(bs, bs))
        }
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(View(ctx).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Theme.alpha(accent, 0x90), Theme.alpha(accent2, 0x50), 0)) },
            LayoutParams(LayoutParams.MATCH_PARENT, dp(1.5f)).apply { topMargin = dp(8f); bottomMargin = dp(8f) })
        textView.apply { setTextColor(Color.WHITE); textSize = 14.5f; setLineSpacing(0f, 1.18f) }
        scroll.apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(textView) }
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        textView.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { if (speaking) scroll.post { scroll.scrollTo(0, Int.MAX_VALUE) } }
        })
        setSpeaking(false)
    }

    fun setMaxTextHeight(px: Int) { scroll.maxH = px }

    /** Хвостик: вниз (пузырь над Мику) или вверх (под ней); xFrac — где по ширине она стоит. */
    fun setTail(down: Boolean, xFrac: Float) {
        tailDown = down; tailX = xFrac
        setPadding(dp(18f), dp(14f) + (if (down) 0 else tailH.toInt()), dp(18f), dp(14f) + (if (down) tailH.toInt() else 0))
        invalidate()
    }

    fun setSpeaking(on: Boolean) {
        speaking = on
        status.text = if (on) "говорит…" else "готова ✓"
        stopBtn.visibility = if (on) View.VISIBLE else View.GONE
        if (on) startAnim() else { anim?.cancel(); anim = null; phase = 0f; dot.scaleX = 1f; dot.scaleY = 1f; dot.alpha = 0.55f; invalidate() }
    }

    private fun startAnim() {
        if (anim != null || !isAttachedToWindow) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                val k = 1f + 0.4f * sin(phase * 2f * PI.toFloat() * 2f)
                dot.scaleX = k; dot.scaleY = k; dot.alpha = 1f
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (speaking) startAnim() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); anim?.cancel(); anim = null }

    /** Появление «из хвостика» — как будто реплика вылетает изо рта Мику. */
    fun playIn() {
        pivotX = tailX * width; pivotY = if (tailDown) height.toFloat() else 0f
        scaleX = 0.6f; scaleY = 0.6f; alpha = 0f
        animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(300).setInterpolator(OvershootInterpolator(1.6f)).start()
    }

    fun playOut(end: () -> Unit) {
        pivotX = tailX * width; pivotY = if (tailDown) height.toFloat() else 0f
        animate().scaleX(0.8f).scaleY(0.8f).alpha(0f).setDuration(170).withEndAction(end).start()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val top = Theme.alpha(Theme.mix(fill, accent, 0.16f), 0xF0); val bot = Theme.alpha(fill, 0xF2)
        fillP.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bot, Shader.TileMode.CLAMP)
        strokeShader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(accent, accent2, accent), null, Shader.TileMode.MIRROR)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val inset = dp(3f).toFloat()
        val top = (if (tailDown) 0f else tailH) + inset; val bot = h - (if (tailDown) tailH else 0f) - inset
        rect.set(inset, top, w - inset, bot)
        path.reset(); path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val bw = dp(10f).toFloat()
        val tx = (tailX * w).coerceIn(radius + bw, w - radius - bw)
        tri.reset()
        if (tailDown) { tri.moveTo(tx - bw, bot - 1f); tri.lineTo(tx + dp(3f), h - inset); tri.lineTo(tx + bw, bot - 1f) }
        else { tri.moveTo(tx - bw, top + 1f); tri.lineTo(tx - dp(3f), inset); tri.lineTo(tx + bw, top + 1f) }
        tri.close(); path.op(tri, Path.Op.UNION)
        c.drawPath(path, fillP)
        strokeShader?.let { sh ->
            mat.setTranslate(phase * w * 2f, 0f); sh.setLocalMatrix(mat)
            glowP.shader = sh; glowP.alpha = 0x30; strokeP.shader = sh
            c.drawPath(path, glowP); c.drawPath(path, strokeP)
        }
        super.onDraw(c)
    }
}

/** Строка ввода команды вместо старой большой панели: имя модели, поле, заметка / голос / отправить. */
class CommandBarView(ctx: Context, private val accent: Int, private val accent2: Int, private val fill: Int, title: String,
                     onSend: (String) -> Unit, onVoice: () -> Unit, onNote: (String) -> Unit, onClose: () -> Unit) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()
    val input = android.widget.EditText(ctx)

    init {
        orientation = VERTICAL
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Theme.alpha(Theme.mix(fill, accent, 0.14f), 0xF0), Theme.alpha(fill, 0xF2))).apply {
            cornerRadius = dp(26f).toFloat(); setStroke(dp(2f), Theme.alpha(accent, 0xCC))
        }
        setPadding(dp(16f), dp(12f), dp(16f), dp(14f))
        val bs = dp(32f)
        val chip = TextView(ctx).apply {
            text = "$title • КОМАНДА"; setTextColor(Color.WHITE); textSize = 11f; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.1f
            setPadding(dp(10f), dp(3f), dp(10f), dp(3f))
            background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(Theme.alpha(accent, 0x38)); setStroke(dp(1f), Theme.alpha(accent, 0x90)) }
        }
        val head = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(chip, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(RoundIcon(ctx, Ic.CLOSE, accent, accent2, dp(28f)) { onClose() }, LayoutParams(dp(28f), dp(28f)))
        }
        addView(head, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        input.apply {
            hint = "Напиши команду или вопрос…"; setTextColor(Color.WHITE); setHintTextColor(Theme.alpha(Ui.lighten(accent, 0.6f), 0x99)); textSize = 14.5f
            maxLines = 4; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(Theme.alpha(Color.BLACK, 0x55)); setStroke(dp(1.5f), Theme.alpha(accent, 0x80)) }
            setOnEditorActionListener { _, _, _ -> val t = text.toString().trim(); if (t.isNotEmpty()) onSend(t); true }
        }
        val row = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(input, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(RoundIcon(ctx, Ic.NOTE, accent, accent2, bs) { val t = input.text.toString().trim(); if (t.isNotEmpty()) onNote(t) }, LayoutParams(bs, bs).apply { leftMargin = dp(8f) })
            addView(RoundIcon(ctx, Ic.MIC, accent2, accent, bs) { onVoice() }, LayoutParams(bs, bs).apply { leftMargin = dp(6f) })
            addView(RoundIcon(ctx, Ic.PLAY, accent, accent2, bs) { val t = input.text.toString().trim(); if (t.isNotEmpty()) onSend(t) }, LayoutParams(bs, bs).apply { leftMargin = dp(6f) })
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
    }
}
