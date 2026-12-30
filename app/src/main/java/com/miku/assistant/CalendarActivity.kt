package com.miku.assistant

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import com.miku.assistant.MikuCal.hatsEnabled
import java.util.Calendar
import kotlin.math.abs

class MikuCalendarView(ctx: Context, private val th: Theme.C) : View(ctx) {
    var onPick: ((Int, Int, Int) -> Unit)? = null
    private val d = resources.displayMetrics.density
    private val today = Calendar.getInstance()
    var ym = today.get(Calendar.YEAR) * 12 + today.get(Calendar.MONTH)
    var selY = today.get(Calendar.YEAR); var selM = today.get(Calendar.MONTH) + 1; var selD = today.get(Calendar.DAY_OF_MONTH)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val plain = Typeface.create("sans-serif", Typeface.NORMAL)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var fromYm = ym; private var dir = 0; private var slideT = 1f
    private var downX = 0f; private var downY = 0f
    private val months = listOf("Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь")
    private val wd = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    private fun dp(v: Float) = v * d
    private val pad get() = dp(6f)
    private val headH get() = dp(52f)
    private val wdH get() = dp(28f)
    private val cw get() = (width - pad * 2) / 7f
    private val chh get() = dp(46f)

    override fun onMeasure(w: Int, h: Int) {
        val ww = MeasureSpec.getSize(w)
        setMeasuredDimension(ww, (headH + wdH + chh * 6 + pad).toInt())
    }

