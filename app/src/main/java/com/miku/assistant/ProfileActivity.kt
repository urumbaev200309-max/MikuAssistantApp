package com.miku.assistant

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.*

/** Профиль агента: шкала доверия со стрелкой, состояние, статистика, уроки. */
class GaugeView(ctx: Context) : View(ctx) {
    var value = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = floatArrayOf(0f, 14f, 28f, 45f, 65f, 85f, 100f)
    override fun onDraw(c: Canvas) {
        val pad = 28f; val w = width - 2 * pad; val top = height * 0.42f; val bh = 34f
        for (i in 0..5) {
            p.color = Relationship.STATES[i].color
            val l = pad + w * bounds[i] / 100f; val r = pad + w * bounds[i + 1] / 100f
            c.drawRoundRect(RectF(l + 2, top, r - 2, top + bh), 14f, 14f, p)
            p.color = Color.WHITE; p.textSize = 30f; p.textAlign = Paint.Align.CENTER
            c.drawText(Relationship.STATES[i].emoji, (l + r) / 2, top + bh + 40f, p)
        }
        val x = pad + w * value / 100f
        p.color = Color.parseColor("#102A2E")
        val path = Path().apply { moveTo(x, top - 4f); lineTo(x - 18f, top - 34f); lineTo(x + 18f, top - 34f); close() }
        c.drawPath(path, p)
        p.textSize = 34f; p.textAlign = Paint.Align.CENTER
        c.drawText("${value.toInt()}", x, top - 44f, p)
    }
}

class ProfileActivity : Activity() {
    private var heroAnim: MikuAnimator? = null
    override fun onDestroy() { super.onDestroy(); heroAnim?.stop() }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val th = Theme.compute()
        val trust = Relationship.trust(this)
        val st = Relationship.stateOf(trust)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(36), dp(16), dp(24)) }
        val scroll = ScrollView(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(th.bg0, th.bg1, th.bg2))
            addView(root)
        }
        fun tv(t: String, size: Float = 14f, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(3), 0, dp(3))
        }
        fun card(vararg v: View) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.shape(th.cardFill, th.heroStroke, dp(22).toFloat(), 3)
            setPadding(dp(16), dp(12), dp(16), dp(14))
            v.forEach { addView(it) }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        }

        // шапка
        val back = Button(this).apply { text = "← Назад"; setTextColor(Color.WHITE); isAllCaps = false; Ui.pressFx(this, th.accent, th.cardFill, th.accent, 40f); setOnClickListener { finish() } }
        root.addView(back, LinearLayout.LayoutParams(-2, -2))
        val img = ImageView(this).apply { setImageResource(R.drawable.miku_idle) }
        val anim = MikuAnimator(img).also { it.minFrameMs = 33L }
        val moodAnim = if (Relationship.isUpset(this)) "sad" else if (st.idx >= 4) "love" else "idle"
        anim.play(moodAnim)
        anim.start(); heroAnim = anim
        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL
            addView(img, LinearLayout.LayoutParams(dp(120), dp(120)))
            addView(LinearLayout(this@ProfileActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(tv(ModelPack.name ?: "Мику", 22f, Color.WHITE, true))
                addView(tv("${st.emoji} ${st.name}", 18f, st.color, true))
                addView(tv("Доверие ${trust.toInt()}/100", 13f, Color.parseColor("#CCFFEE")))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
        }
        root.addView(card(head))

        // шкала
        val gauge = GaugeView(this)
        root.addView(card(tv("Шкала доверия", 15f, Color.WHITE, true), gauge.also { it.layoutParams = LinearLayout.LayoutParams(-1, dp(120)) },
            tv("💔 критично  →  😢 обижена  →  😟 настороженно  →  🙂 нейтрально  →  😊 доверяет  →  💖 обожает", 11f, Color.parseColor("#B8E6E0"))))
        ValueAnimator.ofFloat(0f, trust).apply { duration = 1100; interpolator = OvershootInterpolator(1.1f); addUpdateListener { gauge.value = it.animatedValue as Float; gauge.invalidate() } }.start()

        // что влияет
        root.addView(card(tv("Как это работает", 15f, Color.WHITE, true),
            tv("• Вежливость и обычные просьбы поднимают доверие.\n• Грубость, опасные и незаконные просьбы снижают его.\n• Мелочи (например, странные шутки) почти не влияют, а плохое настроение проходит само, когда общение налаживается.\n• Оценивается только твоё текущее сообщение — история диалога на шкалу не влияет.\n• Если доверие низкое, Мику иногда отказывается что-то делать. Если оно остаётся критическим 7 дней подряд, она предупреждает всю неделю, а затем уходит.\n• Если тебе тяжело и ты пишешь об этом, шкала не меняется: тебе всегда ответят бережно.", 13f, Color.parseColor("#DDFFFF")))) 

        // предупреждение
        if (Relationship.critSince(this) > 0L) {
            root.addView(card(tv("⚠ Мику может уйти", 16f, Color.parseColor("#FF8A80"), true),
                tv("Доверие критическое. Осталось ${Relationship.daysLeft(this)} дн. Подними его до ${Relationship.RECOVER.toInt()}+ обычными просьбами и вежливостью — и отсчёт отменится.", 13f, Color.WHITE)))
        }

        // статистика
        val days = ((System.currentTimeMillis() - Relationship.since(this)) / 86_400_000L).toInt() + 1
        val hist = Relationship.history(this)
        val spark = hist.joinToString("") { "▁▂▃▄▅▆▇█"[(it / 13).coerceIn(0, 7)].toString() }
        root.addView(card(tv("Статистика", 15f, Color.WHITE, true),
            tv("📅 Дней вместе: $days\n✅ Просьб: ${Relationship.stat(this, "tasks")}\n💬 Добрых слов: ${Relationship.stat(this, "kind")}\n😠 Грубых сообщений: ${Relationship.stat(this, "rude")}\n⚠ Опасных просьб: ${Relationship.stat(this, "danger")}", 13.5f, Color.WHITE),
            tv(if (spark.isBlank()) "Динамика доверия появится после первых запросов." else "Динамика (по дням): $spark", 15f, th.accent)))

        // уроки
        val lessonsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            lessonsBox.removeAllViews()
            lessonsBox.addView(tv("🧠 Уроки на ошибках: ${Lessons.count(this@ProfileActivity)}", 15f, Color.WHITE, true))
            val rec = Lessons.recent(this@ProfileActivity, 8)
            lessonsBox.addView(tv(if (rec.isEmpty()) "Пока нет. Когда Мику ошибётся и найдёт, как правильно, она запишет урок и применит его в следующий раз." else rec.joinToString("\n\n") { "• [${it.first}] ${it.second}" }, 12.5f, Color.parseColor("#DDFFFF")))
        }
        fill()
        val clear = Button(this).apply { text = "Забыть уроки"; isAllCaps = false; setTextColor(Color.WHITE); Ui.pressFx(this, Color.GRAY, th.cardFill, Color.GRAY, 36f)
            setOnClickListener { Lessons.clear(this@ProfileActivity); fill() } }
        root.addView(card(lessonsBox, clear))
        setContentView(scroll)
    }
}
