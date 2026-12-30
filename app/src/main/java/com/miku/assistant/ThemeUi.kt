package com.miku.assistant

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object ThemeUi {
    fun build(a: Activity, th: Theme.C, prefs: PrefsManager): View {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(24), dp(18), dp(90)) }
        root.addView(TextView(a).apply { text = "Тема"; setTextColor(th.inkDark); textSize = 26f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        root.addView(TextView(a).apply { text = "Цвета берутся из гаммы текущей модели маскота"; setTextColor(th.inkMid); textSize = 13f; setPadding(0, dp(4), 0, dp(10)) })
        listOf("dark" to "По умолчанию (тёмная)", "light" to "Светлая", "color" to "Цветная").forEach { (id, name) ->
            val on = prefs.themeMode == id
            root.addView(FxButton.make(a, (if (on) "✓ " else "") + name, th.accent, Ui.tint(th.accent, false), false, true) {
                if (prefs.themeMode != id) { prefs.themeMode = id; a.recreate() }
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, 0) } })
        }
        return ScrollView(a).apply { addView(root); setBackgroundColor(th.bg0) }
    }
}
