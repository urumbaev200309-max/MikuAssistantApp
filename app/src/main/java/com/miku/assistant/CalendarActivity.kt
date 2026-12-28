package com.miku.assistant

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import com.miku.assistant.MikuCal.hatsEnabled
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PixelIconView(ctx: Context, private val name: String, private val color: Int, private val px: Float) : View(ctx) {
    private val p = Paint().apply { this.color = this@PixelIconView.color }
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension((px * 7).toInt() + 2, (px * 7).toInt() + 2) }
    override fun onDraw(c: Canvas) { PixelIcons.draw(c, name, 1f, 1f, px, p) }
}

class MikuCalendarView(ctx: Context, private val th: Theme.C) : View(ctx) {
    var onPick: ((Int, Int, Int) -> Unit)? = null
    private val d = resources.displayMetrics.density
    private val today = Calendar.getInstance()
    var ym = today.get(Calendar.YEAR) * 12 + today.get(Calendar.MONTH)
    var selY = today.get(Calendar.YEAR); var selM = today.get(Calendar.MONTH) + 1; var selD = today.get(Calendar.DAY_OF_MONTH)
    private val pink = Color.parseColor("#FF4D8D")
    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = mono; textAlign = Paint.Align.CENTER }
    private val pixel = Paint()
    private var fromYm = ym; private var dir = 0; private var slideT = 1f
    private var popT = 1f
    private var downX = 0f; private var downY = 0f
    private val months = listOf("ЯНВАРЬ", "ФЕВРАЛЬ", "МАРТ", "АПРЕЛЬ", "МАЙ", "ИЮНЬ", "ИЮЛЬ", "АВГУСТ", "СЕНТЯБРЬ", "ОКТЯБРЬ", "НОЯБРЬ", "ДЕКАБРЬ")
    private val wd = listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ", "ВС")
    private fun dp(v: Float) = v * d
    private val pad get() = dp(14f)
    private val gap get() = dp(5f)
    private val headH get() = dp(60f)
    private val wdH get() = dp(26f)
    private val cell get() = (width - pad * 2 - gap * 6) / 7f

    override fun onMeasure(w: Int, h: Int) {
        val ww = MeasureSpec.getSize(w)
        val c = (ww - pad * 2 - gap * 6) / 7f
        setMeasuredDimension(ww, (headH + wdH + c * 6 + gap * 5 + pad).toInt())
    }

    fun shift(delta: Int) {
        fromYm = ym; ym += delta; dir = delta; slideT = 0f
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 260; interpolator = DecelerateInterpolator(); addUpdateListener { slideT = it.animatedValue as Float; invalidate() } }.start()
    }

    fun select(y: Int, m: Int, dd: Int) {
        selY = y; selM = m; selD = dd; onPick?.invoke(y, m, dd)
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 320; addUpdateListener { popT = it.animatedValue as Float; invalidate() } }.start()
    }

    override fun onDraw(c: Canvas) {
        val bg = Paint().apply { color = th.cardFill }
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(26f), dp(26f), bg)
        stroke.color = th.heroStroke; stroke.strokeWidth = dp(2f)
        c.drawRoundRect(dp(1f), dp(1f), width - dp(1f), height - dp(1f), dp(26f), dp(26f), stroke)
        drawHeader(c)
        val top = headH
        txt.textSize = dp(11f)
        for (i in 0..6) {
            txt.color = if (i >= 5) pink else Color.argb(150, 255, 255, 255)
            c.drawText(wd[i], pad + i * (cell + gap) + cell / 2, top + dp(16f), txt)
        }
        c.save()
        c.clipRect(0f, top + wdH - dp(4f), width.toFloat(), height.toFloat())
        if (slideT < 1f) {
            val w = width.toFloat()
            drawMonth(c, fromYm, -dir * slideT * w)
            drawMonth(c, ym, dir * (1f - slideT) * w)
        } else drawMonth(c, ym, 0f)
        c.restore()
    }

    private fun drawHeader(c: Canvas) {
        pixel.color = th.accent
        val px = dp(3.2f)
        PixelIcons.draw(c, "left", pad + dp(2f), headH / 2 - px * 3.5f, px, pixel)
        PixelIcons.draw(c, "right", width - pad - dp(2f) - px * 4, headH / 2 - px * 3.5f, px, pixel)
        txt.color = Color.WHITE; txt.textSize = dp(21f); txt.letterSpacing = 0.14f
        c.drawText(months[ym % 12], width / 2f, headH / 2 + dp(4f), txt)
        txt.letterSpacing = 0f; txt.color = th.accent; txt.textSize = dp(12f)
        c.drawText((ym / 12).toString(), width / 2f, headH / 2 + dp(22f), txt)
    }

    private fun drawMonth(c: Canvas, idx: Int, ox: Float) {
        val y = idx / 12; val m0 = idx % 12
        val k = Calendar.getInstance().apply { clear(); set(y, m0, 1) }
        val first = (k.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val days = k.getActualMaximum(Calendar.DAY_OF_MONTH)
        val prevDays = Calendar.getInstance().apply { clear(); set(y, m0, 1); add(Calendar.DAY_OF_YEAR, -1) }.get(Calendar.DAY_OF_MONTH)
        val ctx = context
        val cs = cell
        var blink = false
        for (r in 0..5) for (col in 0..6) {
            val n = r * 7 + col - first + 1
            val inM = n in 1..days
            val cy: Int; val cm: Int; val cd: Int
            when {
                n < 1 -> { cd = prevDays + n; cm = if (m0 == 0) 12 else m0; cy = if (m0 == 0) y - 1 else y }
                n > days -> { cd = n - days; cm = if (m0 == 11) 1 else m0 + 2; cy = if (m0 == 11) y + 1 else y }
                else -> { cd = n; cm = m0 + 1; cy = y }
            }
            val l = ox + pad + col * (cs + gap); val t = headH + wdH + r * (cs + gap)
            val isToday = cy == today.get(Calendar.YEAR) && cm == today.get(Calendar.MONTH) + 1 && cd == today.get(Calendar.DAY_OF_MONTH)
            val sel = cy == selY && cm == selM && cd == selD
            val sc = if (sel) 1f + 0.10f * sin(PI.toFloat() * popT) else 1f
            c.save(); c.scale(sc, sc, l + cs / 2, t + cs / 2)
            val rect = RectF(l, t, l + cs, t + cs)
            fill.color = when { isToday -> th.accent; col >= 5 -> Color.argb(if (inM) 30 else 12, 255, 77, 141); else -> Color.argb(if (inM) 26 else 10, 255, 255, 255) }
            c.drawRoundRect(rect, dp(11f), dp(11f), fill)
            if (sel) { stroke.color = pink; stroke.strokeWidth = dp(2.6f); c.drawRoundRect(rect, dp(11f), dp(11f), stroke) }
            txt.textSize = dp(15f)
            txt.color = if (isToday) th.inkDark else Color.argb(if (inM) 255 else 70, 255, 255, 255)
            c.drawText(cd.toString(), rect.centerX(), rect.centerY() + dp(5f), txt)
            if (inM) {
                MikuCal.holidaysOn(cm, cd).firstOrNull()?.let {
                    pixel.color = if (isToday) th.inkDark else th.accent2
                    PixelIcons.draw(c, it.icon, rect.right - dp(15f), rect.top + dp(4f), dp(1.7f), pixel)
                }
                val ev = MikuCal.eventsOn(ctx, cm, cd, cy)
                if (ev.isNotEmpty()) {
                    fill.color = if (ev.any { it.kind != "event" }) pink else (if (isToday) th.inkDark else th.accent)
                    c.drawRoundRect(rect.centerX() - dp(7f), rect.bottom - dp(7f), rect.centerX() + dp(7f), rect.bottom - dp(4f), dp(2f), dp(2f), fill)
                }
            }
            if (isToday && ox == 0f) {
                blink = true
                val s = (System.currentTimeMillis() / 380 % 3).toInt()
                pixel.color = Color.WHITE
                val px = dp(2f)
                val sx = if (s == 0) rect.left + dp(3f) else if (s == 1) rect.right - dp(9f) else rect.left + dp(3f)
                val sy = if (s == 2) rect.bottom - dp(9f) else rect.top + dp(3f)
                c.drawRect(sx + px, sy, sx + 2 * px, sy + 3 * px, pixel); c.drawRect(sx, sy + px, sx + 3 * px, sy + 2 * px, pixel)
            }
            c.restore()
        }
        if (blink) postInvalidateDelayed(160)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; return true }
            MotionEvent.ACTION_UP -> {
                val dx = e.x - downX; val dy = e.y - downY
                if (abs(dx) > dp(48f) && abs(dx) > abs(dy)) { shift(if (dx < 0) 1 else -1); return true }
                if (e.y < headH) { if (e.x < width * 0.28f) shift(-1) else if (e.x > width * 0.72f) shift(1); return true }
                val cs = cell
                val col = ((e.x - pad) / (cs + gap)).toInt(); val row = ((e.y - headH - wdH) / (cs + gap)).toInt()
                if (col in 0..6 && row in 0..5) {
                    val y = ym / 12; val m0 = ym % 12
                    val k = Calendar.getInstance().apply { clear(); set(y, m0, 1) }
                    val n = row * 7 + col - ((k.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1
                    k.add(Calendar.DAY_OF_MONTH, n - 1)
                    select(k.get(Calendar.YEAR), k.get(Calendar.MONTH) + 1, k.get(Calendar.DAY_OF_MONTH))
                    if (k.get(Calendar.MONTH) != m0) { ym = k.get(Calendar.YEAR) * 12 + k.get(Calendar.MONTH); invalidate() }
                }
                return true
            }
        }
        return true
    }
}

