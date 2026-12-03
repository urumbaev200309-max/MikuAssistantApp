package com.miku.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("miku_prefs", Context.MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }

        val title = TextView(this).apply {
            text = "Miku AI Помощник"
            textSize = 24f
            setPadding(0, 0, 0, 24)
        }

        val apiInput = EditText(this).apply {
            hint = "Gemini API ключ (AIza...)"
            setText(prefs.getString("api_key", ""))
        }

        val saveKeyBtn = Button(this).apply {
            text = "Сохранить API-ключ"
            setOnClickListener {
                prefs.edit().putString("api_key", apiInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Ключ сохранён", Toast.LENGTH_SHORT).show()
            }
        }

        val overlayBtn = Button(this).apply {
            text = "1. Разрешить окно поверх приложений"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    Toast.makeText(this@MainActivity, "Разрешение уже выдано", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val accBtn = Button(this).apply {
            text = "2. Включить управление экраном (Спец. возможности)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val summonBtn = Button(this).apply {
            text = "3. Вызвать маскота (Мику)"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Сначала выдайте разрешение поверх окон", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                startForegroundService(Intent(this@MainActivity, FloatingMascotService::class.java))
                finish()
            }
        }

        val hideBtn = Button(this).apply {
            text = "Скрыть маскота (выключить)"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingMascotService::class.java))
            }
        }

        layout.addView(title)
        layout.addView(apiInput)
        layout.addView(saveKeyBtn)
        layout.addView(overlayBtn)
        layout.addView(accBtn)
        layout.addView(summonBtn)
        layout.addView(hideBtn)
        setContentView(layout)
    }
}
