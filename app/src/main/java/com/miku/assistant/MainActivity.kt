package com.miku.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private var modulesRebuild: (() -> Unit)? = null
    private val pickModule = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val txt = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val err = Modules.importJson(PrefsManager(this), txt)
            Toast.makeText(this, err ?: "Модуль подключён и включён!", Toast.LENGTH_LONG).show()
            if (err == null) modulesRebuild?.invoke()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val pickVoice = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val txt = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val err = VoiceEngine.install(this, txt)
            if (err == null) { Toast.makeText(this, "Голос «${VoiceEngine.name}» загружен! Нажми «Проверить голос».", Toast.LENGTH_LONG).show(); refreshers.forEach { it() } }
            else AlertDialog.Builder(this).setTitle("Не удалось загрузить голос").setMessage(err).setPositiveButton("Ок", null).show()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val pickVoiceAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val err = VoiceEngine.installFromAudio(this, bytes, "Мой звук")
            if (err == null) { Toast.makeText(this, "Готово: этот звук теперь голос Мику. Нажми «Проверить голос».", Toast.LENGTH_LONG).show(); refreshers.forEach { it() } }
            else AlertDialog.Builder(this).setTitle("Не удалось").setMessage(err).setPositiveButton("Ок", null).show()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val saveVoiceTemplate = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(VoiceEngine.TEMPLATE) }
            Toast.makeText(this, "Шаблон голоса сохранён", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }
    private var demoSpeaker: UndertaleSpeaker? = null
    override fun onDestroy() { super.onDestroy(); demoSpeaker?.shutdown() }

    private val saveTemplate = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            val txt = assets.open("sample_model.json").bufferedReader().use { it.readText() }
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(txt) }
            Toast.makeText(this, "Шаблон сохранён. Отредактируй его или дай ИИ как пример!", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }

    private var backupWithKeys = false
    private val saveLessons = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(Lessons.exportJson(this)) }
            Toast.makeText(this, "Обучения сохранены: ${Lessons.count(this)}", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }
    private val loadLessons = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val n = Lessons.importJson(this, contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            Toast.makeText(this, if (n < 0) "Это не файл обучений Мику" else "Загружено обучений: $n", Toast.LENGTH_LONG).show()
            refreshers.forEach { it() }
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val saveFull = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            val txt = Backup.full(this, backupWithKeys)
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(txt) }
            Toast.makeText(this, "Мику сохранена целиком", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }
    private val loadFull = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val err = Backup.restore(this, contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            if (err == null) { Toast.makeText(this, "Мику восстановлена", Toast.LENGTH_LONG).show(); recreate() }
            else AlertDialog.Builder(this).setTitle("Не удалось восстановить").setMessage(err).setPositiveButton("Ок", null).show()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }

    override fun onResume() { super.onResume(); heroAnim?.start(); refreshers.forEach { it() } }
    private fun teachDialog() {
        val app = android.widget.EditText(this).apply { hint = "Приложение (можно оставить пустым)"; setSingleLine() }
        val rule = android.widget.EditText(this).apply { hint = "Правило: что и как делать" }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0); addView(app); addView(rule) }
        AlertDialog.Builder(this).setTitle("Научить Мику").setView(box)
            .setPositiveButton("Запомнить") { _, _ ->
                if (rule.text.toString().trim().length < 8) { Toast.makeText(this, "Правило слишком короткое", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                Lessons.teach(this, app.text.toString().trim(), rule.text.toString())
                Toast.makeText(this, "Запомнила ", Toast.LENGTH_SHORT).show()
                refreshers.forEach { it() }
            }.setNegativeButton("Отмена", null).show()
    }

    override fun onPause() { super.onPause(); heroAnim?.stop() }

    private fun neonBox(fill: Int, stroke: Int, radius: Float = 28f): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            setStroke(2, stroke)
            cornerRadius = minOf(radius * 0.55f, 40f)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pm = PrefsManager(this)
        ModelPack.load(this)
        AppIcon.applyTask(this)
        VoiceEngine.init(this)

        // Мику ушла (best-effort: метка хранится в данных приложения и может восстановиться из резервной копии)
        if (Relationship.hasLeft(this)) {
            val lock = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(60, 60, 60, 60)
                setBackgroundColor(Color.parseColor("#14181A"))
                addView(TextView(this@MainActivity).apply { text = ""; textSize = 8f; gravity = Gravity.CENTER })
                addView(TextView(this@MainActivity).apply { text = "Мику ушла.\nОна предупреждала целую неделю и больше не вернётся."; setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER; setPadding(0, 24, 0, 24) })
                addView(Button(this@MainActivity).apply { text = "Удалить приложение"; isAllCaps = false
                    setOnClickListener { try { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))) } catch (_: Exception) {} } })
            }
            setContentView(lock)
            return
        }

        val th = Theme.compute(this)
        val cardFill = th.cardFill
        val teal = th.accent
        val pink = th.accent2

        window.statusBarColor = th.bg0
        window.navigationBarColor = th.cardFill
        val dens = resources.displayMetrics.density
        val scroll = ScrollView(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Theme.mix(th.bg0, th.accent, 0.13f), th.bg0, th.bg0)); isVerticalScrollBarEnabled = false }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dens).toInt(), (28 * dens).toInt(), (20 * dens).toInt(), (96 * dens).toInt())
        }

        fun header(txt: String): View = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((2 * dens).toInt(), (28 * dens).toInt(), 0, (8 * dens).toInt())
            addView(TextView(this@MainActivity).apply {
                text = txt.replaceFirst(Regex("^[^\\p{L}\\p{N}]+\\s*"), "").replaceFirst(Regex("^\\d+\\.\\s*"), "").uppercase()
                setTextColor(th.accent); textSize = 11.5f; letterSpacing = 0.1f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            addView(View(this@MainActivity).apply { setBackgroundColor(th.stroke) }, LinearLayout.LayoutParams(0, (1 * dens).toInt().coerceAtLeast(1), 1f).apply { leftMargin = (12 * dens).toInt() })
        }

        fun styledInput(hintText: String, value: String): EditText = EditText(this).apply {
            hint = hintText
            setText(value)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#80CBD5E1"))
            background = neonBox(cardFill, th.stroke, 20f)
            setPadding(24, 20, 24, 20)
        }

        fun neonBtn(txt: String, borderColor: Int, primary: Boolean = false, onClick: (FxButton) -> Unit): FxButton {
            val b = if (primary) FxButton.makePrimary(this, txt, borderColor, onClick) else FxButton.make(this, txt, borderColor, Ui.tint(borderColor, false), false, true, onClick)
            return b.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, (8 * dens).toInt(), 0, 0) } }
        }

        val heroImg = ImageView(this).apply { setImageResource(R.drawable.miku_idle); scaleType = ImageView.ScaleType.FIT_CENTER }
        heroAnim = MikuAnimator(heroImg).also { it.minFrameMs = 33L }
        val okChecks = mutableListOf<() -> Boolean>()
        val statusLine = TextView(this).apply { setTextColor(th.inkMid); textSize = 13f; setPadding(0, (6 * dens).toInt(), 0, 0) }
        val heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply { text = if (ModelPack.active) (ModelPack.name ?: "Miku") else "Miku"; setTextColor(th.inkDark); textSize = 26f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
            addView(TextView(this@MainActivity).apply { text = "Помощница на экране: видит, управляет телефоном, играет и рисует"; setTextColor(th.inkMid); textSize = 13f; setPadding(0, (4 * dens).toInt(), 0, 0); setLineSpacing(0f, 1.1f) })
            addView(statusLine)
        }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(Theme.mix(th.cardFill, th.accent, 0.12f)); cornerRadius = 22 * dens; setStroke((1 * dens).toInt().coerceAtLeast(1), Theme.alpha(th.accent, 60)) }
            setPadding((16 * dens).toInt(), (16 * dens).toInt(), (18 * dens).toInt(), (16 * dens).toInt())
            addView(heroImg, LinearLayout.LayoutParams((112 * dens).toInt(), (112 * dens).toInt()))
            addView(heroText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = (14 * dens).toInt() })
        }
        root.addView(hero)
        root.addView(neonBtn("Профиль Мику и отношения", teal) { startActivity(Intent(this, ProfileActivity::class.java)) })
        root.addView(neonBtn("Календарь и праздники", teal) { startActivity(Intent(this, CalendarActivity::class.java)) })

        // Статус разрешений (нажми, чтобы исправить)
        root.addView(header("Статус"))
        fun statusBtn(label: String, ok: () -> Boolean, fix: () -> Unit) {
            okChecks.add(ok)
            val b = neonBtn(label, teal) { fix() }
            refreshers.add { b.text = (if (ok()) "✅ " else "⚠️ ") + label + (if (ok()) "" else "— нажми, чтобы включить") }
            root.addView(b)
        }
        statusBtn("Поверх окон", { Settings.canDrawOverlays(this) }) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        statusBtn("Спец. возможности (управление и зрение)", { AssistantAccessibilityService.instance != null }) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        statusBtn("Доступ к уведомлениям", { NotifStore.isEnabled(this) }) { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
        statusBtn("API-ключ нейросети", { pm.apiKey.isNotBlank() }) { Toast.makeText(this, "Впиши ключ в разделе 1 ниже", Toast.LENGTH_SHORT).show() }

        val updateHero = { val bad = okChecks.count { !it() }; statusLine.text = if (bad == 0) "Всё настроено, можно вызывать" else "Осталось настроить: $bad"; statusLine.setTextColor(if (bad == 0) Color.rgb(104, 196, 150) else Color.rgb(224, 176, 84)) }
        refreshers.add { updateHero() }
        updateHero()
        // 1. API & Providers
        root.addView(header("1. Нейросеть и API"))
        var curProv = Providers.byId(pm.provider)
        val urlInput = styledInput("URL (только для «Свой» провайдера)", pm.customUrl)
        val modelInput = styledInput("Модель", pm.modelName)
        val keyInput = styledInput("API-ключ", pm.apiKey)
        val profNameInput = styledInput("Название профиля (напр. «Groq личный»)", "")
        val profBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun syncUrl() { urlInput.visibility = if (curProv.id == "custom") View.VISIBLE else View.GONE }
        lateinit var provBtn: FxButton
        fun applyProfileToInputs(pr: KeyProfile) {
            curProv = Providers.byId(pr.provider)
            provBtn.text = "Провайдер: ${curProv.label}"
            urlInput.setText(pr.url); modelInput.setText(pr.model); keyInput.setText(pr.key); syncUrl()
        }
        fun refreshProfiles() {
            profBox.removeAllViews()
            for (pr in pm.keyProfiles()) {
                val active = pr.key == pm.apiKey && pr.provider == pm.provider
                val btn = FxButton.make(this, (if (active) "✅ " else "") + pr.name + "· " + Providers.byId(pr.provider).label,
                    if (active) pink else teal, Ui.tint(if (active) pink else teal, active), true, false) {
                    pm.activateProfile(pr); applyProfileToInputs(pr); refreshProfiles()
                    Toast.makeText(this, "Включён профиль «${pr.name}»", Toast.LENGTH_SHORT).show()
                }
                btn.setOnLongClickListener {
                    AlertDialog.Builder(this).setTitle("Удалить профиль «${pr.name}»?")
                        .setPositiveButton("Удалить") { _, _ -> pm.deleteProfile(pr.name); refreshProfiles() }
                        .setNegativeButton("Отмена", null).show()
                    true
                }
                profBox.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 8, 0, 0) })
            }
        }

        provBtn = neonBtn("Провайдер: ${curProv.label}", teal) {
            AlertDialog.Builder(this).setTitle("Выбери провайдера")
                .setItems(Providers.all.map { it.label }.toTypedArray()) { _, i ->
                    curProv = Providers.all[i]; pm.provider = curProv.id
                    provBtn.text = "Провайдер: ${curProv.label}"
                    modelInput.setText(curProv.model); syncUrl()
                }.show()
        }
        root.addView(provBtn)
        root.addView(urlInput)
        root.addView(modelInput)
        root.addView(keyInput)
        syncUrl()
        fun saveCurrent() {
            pm.provider = curProv.id
            pm.customUrl = if (curProv.id == "custom") urlInput.text.toString().trim() else ""
            pm.modelName = modelInput.text.toString().trim()
            pm.apiKey = keyInput.text.toString().trim()
        }
        root.addView(neonBtn("Сохранить API-настройки", pink) { saveCurrent(); refreshProfiles(); Toast.makeText(this, "API сохранён", Toast.LENGTH_SHORT).show() })
        root.addView(header("Профили ключей"))
        root.addView(profNameInput)
        root.addView(neonBtn("Сохранить как новый профиль", teal) {
            saveCurrent()
            val key = pm.apiKey
            val name = profNameInput.text.toString().trim().ifBlank { curProv.label + "…" + key.takeLast(4) }
            pm.saveProfile(KeyProfile(name, curProv.id, key, pm.customUrl, pm.modelName))
            profNameInput.setText(""); refreshProfiles()
            Toast.makeText(this, "Профиль «$name» сохранён", Toast.LENGTH_SHORT).show()
        })
        root.addView(TextView(this).apply { text = "Тап по профилю — включить, долгий тап — удалить"; setTextColor(th.inkMid); textSize = 12f; setPadding(6, 10, 0, 0) })
        root.addView(profBox)
        refreshProfiles()

        // 2. Personality & Memory
        root.addView(header("2. Характер и память"))
        val persInput = styledInput("Характер Мику", pm.personality)
        val notesInput = styledInput("Ваши предпочтения / заметки", pm.userNotes)
        root.addView(persInput)
        root.addView(notesInput)
        root.addView(neonBtn("Сохранить характер и память", teal) {
            pm.personality = persInput.text.toString().trim()
            pm.userNotes = notesInput.text.toString().trim()
            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
        })
        root.addView(neonBtn("Очистить историю диалога", pink) {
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
        root.addView(header("Инструменты"))
        val presets = listOf(
            "Весёлая и энергичная чиби-помощница Мику. Отвечает коротко, тепло, с юмором и эмодзи.",
            "Спокойная и внимательная помощница. Говорит чётко и по делу, без лишней болтовни.",
            "Нежная и заботливая подруга. Поддерживает, напоминает отдыхать, говорит мягко.",
            "Саркастичная, но добрая Мику: шутит с иронией, но всегда помогает."
        )
        val presetNames = listOf("Весёлая", "Деловая", "Нежная", "Саркастичная")
        var prIdx = 0
        root.addView(neonBtn("Пресет характера: ${presetNames[0]}", pink) { btn ->
            prIdx = (prIdx + 1) % presets.size
            persInput.setText(presets[prIdx]); pm.personality = presets[prIdx]
            btn.text = "Пресет характера: ${presetNames[prIdx]}"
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
        root.addView(neonBtn("Показать все анимации", teal) {
            val svc = FloatingMascotService.instance
            if (svc != null) { svc.demoAnimations(); Toast.makeText(this, "Смотри на Мику!", Toast.LENGTH_SHORT).show() }
            else Toast.makeText(this, "Сначала вызови Мику на экран", Toast.LENGTH_SHORT).show()
        })
        root.addView(neonBtn("Что Мику обо мне помнит", teal) {
            AlertDialog.Builder(this).setTitle("Долгая память")
                .setMessage(pm.userNotes.ifBlank { "Пока пусто. Мику запоминает факты по ходу разговора." } + "\n\nРеплик в истории диалога: ${pm.getHistory().size}")
                .setPositiveButton("Ок", null)
                .setNegativeButton("Забыть всё") { _, _ -> pm.userNotes = ""; notesInput.setText(""); pm.clearHistory(); Toast.makeText(this, "Забыла!", Toast.LENGTH_SHORT).show() }.show()
        })

        // Своя модель
        root.addView(header("Моя модель Мику"))
        val modelStatus = TextView(this).apply { setTextColor(th.inkMid); setPadding(4, 0, 0, 4) }
        refreshers.add { modelStatus.text = if (ModelPack.active) "Сейчас: «${ModelPack.name}» (${ModelPack.frames.size} кадров)" else "Сейчас: стандартная Мику" }
        root.addView(modelStatus)
        root.addView(neonBtn("Мои модели (сохранённые)", teal) {
            val lib = ModelPack.library(this)
            if (lib.isEmpty()) { Toast.makeText(this, "Пока пусто: загрузи .json один раз — он сохранится здесь", Toast.LENGTH_LONG).show(); return@neonBtn }
            val cur = ModelPack.activeId(this)
            val names = lib.map { (if (it.id == cur) "✅ " else "") + it.name }.toTypedArray()
            AlertDialog.Builder(this).setTitle("Выбери модель агента").setItems(names) { _, i ->
                val err = ModelPack.activate(this, lib[i].id)
                if (err == null) { Toast.makeText(this, "Теперь это «${lib[i].name}»", Toast.LENGTH_SHORT).show(); recreate() } else Toast.makeText(this, err, Toast.LENGTH_LONG).show()
            }.setNeutralButton("Удалить…") { _, _ ->
                AlertDialog.Builder(this).setTitle("Удалить из библиотеки").setItems(lib.map { it.name }.toTypedArray()) { _, j ->
                    ModelPack.removeSaved(this, lib[j].id); Toast.makeText(this, "Удалено", Toast.LENGTH_SHORT).show(); recreate()
                }.show()
            }.setNegativeButton("Закрыть", null).show()
        })
        root.addView(neonBtn("Загрузить модель (.json)", pink) { pickModel.launch(arrayOf("application/json", "text/plain", "*/*")) })
        root.addView(neonBtn("Скопировать промпт для ИИ (Claude и др.)", teal) {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("miku-model-prompt", ModelPack.AI_PROMPT))
            Toast.makeText(this, "Промпт скопирован. Вставь его в чат с ИИ, опиши персонажа и сохрани ответ как .json", Toast.LENGTH_LONG).show()
        })
        root.addView(neonBtn("Сохранить шаблон модели", teal) { saveTemplate.launch("my_miku_model.json") })
        root.addView(neonBtn("Иконка модели на рабочий стол", pink) { AppIcon.pin(this) })
        root.addView(neonBtn("Вернуть стандартную Мику", Color.GRAY) {
            ModelPack.reset(this); recreate()
            Toast.makeText(this, "Стандартная Мику вернулась", Toast.LENGTH_SHORT).show()
        })

        val genderLabel = { when (pm.mascotGender) { "male" -> "Пол маскота: мужской"; "female" -> "Пол маскота: женский"; else -> "Пол маскота: авто (по модели)" } }
        root.addView(neonBtn(genderLabel(), pink) { b ->
            pm.mascotGender = when (pm.mascotGender) { "auto" -> "male"; "male" -> "female"; else -> "auto" }
            b.text = genderLabel()
        })
        root.addView(header("Сохранение Мику"))
        val lessonsStatus = TextView(this).apply { setTextColor(th.inkMid); setPadding(4, 0, 0, 4) }
        refreshers.add { lessonsStatus.text = "Обучение: ${Lessons.stats(this)}" }
        root.addView(lessonsStatus)
        root.addView(neonBtn("Научить Мику правилу", pink) { teachDialog() })
        root.addView(neonBtn("Сохранить обучения в файл", teal) { saveLessons.launch("miku_lessons.json") })
        root.addView(neonBtn("Загрузить обучения из файла", pink) { loadLessons.launch(arrayOf("application/json", "text/plain", "*/*")) })
        root.addView(neonBtn("Сохранить всё в файл", teal) { backupWithKeys = true; saveFull.launch("miku_backup.json") })
        root.addView(neonBtn("Восстановить всё из файла", pink) { loadFull.launch(arrayOf("application/json", "text/plain", "*/*")) })

        // Голос
        root.addView(header("Голос Мику"))
        val voiceStatus = TextView(this).apply { setTextColor(th.inkMid); setPadding(4, 0, 0, 4) }
        refreshers.add { voiceStatus.text = when (VoiceEngine.mode) {
            "builtin" -> "Сейчас: встроенный голос Мику (чирпы по буквам + высокий системный голос)"
            "samples" -> "Сейчас: «${VoiceEngine.name}» — свои звуки"
            "http" -> "Сейчас: «${VoiceEngine.name}» — внешний TTS (текст ответов уходит на указанный в файле адрес)"
            else -> "Сейчас: «${VoiceEngine.name}» — системный TTS со своими настройками" } }
        root.addView(voiceStatus)
        root.addView(neonBtn("▶ Проверить голос", pink) {
            if (demoSpeaker == null) demoSpeaker = UndertaleSpeaker(this)
            Handler(Looper.getMainLooper()).postDelayed({ demoSpeaker?.demo() }, 700)
        })
        root.addView(neonBtn("Загрузить голос (.json)", teal) { pickVoice.launch(arrayOf("application/json", "text/plain", "*/*")) })
        root.addView(neonBtn("Свой звук (wav/mp3/ogg) как голос", teal) { pickVoiceAudio.launch(arrayOf("audio/*")) })
        root.addView(neonBtn("Промпт для ИИ: создать файл голоса", teal) {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("miku-voice-prompt", VoiceEngine.AI_PROMPT))
            Toast.makeText(this, "Промпт скопирован. Вставь его в чат с ИИ, опиши голос и сохрани ответ как .json", Toast.LENGTH_LONG).show()
        })
        root.addView(neonBtn("Сохранить шаблон голоса", teal) { saveVoiceTemplate.launch("my_miku_voice.json") })
        root.addView(neonBtn("Вернуть голос Мику", Color.GRAY) { VoiceEngine.reset(this); refreshers.forEach { it() }; Toast.makeText(this, "Встроенный голос вернулся", Toast.LENGTH_SHORT).show() })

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
        val volSummonCheck = CheckBox(this).apply {
            text = "Вызов голосом по удержанию «Громкость −»"
            setTextColor(th.inkDark)
            isChecked = pm.volumeButtonSummon
            setOnCheckedChangeListener { _, v -> pm.volumeButtonSummon = v }
        }
        root.addView(volSummonCheck)
        root.addView(neonBtn("Вызов по кнопке Питания (Ассистент)", teal) {
            try {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
        })
        root.addView(neonBtn("Вызвать Мику на экран", teal, true) {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Сначала выдайте разрешение поверх окон", Toast.LENGTH_SHORT).show()
                return@neonBtn
            }
            PrefsManager(this).mascotDismissed = false
            startForegroundService(Intent(this, FloatingMascotService::class.java))
            finish()
        })
        root.addView(neonBtn("Убрать Мику (остановить сервис)", Color.GRAY) {
            PrefsManager(this).mascotDismissed = true
            stopService(Intent(this, FloatingMascotService::class.java))
        })

        scroll.addView(root)

        // ── вкладки: Главная / Модули ──
        val shell = android.widget.FrameLayout(this)
        val pages = android.widget.FrameLayout(this)
        pages.addView(scroll)
        val tabDark = th.cardFill
        var modulesPage: View? = null
        fun buildModules() {
            modulesPage?.let { pages.removeView(it) }
            val pg = ModulesUi.build(this, th, PrefsManager(this),
                { pickModule.launch(arrayOf("application/json", "text/plain", "*/*")) },
                { buildModules() })
            pg.setBackgroundColor(th.bg0)
            pg.visibility = if (modulesPage?.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            modulesPage = pg; pages.addView(pg, 1)
        }
        modulesRebuild = { buildModules() }
        buildModules()
        val themePage = ThemeUi.build(this, th, PrefsManager(this)).apply { visibility = View.GONE }
        pages.addView(themePage)
        var curTab = 0
        val tabs = TabBar(this, listOf(Ic.HOME to "Главная", Ic.GRID to "Модули", Ic.SPARK to "Тема"), th.accent, th.accent2, tabDark) { i ->
            val all = listOf<View>(scroll, modulesPage!!, themePage)
            val show = all[i]; val hide = all[curTab]; curTab = i
            if (show === hide) return@TabBar
            hide.animate().alpha(0f).setDuration(120).withEndAction { hide.visibility = View.GONE; hide.alpha = 1f }.start()
            show.alpha = 0f; show.visibility = View.VISIBLE; show.translationX = 40f
            show.animate().alpha(1f).translationX(0f).setDuration(260).start()
        }
        shell.addView(pages, android.widget.FrameLayout.LayoutParams(-1, -1))
        val dd = resources.displayMetrics.density
        shell.addView(tabs, android.widget.FrameLayout.LayoutParams(-1, (60 * dd).toInt(), Gravity.BOTTOM))
        setContentView(shell)
    }
}