class CalendarActivity : Activity() {
    private lateinit var th: Theme.C
    private lateinit var cal: MikuCalendarView
    private lateinit var heroText: TextView
    private lateinit var dayBox: LinearLayout
    private lateinit var upBox: LinearLayout
    private var anim: MikuAnimator? = null
    private val h = Handler(Looper.getMainLooper())
    private val pink = Color.parseColor("#FF4D8D")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val dayNames = listOf("воскресенье", "понедельник", "вторник", "среда", "четверг", "пятница", "суббота")
    private val monthsGen = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ModelPack.load(this)
        th = Theme.compute()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(34), dp(16), dp(28)) }
        setContentView(ScrollView(this).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(th.bg0, th.bg1, th.bg2))
            addView(root)
        })
        val back = TextView(this).apply {
            text = "←  назад"; setTextColor(Color.WHITE); textSize = 14f; typeface = Typeface.MONOSPACE; setPadding(dp(18), dp(10), dp(18), dp(10))
            Ui.pressFx(this, th.accent, th.cardFill, th.accent, 36f); setOnClickListener { finish() }
        }
        root.addView(back, LinearLayout.LayoutParams(-2, -2))

        val img = ImageView(this)
        anim = MikuAnimator(img).also { it.minFrameMs = 33L; it.play("idle") }
        heroText = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f; setLineSpacing(0f, 1.15f); setPadding(dp(14), dp(12), dp(14), dp(12)); background = Ui.shape(Color.argb(40, 255, 255, 255), th.heroStroke, dp(6).toFloat(), 2) }
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.shape(th.cardFill, th.heroStroke, dp(26).toFloat(), 3)
            setPadding(dp(10), dp(8), dp(14), dp(8))
            addView(img, LinearLayout.LayoutParams(dp(104), dp(104)))
            addView(heroText, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        cal = MikuCalendarView(this, th)
        cal.onPick = { _, _, _ -> refresh(true) }
        root.addView(cal, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        dayBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(card(dayBox))
        upBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(card(upBox))

        val sw = Switch(this).apply {
            text = "Праздничные шапки (Новый год, дни рождения)"; setTextColor(Color.WHITE); textSize = 13f
            isChecked = hatsEnabled
            setOnCheckedChangeListener { _, v -> hatsEnabled = v }
        }
        root.addView(card(sw))
        refresh(false)
    }

    private fun card(v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.shape(th.cardFill, th.heroStroke, dp(22).toFloat(), 3)
        setPadding(dp(16), dp(12), dp(16), dp(14))
        addView(v)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    }

    private fun label(t: String, size: Float = 14f, color: Int = Color.WHITE, mono: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); setPadding(0, dp(3), 0, dp(3)); if (mono) typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private fun row(icon: String, color: Int, text: String, onDelete: (() -> Unit)? = null) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(5), 0, dp(5))
        addView(PixelIconView(this@CalendarActivity, icon, color, dp(2).toFloat()))
        addView(label(text, 14f).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        if (onDelete != null) addView(TextView(this@CalendarActivity).apply { this.text = "×"; textSize = 22f; setTextColor(pink); setPadding(dp(14), 0, dp(6), 0); setOnClickListener { onDelete() } })
    }

    private fun chip(icon: String, text: String, onClick: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(9), dp(14), dp(9))
        Ui.pressFx(this, th.accent, Color.argb(30, 255, 255, 255), th.accent, 30f)
        addView(PixelIconView(this@CalendarActivity, icon, th.accent, dp(2).toFloat()))
        addView(label(text, 12.5f).apply { setPadding(dp(8), 0, 0, 0) })
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8); topMargin = dp(8) }
    }

    private fun playFor(id: String, ms: Long) {
        anim?.play(id, true)
        h.postDelayed({ anim?.play("idle", true) }, ms)
    }

    private fun refresh(picked: Boolean) {
        val y = cal.selY; val m = cal.selM; val d = cal.selD
        val k = Calendar.getInstance().apply { clear(); set(y, m - 1, d) }
        val hol = MikuCal.holidaysOn(m, d)
        val ev = MikuCal.eventsOn(this, m, d, y)
        val now = Calendar.getInstance()
        val isToday = now.get(Calendar.YEAR) == y && now.get(Calendar.MONTH) + 1 == m && now.get(Calendar.DAY_OF_MONTH) == d
        heroText.text = when {
            hol.isNotEmpty() -> hol[0].msg
            ev.isNotEmpty() -> ev[0].title + (if (isToday) " — сегодня!" else "")
            isToday -> "Сегодня обычный день. Но можно сделать его особенным."
            else -> "Выбери день — я запомню всё важное и поздравлю вовремя."
        }
        if (picked) when {
            ev.any { it.kind != "event" } -> playFor("love", 2600)
            hol.isNotEmpty() -> playFor(if (hol[0].icon == "note") "dance" else "sparkle", 2600)
            ev.isNotEmpty() -> playFor("wave", 1800)
        }
        dayBox.removeAllViews()
        dayBox.addView(label("$d ${monthsGen[m - 1]}", 18f, Color.WHITE, true))
        dayBox.addView(label(dayNames[k.get(Calendar.DAY_OF_WEEK) - 1] + if (isToday) " · сегодня" else "", 12f, th.accent))
        hol.forEach { dayBox.addView(row(it.icon, th.accent2, it.name)) }
        ev.forEach { e -> dayBox.addView(row(if (e.kind == "event") "flag" else "cake", pink, e.title) { MikuCal.remove(this, e.id); cal.invalidate(); refresh(false) }) }
        if (hol.isEmpty() && ev.isEmpty()) dayBox.addView(label("Здесь пока пусто", 13f, Color.argb(150, 255, 255, 255)))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val wrap = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
        chips.addView(chip("cake", "мой день рождения") { addDialog("me") })
        chips.addView(chip("gift", "чей-то день рождения") { addDialog("bday") })
        chips.addView(chip("star", "праздник / событие") { addDialog("event") })
        dayBox.addView(wrap)

        upBox.removeAllViews()
        upBox.addView(label("Скоро", 15f, Color.WHITE, true))
        val up = MikuCal.upcoming(this)
        if (up.isEmpty()) upBox.addView(label("Ближайшие два месяца без праздников", 13f, Color.argb(150, 255, 255, 255)))
        up.forEach { (days, name, icon) -> upBox.addView(row(icon, th.accent, name + "  ·  " + (if (days == 1) "завтра" else "через $days дн."))) }
        cal.invalidate()
    }

    private fun addDialog(kind: String) {
        val et = EditText(this).apply { hint = if (kind == "bday") "Чей день рождения?" else "Название"; setSingleLine(true) }
        val cb = CheckBox(this).apply { text = "Повторять каждый год"; isChecked = kind != "event" }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), 0) }
        if (kind != "me") box.addView(et)
        box.addView(cb)
        AlertDialog.Builder(this).setTitle(when (kind) { "me" -> "Мой день рождения"; "bday" -> "День рождения"; else -> "Новое событие" }).setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val title = if (kind == "me") "Мой день рождения" else et.text.toString().trim().ifBlank { "Без названия" }
                MikuCal.add(this, UserEvent(System.currentTimeMillis().toString(), title, kind, cal.selM, cal.selD, if (cb.isChecked) 0 else cal.selY))
                refresh(false)
                Toast.makeText(this, "Запомнила! Поздравлю в этот день.", Toast.LENGTH_SHORT).show()
            }.setNegativeButton("Отмена", null).show()
    }

    override fun onResume() { super.onResume(); anim?.start() }
    override fun onPause() { super.onPause(); anim?.stop() }
}
