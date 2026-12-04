package com.miku.assistant

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs

class FloatingMascotService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var mascotView: ImageView
    private lateinit var mascotParams: WindowManager.LayoutParams
    private lateinit var prefs: PrefsManager
    private lateinit var speaker: UndertaleSpeaker

    private var panelView: LinearLayout? = null
    private var speechBubble: LinearLayout? = null
    private var speechTextView: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private var walkStep = 0
    private var dirX = 4
    private var tickCount = 0
    private var isThinking = false
    private var isDragging = false
    private var isSleeping = false
    private var isMini = false
    private var isCharging = false
    private var lowBattery = false
    private var lastInteractTime = System.currentTimeMillis()
    private var lastTapTime = 0L
    private var lastScreenHash = 0
    private var lastCuriosityTime = 0L

    private val cancelFlag = AtomicBoolean(false)
    private val stopTypingFlag = AtomicBoolean(false)
    private var speechRecognizer: SpeechRecognizer? = null

    private val teal = Color.parseColor("#00E5CC")
    private val pink = Color.parseColor("#FF4D8D")
    private val panelBg = Color.parseColor("#EB0B2D32")
    private val lastWarnTimes = mutableMapOf<String, Long>()
    private var torchOn = false
    private var timerEndMs = 0L

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isSleeping = true
                    mascotView.setImageResource(R.drawable.miku_sleep)
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                    lowBattery = level <= 20 && !isCharging
                }
            }
        }
    }

    private fun neonBg(strokeColor: Int = teal, radius: Float = 38f): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#EA082F33"), Color.parseColor("#EA12565B"))
        ).apply {
            setStroke(3, strokeColor)
            cornerRadius = radius
        }
    }

    private val walkRunnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val pMode = prefs.powerMode
            val delay = when {
                isSleeping -> 900L
                lowBattery || pMode == "eco" -> 420L
                isCharging || pMode == "live" -> 140L
                else -> 210L
            }

            if (!isDragging && !isThinking && panelView == null) {
                if (!isSleeping && now - lastInteractTime > 25000L) {
                    isSleeping = true
                    mascotView.setImageResource(R.drawable.miku_sleep)
                }
                if (!isSleeping) {
                    tickCount += 1
                    val shouldWalk = pMode != "eco" && !lowBattery
                    if (shouldWalk && tickCount % 16 != 0) {
                        val screenW = resources.displayMetrics.widthPixels
                        val size = if (isMini) 108 else 176
                        mascotParams.x += dirX
                        if (mascotParams.x > screenW - size) {
                            dirX = -4
                            mascotView.scaleX = -1f
                        } else if (mascotParams.x < 16) {
                            dirX = 4
                            mascotView.scaleX = 1f
                        }
                        val walkFrames = intArrayOf(R.drawable.miku_walk1, R.drawable.miku_walk2, R.drawable.miku_walk3, R.drawable.miku_walk4)
                        walkStep = (walkStep + 1) % 4
                        mascotView.setImageResource(walkFrames[walkStep])
                        windowManager.updateViewLayout(mascotView, mascotParams)
                    } else {
                        val blink = tickCount % 16 == 0
                        val breath = tickCount % 6 < 3
                        mascotView.setImageResource(when {
                            blink -> R.drawable.miku_blink
                            breath -> R.drawable.miku_idle
                            else -> R.drawable.miku_idle2
                        })
                    }
                }
            }
            if (!isSleeping && !isThinking && InternalAudioService.isListening) {
                val lvl = InternalAudioService.currentLevel
                if (lvl > 0.14f) {
                    val bounce = 1f + (lvl * 0.18f)
                    mascotView.scaleX = (if (dirX < 0) -1f else 1f) * bounce
                    mascotView.scaleY = bounce
                    mascotView.setImageResource(if (tickCount % 2 == 0) R.drawable.miku_dance1 else R.drawable.miku_dance2)
                } else {
                    mascotView.scaleX = if (dirX < 0) -1f else 1f
                    mascotView.scaleY = 1f
                }
            }
            if (timerEndMs > 0L && now >= timerEndMs) {
                timerEndMs = 0L
                mascotView.setImageResource(R.drawable.miku_happy)
                showUndertaleSpeech("⏰ Время вышло! Отличная работа!")
            }
            if (!isSleeping && !isThinking && panelView == null && speechBubble == null && tickCount % 160 == 0) {
                val health = PhoneMonitor.scan(this@FloatingMascotService)
                val warn = PhoneMonitor.checkWarning(health)
                if (warn != null) {
                    val lastT = lastWarnTimes[warn.first] ?: 0L
                    if (now - lastT > 300000L) {
                        lastWarnTimes[warn.first] = now
                        mascotView.setImageResource(R.drawable.miku_surprised)
                        showUndertaleSpeech(warn.second)
                    }
                }
            }
            if (!isSleeping && !isThinking && panelView == null && speechBubble == null && tickCount % 90 == 0 && prefs.workMode != "companion") {
                val acc = AssistantAccessibilityService.instance
                if (acc != null) {
                    val snap = acc.dumpScreenElements()
                    val h = snap.hashCode()
                    if (lastScreenHash != 0 && h != lastScreenHash) {
                        mascotView.setImageResource(R.drawable.miku_surprised)
                        handler.postDelayed({
                            if (!isThinking && !isSleeping) mascotView.setImageResource(R.drawable.miku_idle)
                        }, 900)
                        if (now - lastCuriosityTime > 45000L && Math.random() < 0.4 && snap.length > 10) {
                            lastCuriosityTime = now
                            thread {
                                val res = acc.captureAnnotatedScreenBase64()
        val b64 = res.first
                                val q = AgentBrain.askCuriosity(prefs, snap, b64)
                                if (!q.isNullOrBlank() && !isThinking && panelView == null) {
                                    showUndertaleSpeech(q)
                                    if (prefs.saveMikuMoments) acc.saveCurrentScreenshotToGallery("Miku moment")
                                }
                            }
                        }
                    }
                    lastScreenHash = h
                }
            }
            handler.postDelayed(this, delay)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        speaker = UndertaleSpeaker(this)
        startAsForeground()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        registerReceiver(systemReceiver, filter)

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        mascotView = ImageView(this).apply {
            setImageResource(R.drawable.miku_happy)
        }

        mascotParams = WindowManager.LayoutParams(
            176,
            176,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 80
            y = 420
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f

        mascotView.setOnTouchListener { _, event ->
            lastInteractTime = System.currentTimeMillis()
            if (isSleeping) {
                isSleeping = false
                mascotView.setImageResource(R.drawable.miku_happy)
            }
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isDragging = true
                    startX = mascotParams.x
                    startY = mascotParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (abs(dx) > 45 || abs(dy) > 45) {
                        mascotView.setImageResource(R.drawable.miku_surprised)
                    }
                    mascotParams.x = startX + dx.toInt()
                    mascotParams.y = startY + dy.toInt()
                    windowManager.updateViewLayout(mascotView, mascotParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    isDragging = false
                    if (abs(event.rawX - touchX) < 14 && abs(event.rawY - touchY) < 14) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 280L) {
                            toggleMiniMode()
                        } else {
                            handler.postDelayed({
                                if (System.currentTimeMillis() - lastTapTime >= 270L) {
                                    toggleConsolePanel()
                                }
                            }, 280L)
                        }
                        lastTapTime = now
                    }
                    true
                }
                else -> false
            }
        }

        mascotView.scaleX = 0.2f
        mascotView.scaleY = 0.2f
        mascotView.alpha = 0f
        windowManager.addView(mascotView, mascotParams)
        mascotView.animate()
            .scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(420)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.6f))
            .start()
        handler.postDelayed({
            if (!isThinking && !isSleeping) mascotView.setImageResource(R.drawable.miku_idle)
        }, 1200)
        handler.post(walkRunnable)
    }


    private fun makeDraggable(view: android.view.View, params: WindowManager.LayoutParams) {
        var sx = 0
        var sy = 0
        var tx = 0f
        var ty = 0f
        view.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = params.x
                    sy = params.y
                    tx = ev.rawX
                    ty = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = sx + (ev.rawX - tx).toInt()
                    params.y = sy + (ev.rawY - ty).toInt()
                    windowManager.updateViewLayout(view, params)
                    true
                }
                else -> false
            }
        }
    }

    private fun walkToAndWait(targetX: Int, targetY: Int) {
        if (targetX <= 0 || targetY <= 0) return
        val latch = CountDownLatch(1)
        val size = if (isMini) 108 else 176
        val destX = (targetX - size / 2).coerceAtLeast(0)
        val destY = (targetY - size / 2).coerceAtLeast(0)
        val startX = mascotParams.x
        val startY = mascotParams.y
        val frames = 34
        var i = 0
        val r = object : Runnable {
            override fun run() {
                i += 1
                val t = i.toFloat() / frames
                val ease = if (t < 0.5f) 2f * t * t else 1f - (-2f * t + 2f) * (-2f * t + 2f) / 2f
                mascotParams.x = (startX + (destX - startX) * ease).toInt()
                mascotParams.y = (startY + (destY - startY) * ease).toInt()
                mascotView.scaleX = if (destX < startX) -1f else 1f
                if (i % 5 == 0) {
                    mascotView.setImageResource(if ((i / 5) % 2 == 0) R.drawable.miku_walk1 else R.drawable.miku_walk2)
                }
                windowManager.updateViewLayout(mascotView, mascotParams)
                if (i < frames) {
                    handler.postDelayed(this, 16)
                } else {
                    mascotView.setImageResource(R.drawable.miku_idle)
                    latch.countDown()
                }
            }
        }
        handler.post(r)
        latch.await()
    }

    private fun performUnblockedTap(acc: AssistantAccessibilityService, x: Int, y: Int): Boolean {
        val latch = CountDownLatch(1)
        handler.post {
            mascotParams.flags = mascotParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            windowManager.updateViewLayout(mascotView, mascotParams)
            latch.countDown()
        }
        latch.await()
        Thread.sleep(60)
        val ok = acc.tapAt(x, y)
        Thread.sleep(240)
        handler.post {
            mascotParams.flags = mascotParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            windowManager.updateViewLayout(mascotView, mascotParams)
        }
        return ok
    }

    private fun performUnblockedSwipe(acc: AssistantAccessibilityService, x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
        val latch = CountDownLatch(1)
        handler.post {
            mascotParams.flags = mascotParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            windowManager.updateViewLayout(mascotView, mascotParams)
            latch.countDown()
        }
        latch.await()
        Thread.sleep(50)
        val ok = acc.swipeOrDrag(x1, y1, x2, y2, 300L)
        Thread.sleep(320)
        handler.post {
            mascotParams.flags = mascotParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            windowManager.updateViewLayout(mascotView, mascotParams)
        }
        return ok
    }

    private fun captureCleanScreenBase64(acc: AssistantAccessibilityService?): String? {
        if (acc == null) return null
        val latch = CountDownLatch(1)
        handler.post {
            mascotView.visibility = android.view.View.INVISIBLE
            speechBubble?.visibility = android.view.View.INVISIBLE
            panelView?.visibility = android.view.View.INVISIBLE
            latch.countDown()
        }
        latch.await()
        Thread.sleep(55)
        val b64 = acc.captureScreenBase64()
        handler.post {
            mascotView.visibility = android.view.View.VISIBLE
            speechBubble?.visibility = android.view.View.VISIBLE
            panelView?.visibility = android.view.View.VISIBLE
        }
        return b64
    }

    private fun performUnblockedDrawStrokes(acc: AssistantAccessibilityService, strokes: List<List<Pair<Int, Int>>>): Boolean {
        val latch = CountDownLatch(1)
        handler.post {
            mascotParams.flags = mascotParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            windowManager.updateViewLayout(mascotView, mascotParams)
            latch.countDown()
        }
        latch.await()
        Thread.sleep(50)
        val ok = acc.drawStrokes(strokes)
        Thread.sleep(160)
        handler.post {
            mascotParams.flags = mascotParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            windowManager.updateViewLayout(mascotView, mascotParams)
        }
        return ok
    }

    private fun performUnblockedDraw(acc: AssistantAccessibilityService, pts: List<Pair<Int, Int>>): Boolean {
        val latch = CountDownLatch(1)
        handler.post {
            mascotParams.flags = mascotParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            windowManager.updateViewLayout(mascotView, mascotParams)
            latch.countDown()
        }
        latch.await()
        Thread.sleep(50)
        val ok = acc.drawPath(pts)
        Thread.sleep((pts.size * 75L).coerceIn(300L, 2300L))
        handler.post {
            mascotParams.flags = mascotParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            windowManager.updateViewLayout(mascotView, mascotParams)
        }
        return ok
    }

    private fun toggleMiniMode() {
        isMini = !isMini
        val sz = if (isMini) 108 else 176
        mascotParams.width = sz
        mascotParams.height = sz
        windowManager.updateViewLayout(mascotView, mascotParams)
    }

    private fun showUndertaleSpeech(fullText: String, onComplete: (() -> Unit)? = null) {
        stopTypingFlag.set(false)
        handler.post {
            if (speechBubble == null) {
                val tv = TextView(this).apply {
                    setTextColor(Color.WHITE)
                    textSize = 14f
                }
                val stopBtn = Button(this).apply {
                    text = "⏹ Стоп текст"
                    setTextColor(pink)
                    setBackgroundColor(Color.TRANSPARENT)
                    textSize = 11f
                    setOnClickListener {
                        stopTypingFlag.set(true)
                        speaker.stopSpeaking()
                        tv.text = fullText
                    }
                }
                val closeBubble = Button(this).apply {
                    text = "✕ Закрыть"
                    setTextColor(teal)
                    setBackgroundColor(Color.TRANSPARENT)
                    textSize = 11f
                    setOnClickListener { hideSpeechBubble() }
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(stopBtn)
                    addView(closeBubble)
                }
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = neonBg(teal, 26f)
                    setPadding(28, 22, 28, 16)
                    addView(tv)
                    addView(row)
                }
                val lp = WindowManager.LayoutParams(
                    (resources.displayMetrics.widthPixels * 0.88).toInt(),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = (resources.displayMetrics.widthPixels * 0.06).toInt()
                    y = 75
                }
                makeDraggable(box, lp)
                speechBubble = box
                speechTextView = tv
                box.scaleX = 0.88f
                box.scaleY = 0.88f
                box.alpha = 0f
                windowManager.addView(box, lp)
                box.animate()
                    .scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(240)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.2f))
                    .start()
            }
            speechTextView?.text = ""
            if (prefs.ttsEnabled) speaker.speak(fullText)

            thread {
                val sb = StringBuilder()
                val speed = prefs.typeSpeedMs.toLong().coerceAtLeast(8L)
                for (ch in fullText) {
                    if (stopTypingFlag.get()) break
                    sb.append(ch)
                    val snap = sb.toString()
                    handler.post { speechTextView?.text = snap }
                    if (!ch.isWhitespace() && prefs.beepEnabled) {
                        speaker.playBlip(prefs.beepVolume)
                    }
                    Thread.sleep(speed)
                }
                onComplete?.let { handler.post(it) }
            }
        }
    }

    private fun hideSpeechBubble() {
        stopTypingFlag.set(true)
        speaker.stopSpeaking()
        handler.post {
            speechBubble?.let {
                windowManager.removeView(it)
                speechBubble = null
                speechTextView = null
            }
        }
    }

    private fun startVoiceInput(onResult: (String) -> Unit) {
        handler.post {
            speaker.stopSpeaking()
            stopTypingFlag.set(true)
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                showUndertaleSpeech("Голосовой ввод недоступен на этом устройстве.")
                return@post
            }
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        showUndertaleSpeech("🎤 Слушаю вас...")
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        showUndertaleSpeech("Не расслышала (код $error). Попробуйте ещё раз.")
                    }
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spoken = list?.firstOrNull().orEmpty()
                        if (spoken.isNotBlank()) onResult(spoken)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            }
            speechRecognizer?.startListening(intent)
        }
    }

    private fun toggleConsolePanel() {
        if (panelView != null) {
            val closing = panelView
            panelView = null
            closing?.animate()?.scaleX(0.88f)?.scaleY(0.88f)?.alpha(0f)?.setDuration(160)?.withEndAction {
                try { windowManager.removeView(closing) } catch (_: Exception) {}
            }?.start()
            mascotView.setImageResource(R.drawable.miku_idle)
            return
        }

        val statusText = TextView(this).apply {
            text = "MIKU OS  •  ${prefs.workMode.uppercase()}"
            setTextColor(Color.parseColor("#8CF7EB"))
            textSize = 13f
            setPadding(4, 0, 4, 10)
        }

        val input = EditText(this).apply {
            hint = "Напиши команду или вопрос…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#99D9D4"))
            textSize = 14f
            setPadding(22, 14, 22, 14)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#B3062226"))
                setStroke(2, Color.parseColor("#8000E5CC"))
                cornerRadius = 32f
            }
        }

        fun makeSoftBtn(label: String, border: Int, fillHex: String = "#CC0D4247", action: () -> Unit): Button {
            return Button(this).apply {
                text = label
                isAllCaps = false
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setPadding(16, 12, 16, 12)
                minHeight = 0
                minimumHeight = 0
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(fillHex))
                    setStroke(2, border)
                    cornerRadius = 36f
                }
                setOnTouchListener { v, ev ->
                    when (ev.action) {
                        MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(85).start()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            v.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(android.view.animation.OvershootInterpolator(1.7f)).start()
                    }
                    false
                }
                setOnClickListener { action() }
            }
        }

        fun rowOf(b1: Button, b2: Button): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                val lp1 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0, 8, 5, 0) }
                val lp2 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(5, 8, 0, 0) }
                addView(b1, lp1)
                addView(b2, lp2)
            }
        }

        fun fullRow(b: Button): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 8, 0, 0) }
                addView(b, lp)
            }
        }

        val btnRun = makeSoftBtn("▶ Выполнить", teal, "#D900897B") {
            val cmd = input.text.toString().trim()
            if (cmd.isNotEmpty()) {
                cancelFlag.set(false)
                windowManager.removeView(panelView)
                panelView = null
                executeGoal(cmd)
            }
        }
        val btnVoice = makeSoftBtn("🎤 Голос", pink, "#CC4A1530") {
            windowManager.removeView(panelView)
            panelView = null
            startVoiceInput { spoken -> executeGoal(spoken) }
        }
        val btnTorch = makeSoftBtn("🔦 Фонарик", teal) {
            windowManager.removeView(panelView)
            panelView = null
            try {
                val cm = getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                val id = cm.cameraIdList.firstOrNull()
                if (id != null) {
                    torchOn = !torchOn
                    cm.setTorchMode(id, torchOn)
                    showUndertaleSpeech(if (torchOn) "🔦 Фонарик включён!" else "Фонарик выключен.")
                }
            } catch (_: Exception) {
                showUndertaleSpeech("Не удалось переключить фонарик.")
            }
        }
        val btnTimer = makeSoftBtn("⏱ Таймер 25м", pink) {
            windowManager.removeView(panelView)
            panelView = null
            timerEndMs = System.currentTimeMillis() + 25 * 60 * 1000L
            showUndertaleSpeech("⏱ Запустила таймер фокуса на 25 минут!")
        }
        val btnScan = makeSoftBtn("🩺 Скан", teal) {
            windowManager.removeView(panelView)
            panelView = null
            showUndertaleSpeech(PhoneMonitor.formatReport(PhoneMonitor.scan(this@FloatingMascotService)))
        }
        val btnAudio = makeSoftBtn(if (InternalAudioService.isListening) "🎧 Выкл. звук" else "🎧 Звук", pink) {
            windowManager.removeView(panelView)
            panelView = null
            if (InternalAudioService.isListening) {
                stopService(Intent(this@FloatingMascotService, InternalAudioService::class.java))
                showUndertaleSpeech("Перестала слушать звук внутри телефона.")
            } else {
                startActivity(Intent(this@FloatingMascotService, AudioCaptureActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }
        val btnCam = makeSoftBtn("📷 Камера", teal) {
            windowManager.removeView(panelView)
            panelView = null
            executeCameraLook("Расскажи, что ты видишь передо мной?", false)
        }
        val btnNotes = makeSoftBtn("📝 Заметки", teal) {
            val note = input.text.toString().trim()
            if (note.isNotEmpty()) {
                prefs.quickNotes = (prefs.quickNotes + "\n• " + note).trim()
                windowManager.removeView(panelView)
                panelView = null
                showUndertaleSpeech("Записала!\n" + prefs.quickNotes)
            } else {
                showUndertaleSpeech(if (prefs.quickNotes.isBlank()) "Напиши текст и нажми Заметки!" else "Заметки:\n" + prefs.quickNotes)
            }
        }
        val btnClip = makeSoftBtn("📋 Буфер", teal) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            if (clip.isNotEmpty()) input.setText("Помоги с текстом: $clip")
            else statusText.text = "Буфер пуст"
        }
        val btnHist = makeSoftBtn("📜 История", teal) {
            val hist = prefs.getHistory().takeLast(6).joinToString("\n") { "${it.first}: ${it.second}" }
            showUndertaleSpeech(if (hist.isBlank()) "История пока пуста." else hist)
        }
        val btnStop = makeSoftBtn("⏹ Стоп", pink) {
            cancelFlag.set(true)
            speaker.stopSpeaking()
            stopTypingFlag.set(true)
            showUndertaleSpeech("Остановлено!")
        }
        val btnHide = makeSoftBtn("✖ Убрать", Color.GRAY) { stopSelf() }

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(rowOf(btnRun, btnVoice))
            addView(rowOf(btnScan, btnCam))
            addView(rowOf(btnTorch, btnTimer))
            addView(rowOf(btnAudio, btnNotes))
            addView(rowOf(btnClip, btnHist))
            addView(rowOf(btnStop, btnHide))
        }

        val maxScrollH = (resources.displayMetrics.heightPixels * 0.48).toInt()
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isVerticalScrollBarEnabled = true
            addView(inner)
        }
        // Constrain height dynamically after layout
        scroll.post {
            if (scroll.height > maxScrollH) {
                scroll.layoutParams = scroll.layoutParams.apply { height = maxScrollH }
            }
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = neonBg(teal, 36f)
            setPadding(22, 20, 22, 20)
            addView(statusText)
            addView(input)
            addView(scroll)
        }

        val pParams = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (resources.displayMetrics.widthPixels * 0.05).toInt()
            y = (resources.displayMetrics.heightPixels * 0.25).toInt()
        }

        makeDraggable(container, pParams)
        panelView = container
        container.scaleX = 0.88f
        container.scaleY = 0.88f
        container.alpha = 0f
        windowManager.addView(container, pParams)
        container.animate()
            .scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(240)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.2f))
            .start()
    }

    private fun askUserConfirm(actionDesc: String): Boolean {
        val approved = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        handler.post {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = neonBg(pink, 26f)
                setPadding(28, 24, 28, 24)
            }
            val tv = TextView(this).apply {
                text = "Безопасный режим. Подтвердить?\n$actionDesc"
                setTextColor(Color.WHITE)
            }
            val yes = Button(this).apply {
                text = "✅ Да"
                setOnClickListener {
                    approved.set(true)
                    windowManager.removeView(box)
                    latch.countDown()
                }
            }
            val no = Button(this).apply {
                text = "❌ Отмена"
                setOnClickListener {
                    approved.set(false)
                    cancelFlag.set(true)
                    windowManager.removeView(box)
                    latch.countDown()
                }
            }
            box.addView(tv)
            box.addView(yes)
            box.addView(no)
            val lp = WindowManager.LayoutParams(
                (resources.displayMetrics.widthPixels * 0.82).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.CENTER }
            windowManager.addView(box, lp)
        }
        latch.await()
        return approved.get()
    }

    private fun executeCameraLook(question: String, useFront: Boolean) {
        isThinking = true
        mascotView.setImageResource(R.drawable.miku_think)
        showUndertaleSpeech("Смотрю через камеру...")
        thread {
            val b64 = CameraEyeHelper.captureSingleFrameBase64(this, useFront)
            val answer = if (b64 != null) {
                AgentBrain.describeCameraView(prefs, question, b64)
            } else {
                "Дай мне разрешение на камеру в настройках, чтобы я могла посмотреть!"
            }
            showUndertaleSpeech(answer)
            prefs.appendHistory("Мику", answer)
            handler.postDelayed({
                isThinking = false
                if (!isSleeping) mascotView.setImageResource(R.drawable.miku_idle)
            }, 1200)
        }
    }

    private fun executeGoal(goal: String) {
        prefs.appendHistory("Вы", goal)
        isThinking = true
        mascotView.setImageResource(R.drawable.miku_think)
        showUndertaleSpeech("Думаю...")

        thread {
            val stepHistory = mutableListOf<String>()
            try {
                val acc = AssistantAccessibilityService.instance
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                val maxSteps = if (prefs.workMode == "agent") 12 else 1

                val sw = resources.displayMetrics.widthPixels
                val sh = resources.displayMetrics.heightPixels

                for (stepNum in 1..maxSteps) {
                    if (cancelFlag.get()) break
                    val screen = acc?.dumpScreenElements() ?: "[]"
                    val screenB64 = captureCleanScreenBase64(acc)
                    val step = AgentBrain.decideNextStep(prefs, goal, screen, screenB64, sw, sh, stepHistory, clip)

                    if (step.reply.isNotBlank()) {
                        showUndertaleSpeech(step.reply)
                        prefs.appendHistory("Мику", step.reply)
                    }

                    if (prefs.workMode != "agent" || step.action == "done") {
                        handler.post { mascotView.setImageResource(R.drawable.miku_happy) }
                        break
                    }

                    if (acc == null) {
                        showUndertaleSpeech("Включи Спец. возможности в настройках, чтобы я могла нажимать!")
                        break
                    }

                    if (prefs.safeMode && step.requiresConfirm) {
                        if (!askUserConfirm("${step.action}: ${step.target} ${step.text}")) {
                            showUndertaleSpeech("Хорошо, отменяю!")
                            break
                        }
                    }

                    val foregroundBefore = acc.foregroundPackageName()
                    val ok = when (step.action) {
                        "open_app" -> {
                            if (acc.isAppForeground(step.target)) {
                                stepHistory.add("open_app(${step.target}) -> already foreground; skipped relaunch")
                                true
                            } else acc.openAppByName(step.target)
                        }
                        "scan_phone" -> {
                            showUndertaleSpeech(PhoneMonitor.formatReport(PhoneMonitor.scan(this@FloatingMascotService)))
                            true
                        }
                        "torch_on", "torch_off" -> {
                            try {
                                val cm = getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                                val id = cm.cameraIdList.firstOrNull()
                                if (id != null) {
                                    torchOn = step.action == "torch_on"
                                    cm.setTorchMode(id, torchOn)
                                }
                                true
                            } catch (_: Exception) { false }
                        }
                        "click" -> {
                            val pt = (if (step.elementId > 0) acc.getCoordsById(step.elementId) else null)
                                ?: (if (step.x > 0 && step.y > 0) android.graphics.Point(step.x, step.y) else acc.findCoordsByText(step.target))
                            if (pt != null) {
                                walkToAndWait(pt.x, pt.y)
                                performUnblockedTap(acc, pt.x, pt.y) || acc.clickByText(step.target)
                            } else {
                                acc.clickByText(step.target)
                            }
                        }
                        "swipe" -> {
                            if (step.x > 0 && step.y > 0 && step.x2 > 0 && step.y2 > 0) {
                                walkToAndWait(step.x, step.y)
                                performUnblockedSwipe(acc, step.x, step.y, step.x2, step.y2)
                            } else false
                        }
                        "camera_look", "camera_front" -> {
                            val b64 = CameraEyeHelper.captureSingleFrameBase64(this, step.action == "camera_front")
                            val ans = if (b64 != null) AgentBrain.describeCameraView(prefs, goal, b64)
                                      else "Дай разрешение на камеру в настройках!"
                            showUndertaleSpeech(ans)
                            prefs.appendHistory("Мику", ans)
                            break
                        }
                        "draw" -> {
                            if (step.strokes.isNotEmpty()) {
                                val first = step.strokes[0][0]
                                walkToAndWait(first.first, first.second)
                                performUnblockedDrawStrokes(acc, step.strokes)
                            } else if (step.points.size >= 2) {
                                walkToAndWait(step.points[0].first, step.points[0].second)
                                performUnblockedDraw(acc, step.points)
                            } else false
                        }
                        "type" -> {
                            val pt = if (step.x > 0 && step.y > 0) android.graphics.Point(step.x, step.y) else acc.findEditableCoords(step.target)
                            if (pt != null) {
                                walkToAndWait(pt.x, pt.y)
                                performUnblockedTap(acc, pt.x, pt.y)
                                Thread.sleep(120)
                            }
                            acc.typeIntoField(step.target, step.text)
                        }
                        "scroll_down" -> acc.scrollScreen(true)
                        "scroll_up" -> acc.scrollScreen(false)
                        "back" -> acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                        "home" -> acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                        else -> false
                    }
                    Thread.sleep(if (step.action == "open_app") 1100 else 500)
                    val screenAfter = acc.dumpScreenElements()
                    val foregroundAfter = acc.foregroundPackageName()
                    val stateChanged = screenAfter != screen || foregroundAfter != foregroundBefore
                    stepHistory.add("${step.action}(${step.target}) -> executed=$ok; stateChanged=$stateChanged; foreground=$foregroundAfter; after=${screenAfter.take(700)}")
                    if (!ok) {
                        showUndertaleSpeech("Не получилось выполнить этот шаг. Перепроверяю экран и ищу другой путь…")
                    } else if (!stateChanged && step.action in listOf("click", "open_app", "type", "scroll_down", "scroll_up")) {
                        showUndertaleSpeech("Экран не изменился — проверю, не промахнулась ли я.")
                    }
                    // A repeated identical failed action is a loop, not progress.
                    val repeatedFailure = stepHistory.takeLast(3).count { it.contains("executed=false") && it.substringBefore(" ->") == stepHistory.last().substringBefore(" ->") }
                    if (repeatedFailure >= 2) {
                        showUndertaleSpeech("Два раза не получилось. Останавливаюсь, чтобы не зациклиться.")
                        break
                    }
                }
            } catch (_: Exception) {
                showUndertaleSpeech("Ой, что-то пошло не так... Попробуй повторить чуть позже!")
            } finally {
                handler.postDelayed({
                    isThinking = false
                    if (!isSleeping) mascotView.setImageResource(R.drawable.miku_idle)
                }, 1400)
            }
        }
    }

    private fun startAsForeground() {
        val chId = "miku_overlay"
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(NotificationChannel(chId, "Miku Маскот", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, chId)
            .setContentTitle("Мику 2.0 активна")
            .setContentText("Тап по Мику — панель, 2× тап — мини-режим")
            .setSmallIcon(R.mipmap.ic_launcher)
            .build()
        startForeground(101, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(systemReceiver)
        handler.removeCallbacks(walkRunnable)
        speaker.shutdown()
        speechRecognizer?.destroy()
        panelView?.let { windowManager.removeView(it) }
        speechBubble?.let { windowManager.removeView(it) }
        if (::mascotView.isInitialized) windowManager.removeView(mascotView)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