    fun shift(delta: Int) {
        fromYm = ym; ym += delta; dir = delta; slideT = 0f
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 220; interpolator = DecelerateInterpolator(); addUpdateListener { slideT = it.animatedValue as Float; invalidate() } }.start()
    }

    fun select(y: Int, m: Int, dd: Int) { selY = y; selM = m; selD = dd; onPick?.invoke(y, m, dd); invalidate() }

    private fun baseline(cy: Float) = cy - (txt.ascent() + txt.descent()) / 2f

    override fun onDraw(c: Canvas) {
        drawHeader(c)
        txt.typeface = medium; txt.textSize = dp(11.5f); txt.color = th.inkMid
        for (i in 0..6) c.drawText(wd[i], pad + i * cw + cw / 2, baseline(headH + wdH / 2), txt)
        c.save()
        c.clipRect(0f, headH + wdH, width.toFloat(), height.toFloat())
        if (slideT < 1f) {
            val w = width.toFloat()
            drawMonth(c, fromYm, -dir * slideT * w)
            drawMonth(c, ym, dir * (1f - slideT) * w)
        } else drawMonth(c, ym, 0f)
        c.restore()
    }

    private fun drawHeader(c: Canvas) {
        val k = dp(8.5f)
        c.save(); c.translate(pad + dp(20f), headH / 2); c.scale(k, k); IconArt.draw(c, Ic.PREV, 0f, 0f, th.inkMid); c.restore()
        c.save(); c.translate(width - pad - dp(20f), headH / 2); c.scale(k, k); IconArt.draw(c, Ic.NEXT, 0f, 0f, th.inkMid); c.restore()
        txt.typeface = medium; txt.color = th.inkDark; txt.textSize = dp(17f)
        c.drawText(months[ym % 12] + " " + (ym / 12), width / 2f, baseline(headH / 2), txt)
    }

    private fun drawMonth(c: Canvas, idx: Int, ox: Float) {
        val y = idx / 12; val m0 = idx % 12
        val k = Calendar.getInstance().apply { clear(); set(y, m0, 1) }
        val first = (k.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val days = k.getActualMaximum(Calendar.DAY_OF_MONTH)
        val prevDays = Calendar.getInstance().apply { clear(); set(y, m0, 1); add(Calendar.DAY_OF_YEAR, -1) }.get(Calendar.DAY_OF_MONTH)
        val ctx = context
        val rad = dp(19f)
        for (r in 0..5) for (col in 0..6) {
            val n = r * 7 + col - first + 1
            val inM = n in 1..days
            val cy: Int; val cm: Int; val cd: Int
            when {
                n < 1 -> { cd = prevDays + n; cm = if (m0 == 0) 12 else m0; cy = if (m0 == 0) y - 1 else y }
                n > days -> { cd = n - days; cm = if (m0 == 11) 1 else m0 + 2; cy = if (m0 == 11) y + 1 else y }
                else -> { cd = n; cm = m0 + 1; cy = y }
            }
            val x = ox + pad + col * cw + cw / 2; val yy = headH + wdH + r * chh + chh / 2
            val isToday = cy == today.get(Calendar.YEAR) && cm == today.get(Calendar.MONTH) + 1 && cd == today.get(Calendar.DAY_OF_MONTH)
            val sel = cy == selY && cm == selM && cd == selD
            if (isToday) { fill.color = th.accent; c.drawCircle(x, yy, rad, fill) }
            else if (sel) { ring.color = th.accent; ring.strokeWidth = dp(1.5f); c.drawCircle(x, yy, rad, ring) }
            txt.typeface = if (isToday || sel) medium else plain; txt.textSize = dp(15f)
            txt.color = when { isToday -> Theme.onAccent; !inM -> Theme.alpha(th.inkDark, 70); col >= 5 -> Theme.alpha(th.inkDark, 175); else -> th.inkDark }
            c.drawText(cd.toString(), x, baseline(yy - dp(1f)), txt)
            if (inM) {
                val hol = MikuCal.holidaysOn(cm, cd).isNotEmpty()
                val ev = MikuCal.eventsOn(ctx, cm, cd, cy).isNotEmpty()
                val dy = yy + dp(14f)
                val hc = if (isToday) Theme.onAccent else th.accent
                val ec = if (isToday) Theme.onAccent else th.inkMid
                if (hol && ev) { fill.color = hc; c.drawCircle(x - dp(3.5f), dy, dp(1.8f), fill); fill.color = ec; c.drawCircle(x + dp(3.5f), dy, dp(1.8f), fill) }
                else if (hol) { fill.color = hc; c.drawCircle(x, dy, dp(1.8f), fill) }
                else if (ev) { fill.color = ec; c.drawCircle(x, dy, dp(1.8f), fill) }
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; return true }
            MotionEvent.ACTION_UP -> {
                val dx = e.x - downX; val dy = e.y - downY
                if (abs(dx) > dp(48f) && abs(dx) > abs(dy)) { shift(if (dx < 0) 1 else -1); return true }
                if (e.y < headH) { if (e.x < width * 0.28f) shift(-1) else if (e.x > width * 0.72f) shift(1); return true }
                val col = ((e.x - pad) / cw).toInt(); val row = ((e.y - headH - wdH) / chh).toInt()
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
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val dayNames = listOf("воскресенье", "понедельник", "вторник", "среда", "четверг", "пятница", "суббота")
    private val monthsGen = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ModelPack.load(this)
        th = Theme.compute(this)
        window.statusBarColor = th.bg0
        window.navigationBarColor = th.bg0
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(24), dp(16), dp(32)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(th.bg0); isVerticalScrollBarEnabled = false; addView(root) })

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; isClickable = true
            setPadding(0, dp(6), dp(12), dp(6))
            addView(IconView(this@CalendarActivity, Ic.PREV, th.inkDark, 28f))
            addView(TextView(this@CalendarActivity).apply { text = "Календарь"; textSize = 22f; setTextColor(th.inkDark); typeface = medium; setPadding(dp(4), 0, 0, 0) })
            setOnClickListener { finish() }
        }
        root.addView(top, LinearLayout.LayoutParams(-2, -2))

        val img = ImageView(this)
        anim = MikuAnimator(img).also { it.minFrameMs = 33L; it.play("idle") }
        heroText = TextView(this).apply { setTextColor(th.inkDark); textSize = 14f; setLineSpacing(0f, 1.15f) }
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = surface(14)
            setPadding(dp(10), dp(10), dp(16), dp(10))
            addView(img, LinearLayout.LayoutParams(dp(76), dp(76)))
            addView(heroText, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        cal = MikuCalendarView(this, th)
        cal.onPick = { _, _, _ -> refresh(true) }
        root.addView(LinearLayout(this).apply { background = surface(14); setPadding(dp(4), dp(4), dp(4), dp(4)); addView(cal, LinearLayout.LayoutParams(-1, -2)) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        dayBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(card(dayBox))
        upBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(card(upBox))

        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val sw = Switch(this).apply {
            text = "Праздничные шапки (Новый год, дни рождения)"; setTextColor(th.inkDark); textSize = 13.5f
            isChecked = hatsEnabled
            thumbTintList = ColorStateList(states, intArrayOf(th.accent, Color.rgb(150, 158, 164)))
            trackTintList = ColorStateList(states, intArrayOf(Theme.alpha(th.accent, 110), Color.rgb(48, 54, 58)))
            setOnCheckedChangeListener { _, v -> hatsEnabled = v }
        }
        root.addView(card(sw))
        refresh(false)
    }

    private fun surface(r: Int) = GradientDrawable().apply { setColor(th.cardFill); cornerRadius = dp(r).toFloat(); setStroke(dp(1), th.stroke) }

    private fun card(v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = surface(14)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        addView(v)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    }

    private fun label(t: String, size: Float = 14f, color: Int = th.inkDark, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); setPadding(0, dp(3), 0, dp(3)); if (bold) typeface = medium
    }

    private fun dot(color: Int) = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) } }

    private fun row(color: Int, text: String, trail: String? = null, onDelete: (() -> Unit)? = null) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(7), 0, dp(7))
        addView(dot(color), LinearLayout.LayoutParams(dp(6), dp(6)))
        addView(label(text, 14.5f).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        if (trail != null) addView(label(trail, 12.5f, th.inkMid))
        if (onDelete != null) addView(IconView(this@CalendarActivity, Ic.CLOSE, th.inkMid, 22f).apply { setOnClickListener { onDelete() } })
    }

    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 12.5f; setTextColor(th.inkDark); typeface = medium
        setPadding(dp(14), dp(9), dp(14), dp(9))
        val r = dp(18).toFloat()
        val base = GradientDrawable().apply { cornerRadius = r; setStroke(dp(1), th.stroke) }
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = r }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(30, 255, 255, 255)), base, mask)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8); topMargin = dp(10) }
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
        dayBox.addView(label("$d ${monthsGen[m - 1]}", 20f, th.inkDark, true))
        dayBox.addView(label(dayNames[k.get(Calendar.DAY_OF_WEEK) - 1] + if (isToday) " · сегодня" else "", 13f, th.accent).apply { setPadding(0, 0, 0, dp(6)) })
        hol.forEach { dayBox.addView(row(th.accent, it.name)) }
        ev.forEach { e -> dayBox.addView(row(th.inkMid, e.title, null) { MikuCal.remove(this, e.id); cal.invalidate(); refresh(false) }) }
        if (hol.isEmpty() && ev.isEmpty()) dayBox.addView(label("Здесь пока пусто", 13.5f, th.inkMid))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val wrap = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
        chips.addView(chip("Мой день рождения") { addDialog("me") })
        chips.addView(chip("Чей-то день рождения") { addDialog("bday") })
        chips.addView(chip("Праздник или событие") { addDialog("event") })
        dayBox.addView(wrap)

        upBox.removeAllViews()
        upBox.addView(label("Скоро", 16f, th.inkDark, true).apply { setPadding(0, 0, 0, dp(4)) })
        val up = MikuCal.upcoming(this)
        if (up.isEmpty()) upBox.addView(label("Ближайшие два месяца без праздников", 13.5f, th.inkMid))
        up.forEach { (days, name, _) -> upBox.addView(row(th.accent, name, if (days == 1) "завтра" else "через $days дн.")) }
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
