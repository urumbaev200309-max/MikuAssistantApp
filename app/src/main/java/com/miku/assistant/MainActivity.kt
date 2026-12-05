package com.miku.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private fun neonBox(fill: Int, stroke: Int, radius: Float = 28f): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            setStroke(3, stroke)
            cornerRadius = radius
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pm = PrefsManager(this)

        val cardFill = Color.parseColor("#D90C3035")
        val teal = Color.parseColor("#00E5CC")
        val pink = Color.parseColor("#FF4D8D")

        val scroll = ScrollView(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#1CE8C8"), Color.parseColor("#A5F5EA"), Color.parseColor("#F2FFFD"))
            )
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 64)
        }

        fun header(txt: String): TextView = TextView(this).apply {
            text = txt
            setTextColor(Color.parseColor("#07363B"))
            textSize = 15f
            setPadding(0, 24, 0, 8)
        }

        fun styledInput(hintText: String, value: String): EditText = EditText(this).apply {
            hint = hintText
            setText(value)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#80CBD5E1"))
            background = neonBox(cardFill, Color.parseColor("#4400E5CC"), 20f)
            setPadding(24, 20, 24, 20)
        }

        fun neonBtn(txt: String, borderColor: Int, onClick: (Button) -> Unit): Button {
            return Button(this).apply {
                text = txt
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = neonBox(cardFill, borderColor, 42f)
                setPadding(28, 18, 28, 18)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 10, 0, 0) }
                layoutParams = lp
                setOnTouchListener { v, ev ->
                    when (ev.action) {
                        android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start()
                        android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                            v.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
                    }
                    false
                }
                setOnClickListener { onClick(this) }
            }
        }

        val title = TextView(this).apply {
            text = "Miku Assistant 4.1"
            setTextColor(Color.parseColor("#052B30"))
            textSize = 24f
        }
        val subtitle = TextView(this).apply {
            text = "Чиби-компаньон, зрение и сканер телефона"
            setTextColor(Color.parseColor("#0B3B40"))
            textSize = 13f
            setPadding(0, 4, 0, 16)
        }
        root.addView(title)
        root.addView(subtitle)

        // 1. API & Providers
        root.addView(header("1. Нейросеть и API"))
        val providers = listOf("gemini" to "Gemini", "groq" to "Groq (Быстрый)", "openrouter" to "OpenRouter", "openai" to "OpenAI-compatible")
        var pIdx = providers.indexOfFirst { it.first == pm.provider }.coerceAtLeast(0)

        val urlInput = styledInput("URL (для OpenAI-compatible)", pm.customUrl)
        val modelInput = styledInput("Модель (напр. gemini-2.5-flash)", pm.modelName)
        val keyInput = styledInput("API-ключ", pm.apiKey)

        root.addView(neonBtn("Провайдер: ${providers[pIdx].second}", teal) { btn ->
            pIdx = (pIdx + 1) % providers.size
            pm.provider = providers[pIdx].first
            btn.text = "Провайдер: ${providers[pIdx].second}"
        })
        root.addView(urlInput)
        root.addView(modelInput)
        root.addView(keyInput)
        root.addView(neonBtn("💾 Сохранить API-настройки", pink) {
            pm.customUrl = urlInput.text.toString().trim()
            pm.modelName = modelInput.text.toString().trim()
            pm.apiKey = keyInput.text.toString().trim()
            Toast.makeText(this, "API сохранён", Toast.LENGTH_SHORT).show()
        })

        // 2. Personality & Memory
        root.addView(header("2. Характер и память"))
        val persInput = styledInput("Характер Мику", pm.personality)
        val notesInput = styledInput("Ваши предпочтения / заметки", pm.userNotes)
        root.addView(persInput)
        root.addView(notesInput)
        root.addView(neonBtn("💾 Сохранить характер и память", teal) {
            pm.personality = persInput.text.toString().trim()
            pm.userNotes = notesInput.text.toString().trim()
            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
        })
        root.addView(neonBtn("🗑 Очистить историю диалога", pink) {
            pm.clearHistory()
            Toast.makeText(this, "История очищена", Toast.LENGTH_SHORT).show()
        })

        // 3. Modes & Audio
        root.addView(header("3. Режимы, звук и печать"))
        val wModes = listOf("companion" to "Компаньон (только анимации)", "assistant" to "Ассистент (общение + экран)", "agent" to "Агент (полное управление)")
        var wIdx = wModes.indexOfFirst { it.first == pm.workMode }.coerceAtLeast(0)
        root.addView(neonBtn("Режим: ${wModes[wIdx].second}", teal) { btn ->
            wIdx = (wIdx + 1) % wModes.size
            pm.workMode = wModes[wIdx].first
            btn.text = "Режим: ${wModes[wIdx].second}"
        })

        val pModes = listOf("eco" to "Экономный", "balanced" to "Сбалансированный", "live" to "Живой")
        var pwIdx = pModes.indexOfFirst { it.first == pm.powerMode }.coerceAtLeast(0)
        root.addView(neonBtn("Энергосбережение: ${pModes[pwIdx].second}", teal) { btn ->
            pwIdx = (pwIdx + 1) % pModes.size
            pm.powerMode = pModes[pwIdx].first
            btn.text = "Энергосбережение: ${pModes[pwIdx].second}"
        })

        val safeCheck = CheckBox(this).apply {
            text = "Безопасный режим (подтверждать важные действия)"
            setTextColor(Color.parseColor("#07363B"))
            isChecked = pm.safeMode
            setOnCheckedChangeListener { _, v -> pm.safeMode = v }
        }
        val beepCheck = CheckBox(this).apply {
            text = "Писк текста в стиле Undertale"
            setTextColor(Color.parseColor("#07363B"))
            isChecked = pm.beepEnabled
            setOnCheckedChangeListener { _, v -> pm.beepEnabled = v }
        }
        val voiceLoopCheck = CheckBox(this).apply {
            text = "Непрерывный голосовой диалог"
            setTextColor(Color.parseColor("#07363B"))
            isChecked = pm.voiceLoop
            setOnCheckedChangeListener { _, v -> pm.voiceLoop = v }
        }
        val ttsCheck = CheckBox(this).apply {
            text = "Озвучивать ответы голосом (TTS)"
            setTextColor(Color.parseColor("#07363B"))
            isChecked = pm.ttsEnabled
            setOnCheckedChangeListener { _, v -> pm.ttsEnabled = v }
        }
        val askCheck = CheckBox(this).apply {
            text = "Сначала спрашивать, а не нажимать самой (если не просили)"
            setTextColor(Color.parseColor("#07363B"))
            isChecked = pm.askFirst
            setOnCheckedChangeListener { _, v -> pm.askFirst = v }
        }
        val notifCheck = CheckBox(this).apply {
            text = "Рассказывать об уведомлениях после включения экрана"
            setTextColor(Color.parseColor("#07363B"))
            isChecked = pm.notifDigest
            setOnCheckedChangeListener { _, v -> pm.notifDigest = v }
        }
        val notifAiCheck = CheckBox(this).apply {
            text = "Пересказывать уведомления нейросетью (текст уходит провайдеру; иначе — локально)"
            setTextColor(Color.parseColor("#07363B"))
            isChecked = pm.notifAI
            setOnCheckedChangeListener { _, v -> pm.notifAI = v }
        }
        root.addView(safeCheck)
        root.addView(askCheck)
        root.addView(notifCheck)
        root.addView(notifAiCheck)
        root.addView(beepCheck)
        root.addView(ttsCheck)
        root.addView(voiceLoopCheck)

        val momentsCheck = CheckBox(this).apply {
            text = "Разрешить Мику иногда сохранять интересные скриншоты в Pictures/Miku Moments (по согласию)"
            setTextColor(Color.parseColor("#07363B"))
            isChecked = pm.saveMikuMoments
            setOnCheckedChangeListener { _, enabled ->
                pm.saveMikuMoments = enabled
                Toast.makeText(this@MainActivity, if (enabled) "Сохранение моментов включено" else "Сохранение отключено", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(momentsCheck)

        val volLabel = TextView(this).apply {
            text = "Громкость писка: ${pm.beepVolume}%"
            setTextColor(Color.parseColor("#0D4A50"))
        }
        val volBar = SeekBar(this).apply {
            max = 100
            progress = pm.beepVolume
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, f: Boolean) {
                    pm.beepVolume = p
                    volLabel.text = "Громкость писка: $p%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        val spdLabel = TextView(this).apply {
            text = "Задержка печати: ${pm.typeSpeedMs} мс/буква"
            setTextColor(Color.parseColor("#0D4A50"))
        }
        val spdBar = SeekBar(this).apply {
            max = 80
            progress = pm.typeSpeedMs
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, f: Boolean) {
                    val v = p.coerceAtLeast(8)
                    pm.typeSpeedMs = v
                    spdLabel.text = "Задержка печати: $v мс/буква"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(volLabel)
        root.addView(volBar)
        root.addView(spdLabel)
        root.addView(spdBar)

        // 4. Permissions & Launch
        root.addView(header("4. Разрешения и запуск"))
        root.addView(neonBtn("1. Разрешить поверх других окон", teal) {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                Toast.makeText(this, "Уже разрешено", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(neonBtn("2. Специальные возможности (управление экраном)", teal) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(neonBtn("3. Разрешить камеру (чтобы Мику видела мир)", teal) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 102)
            } else {
                Toast.makeText(this, "Камера уже разрешена", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(neonBtn("4. Разрешить микрофон (для голосового режима)", teal) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            } else {
                Toast.makeText(this, "Микрофон уже разрешён", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(neonBtn("✨ ВЫЗВАТЬ МИКУ НА ЭКРАН", pink) {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Сначала выдайте разрешение поверх окон", Toast.LENGTH_SHORT).show()
                return@neonBtn
            }
            startForegroundService(Intent(this, FloatingMascotService::class.java))
            finish()
        })
        root.addView(neonBtn("🌙 Убрать Мику (остановить сервис)", Color.GRAY) {
            stopService(Intent(this, FloatingMascotService::class.java))
        })

        scroll.addView(root)
        setContentView(scroll)
    }
}
