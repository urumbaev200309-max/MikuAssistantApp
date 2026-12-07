package com.miku.assistant

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.ImageView
import android.graphics.Typeface
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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

    private var heroAnim: MikuAnimator? = null
    private val refreshers = mutableListOf<() -> Unit>()

    private val pickModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val txt = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val err = ModelPack.install(this, txt)
            if (err == null) { Toast.makeText(this, "Модель «${ModelPack.name}» загружена! Мику уже в новом облике.", Toast.LENGTH_LONG).show(); recreate() }
            else AlertDialog.Builder(this).setTitle("Не удалось загрузить модель").setMessage(err + "\n\nПодсказка: скопируй промпт для ИИ в этом разделе — он выдаст файл правильного формата.").setPositiveButton("Ок", null).show()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val saveTemplate = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            val txt = assets.open("sample_model.json").bufferedReader().use { it.readText() }
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(txt) }
            Toast.makeText(this, "Шаблон сохранён. Отредактируй его или дай ИИ как пример!", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }

    override fun onResume() { super.onResume(); heroAnim?.start(); refreshers.forEach { it() } }
    override fun onPause() { super.onPause(); heroAnim?.stop() }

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
        ModelPack.load(this)

        // Мику ушла (best-effort: метка хранится в данных приложения и может восстановиться из резервной копии)
        if (Relationship.hasLeft(this)) {
            val lock = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(60, 60, 60, 60)
                setBackgroundColor(Color.parseColor("#14181A"))
                addView(TextView(this@MainActivity).apply { text = "💔"; textSize = 64f; gravity = Gravity.CENTER })
                addView(TextView(this@MainActivity).apply { text = "Мику ушла.\nОна предупреждала целую неделю и больше не вернётся."; setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER; setPadding(0, 24, 0, 24) })
                addView(Button(this@MainActivity).apply { text = "Удалить приложение"; isAllCaps = false
                    setOnClickListener { try { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))) } catch (_: Exception) {} } })
            }
            setContentView(lock)
            return
        }

        val th = Theme.compute()
        val cardFill = th.cardFill
        val teal = th.accent
        val pink = Color.parseColor("#FF4D8D")

        val scroll = ScrollView(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(th.bg0, th.bg1, th.bg2)
            )
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 64)
        }

        fun header(txt: String): TextView = TextView(this).apply {
            text = txt
            setTextColor(th.inkDark)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(4, 36, 0, 10)
        }

        fun styledInput(hintText: String, value: String): EditText = EditText(this).apply {
            hint = hintText
            setText(value)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#80CBD5E1"))
            background = neonBox(cardFill, th.stroke, 20f)
            setPadding(24, 20, 24, 20)
        }

        fun neonBtn(txt: String, borderColor: Int, onClick: (Button) -> Unit): Button {
            return Button(this).apply {
                text = txt
                isAllCaps = false
                setTextColor(Color.WHITE)
                Ui.pressFx(this, borderColor, cardFill, borderColor, 42f)
                setPadding(28, 22, 28, 22)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 12, 0, 0) }
                layoutParams = lp
                setOnClickListener { onClick(this) }
            }
        }

        val heroImg = ImageView(this).apply { setImageResource(R.drawable.miku_idle); scaleType = ImageView.ScaleType.FIT_CENTER }
        heroAnim = MikuAnimator(heroImg).also { it.minFrameMs = 33L }
        val heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply { text = "Miku Assistant 5.0"; setTextColor(Color.WHITE); textSize = 22f; typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(this@MainActivity).apply { text = "Живая чиби-помощница: видит экран, управляет телефоном, играет и рисует"; setTextColor(Color.parseColor("#B8F5EE")); textSize = 12.5f; setPadding(0, 6, 0, 0) })
        }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = Ui.shape(th.heroFill, th.heroStroke, 56f, 3)
            setPadding(28, 24, 32, 24)
            addView(heroImg, LinearLayout.LayoutParams(260, 260))
            addView(heroText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 20 })
        }
        root.addView(hero)
        root.addView(neonBtn("🪪 Профиль Мику и отношения", pink) { startActivity(Intent(this, ProfileActivity::class.java)) })

        // Статус разрешений (нажми, чтобы исправить)
        root.addView(header("📊 Статус"))
        fun statusBtn(label: String, ok: () -> Boolean, fix: () -> Unit) {
            val b = neonBtn(label, teal) { fix() }
            refreshers.add { b.text = (if (ok()) "✅ " else "⚠️ ") + label + (if (ok()) "" else " — нажми, чтобы включить") }
            root.addView(b)
        }
        statusBtn("Поверх окон", { Settings.canDrawOverlays(this) }) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        statusBtn("Спец. возможности (управление и зрение)", { AssistantAccessibilityService.instance != null }) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        statusBtn("Доступ к уведомлениям", { NotifStore.isEnabled(this) }) { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
        statusBtn("API-ключ нейросети", { pm.apiKey.isNotBlank() }) { Toast.makeText(this, "Впиши ключ в разделе 1 ниже", Toast.LENGTH_SHORT).show() }

        // 1. API & Providers
        root.addView(header("1. Нейросеть и API"))
        val providers = listOf(
            "gemini" to "Gemini",
            "groq" to "Groq (Быстрый)",
            "openrouter" to "OpenRouter",
            "claude" to "Claude (Anthropic)",
            "openai" to "OpenAI / Любой свой URL"
        )
        var pIdx = providers.indexOfFirst { it.first == pm.provider }.coerceAtLeast(0)

        val urlInput = styledInput("URL (для своего API, напр. https://api.deepseek.com)", pm.customUrl)
        val modelInput = styledInput("Любая модель (впиши или выбери кнопкой ниже)", pm.modelName)
        val keyInput = styledInput("Любой API-ключ", pm.apiKey)

        val providerBtn = neonBtn("Провайдер: ${providers[pIdx].second}", teal) { btn ->
            pIdx = (pIdx + 1) % providers.size
            val prov = providers[pIdx].first
            pm.provider = prov
            btn.text = "Провайдер: ${providers[pIdx].second}"
            when (prov) {
                "gemini" -> modelInput.hint = "Напр.: gemini-3.5-flash-lite"
                "groq" -> modelInput.hint = "Напр.: meta-llama/llama-4-scout-17b-16e-instruct"
                "openrouter" -> modelInput.hint = "Напр.: openrouter/free"
                "claude" -> modelInput.hint = "Напр.: claude-sonnet-4-20250514"
                "openai" -> modelInput.hint = "Напр.: gpt-4o-mini или deepseek-chat"
            }
        }
        root.addView(providerBtn)
        root.addView(urlInput)
        root.addView(modelInput)
        root.addView(keyInput)

        root.addView(neonBtn("🔍 Загрузить модели с API-ключа", teal) { btn ->
            val curProv = providers[pIdx].first
            val curUrl = urlInput.text.toString().trim()
            val curKey = keyInput.text.toString().trim()
            btn.text = "⏳ Загружаю список моделей..."
            Thread {
                try {
                    val models = AgentBrain.fetchAvailableModels(curProv, curUrl, curKey)
                    runOnUiThread {
                        btn.text = "🔍 Загрузить модели с API-ключа"
                        if (models.isEmpty()) {
                            Toast.makeText(this, "Список моделей пуст", Toast.LENGTH_SHORT).show()
                        } else {
                            val arr = models.toTypedArray()
                            AlertDialog.Builder(this)
                                .setTitle("Выберите модель (${arr.size})")
                                .setItems(arr) { _, which ->
                                    modelInput.setText(arr[which])
                                    pm.modelName = arr[which]
                                }
                                .show()
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        btn.text = "🔍 Загрузить модели с API-ключа"
                        Toast.makeText(this, "Ошибка: ${e.message?.take(80)}", Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        })

        root.addView(neonBtn("💾 Сохранить API-настройки", pink) {
            pm.provider = providers[pIdx].first
            pm.customUrl = urlInput.text.toString().trim()
            pm.modelName = modelInput.text.toString().trim()
            pm.apiKey = keyInput.text.toString().trim()
            val profName = "${providers[pIdx].second}: ${pm.modelName.ifBlank { "default" }}"
            if (pm.apiKey.isNotBlank()) {
                pm.saveApiProfile(PrefsManager.ApiProfile(profName, pm.provider, pm.customUrl, pm.modelName, pm.apiKey))
            }
            Toast.makeText(this, "API и профиль сохранены", Toast.LENGTH_SHORT).show()
        })

        root.addView(neonBtn("📁 Переключить сохранённый профиль API", teal) {
            val profs = pm.getApiProfiles()
            if (profs.isEmpty()) {
                Toast.makeText(this, "Сначала сохраните хотя бы один ключ", Toast.LENGTH_SHORT).show()
            } else {
                val names = profs.map { it.name }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Сохранённые ключи и модели")
                    .setItems(names) { _, which ->
                        val chosen = profs[which]
                        pm.provider = chosen.provider
                        pm.customUrl = chosen.url
                        pm.modelName = chosen.model
                        pm.apiKey = chosen.key
                        pIdx = providers.indexOfFirst { it.first == chosen.provider }.coerceAtLeast(0)
                        providerBtn.text = "Провайдер: ${providers[pIdx].second}"
                        urlInput.setText(chosen.url)
                        modelInput.setText(chosen.model)
                        keyInput.setText(chosen.key)
                        Toast.makeText(this, "Выбран: ${chosen.name}", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Закрыть", null)
                    .show()
            }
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
            setTextColor(th.inkDark)
            isChecked = pm.safeMode
            setOnCheckedChangeListener { _, v -> pm.safeMode = v }
        }
        val beepCheck = CheckBox(this).apply {
            text = "Писк текста в стиле Undertale"
            setTextColor(th.inkDark)
            isChecked = pm.beepEnabled
            setOnCheckedChangeListener { _, v -> pm.beepEnabled = v }
        }
        val voiceLoopCheck = CheckBox(this).apply {
            text = "Непрерывный голосовой диалог"
            setTextColor(th.inkDark)
            isChecked = pm.voiceLoop
            setOnCheckedChangeListener { _, v -> pm.voiceLoop = v }
        }
        val ttsCheck = CheckBox(this).apply {
            text = "Озвучивать ответы голосом (TTS)"
            setTextColor(th.inkDark)
            isChecked = pm.ttsEnabled
            setOnCheckedChangeListener { _, v -> pm.ttsEnabled = v }
        }
        val askCheck = CheckBox(this).apply {
            text = "Сначала спрашивать, а не нажимать самой (если не просили)"
            setTextColor(th.inkDark)
            isChecked = pm.askFirst
            setOnCheckedChangeListener { _, v -> pm.askFirst = v }
        }
        val notifCheck = CheckBox(this).apply {
            text = "Рассказывать об уведомлениях после включения экрана"
            setTextColor(th.inkDark)
            isChecked = pm.notifDigest
            setOnCheckedChangeListener { _, v -> pm.notifDigest = v }
        }
        val notifAiCheck = CheckBox(this).apply {
            text = "Пересказывать уведомления нейросетью (текст уходит провайдеру; иначе — локально)"
            setTextColor(th.inkDark)
            isChecked = pm.notifAI
            setOnCheckedChangeListener { _, v -> pm.notifAI = v }
        }
        root.addView(safeCheck)
        val rootCheck = CheckBox(this).apply {
            text = "Разрешить root-команды (только на рутованном телефоне; опасные команды запрещены)"
            setTextColor(th.inkDark)
            isChecked = pm.rootEnabled
            setOnCheckedChangeListener { _, v -> pm.rootEnabled = v }
        }
        root.addView(askCheck)
        root.addView(rootCheck)
        root.addView(notifCheck)
        root.addView(notifAiCheck)
        root.addView(beepCheck)
        root.addView(ttsCheck)
        root.addView(voiceLoopCheck)

        val momentsCheck = CheckBox(this).apply {
            text = "Разрешить Мику иногда сохранять интересные скриншоты в Pictures/Miku Moments (по согласию)"
            setTextColor(th.inkDark)
            isChecked = pm.saveMikuMoments
            setOnCheckedChangeListener { _, enabled ->
                pm.saveMikuMoments = enabled
                Toast.makeText(this@MainActivity, if (enabled) "Сохранение моментов включено" else "Сохранение отключено", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(momentsCheck)

        val volLabel = TextView(this).apply {
            text = "Громкость писка: ${pm.beepVolume}%"
            setTextColor(th.inkMid)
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
            setTextColor(th.inkMid)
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

        // Инструменты
        root.addView(header("🧰 Инструменты"))
        val presets = listOf(
            "Весёлая и энергичная чиби-помощница Мику. Отвечает коротко, тепло, с юмором и эмодзи.",
            "Спокойная и внимательная помощница. Говорит чётко и по делу, без лишней болтовни.",
            "Нежная и заботливая подруга. Поддерживает, напоминает отдыхать, говорит мягко.",
            "Саркастичная, но добрая Мику: шутит с иронией, но всегда помогает."
        )
        val presetNames = listOf("Весёлая", "Деловая", "Нежная", "Саркастичная")
        var prIdx = 0
        root.addView(neonBtn("🎭 Пресет характера: ${presetNames[0]}", pink) { btn ->
            prIdx = (prIdx + 1) % presets.size
            persInput.setText(presets[prIdx]); pm.personality = presets[prIdx]
            btn.text = "🎭 Пресет характера: ${presetNames[prIdx]}"
        })
        val ctxLabel = TextView(this).apply { text = "Память диалога: ${pm.contextTurns} реплик"; setTextColor(th.inkMid); setPadding(4, 16, 0, 0) }
        val ctxBar = SeekBar(this).apply {
            max = 114; progress = pm.contextTurns - 6
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, f: Boolean) { pm.contextTurns = p + 6; ctxLabel.text = "Память диалога: ${p + 6} реплик" }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(ctxLabel); root.addView(ctxBar)
        root.addView(neonBtn("🎬 Показать все анимации", teal) {
            val svc = FloatingMascotService.instance
            if (svc != null) { svc.demoAnimations(); Toast.makeText(this, "Смотри на Мику!", Toast.LENGTH_SHORT).show() }
            else Toast.makeText(this, "Сначала вызови Мику на экран", Toast.LENGTH_SHORT).show()
        })
        root.addView(neonBtn("🧠 Что Мику обо мне помнит", teal) {
            AlertDialog.Builder(this).setTitle("Долгая память")
                .setMessage(pm.userNotes.ifBlank { "Пока пусто. Мику запоминает факты по ходу разговора." } + "\n\nРеплик в истории диалога: ${pm.getHistory().size}")
                .setPositiveButton("Ок", null)
                .setNegativeButton("Забыть всё") { _, _ -> pm.userNotes = ""; notesInput.setText(""); pm.clearHistory(); Toast.makeText(this, "Забыла!", Toast.LENGTH_SHORT).show() }.show()
        })

        // Своя модель
        root.addView(header("🎨 Моя модель Мику"))
        val modelStatus = TextView(this).apply { setTextColor(th.inkMid); setPadding(4, 0, 0, 4) }
        refreshers.add { modelStatus.text = if (ModelPack.active) "Сейчас: «${ModelPack.name}» (${ModelPack.frames.size} кадров)" else "Сейчас: стандартная Мику" }
        root.addView(modelStatus)
        root.addView(neonBtn("📥 Загрузить модель (.json)", pink) { pickModel.launch(arrayOf("application/json", "text/plain", "*/*")) })
        root.addView(neonBtn("📋 Скопировать промпт для ИИ (Claude и др.)", teal) {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("miku-model-prompt", ModelPack.AI_PROMPT))
            Toast.makeText(this, "Промпт скопирован. Вставь его в чат с ИИ, опиши персонажа и сохрани ответ как .json", Toast.LENGTH_LONG).show()
        })
        root.addView(neonBtn("💾 Сохранить шаблон модели", teal) { saveTemplate.launch("my_miku_model.json") })
        root.addView(neonBtn("♻ Вернуть стандартную Мику", Color.GRAY) {
            ModelPack.reset(this); recreate()
            Toast.makeText(this, "Стандартная Мику вернулась", Toast.LENGTH_SHORT).show()
        })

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
