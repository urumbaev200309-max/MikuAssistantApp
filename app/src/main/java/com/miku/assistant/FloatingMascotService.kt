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
import android.view.View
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
    private lateinit var miku: MikuAnimator
    companion object { @Volatile var instance: FloatingMascotService? = null }
    @Volatile private var realtime = false
    private var lastRelCheck = 0L
    private var lastCalCheck = 0L
    fun demoAnimations() { handler.post { runAnimDemo() } }
    private val basePx by lazy { (84 * resources.displayMetrics.density).toInt() }
    private val miniPx by lazy { (52 * resources.displayMetrics.density).toInt() }
    private fun curSize() = if (isMini) miniPx else basePx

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
    @Volatile private var sleepUntil = 0L
    private var longPressed = false
    private var velX = 0f
    private var tapBurst = 0
    private var tapBurstAt = 0L
    private var lastEmoteAt = 0L
    private var lastGreetAt = 0L
    private var lastShakeAt = 0L
    private var shakeHits = 0
    private val longPressRunnable = Runnable { if (isDragging && !dragMoved && !isSleeping) { longPressed = true; emote("hug") } }
    private var lastScreenHash = 0
    private var lastCuriosityTime = 0L
    private var walking = false
    private var walkUntil = 0L
    private var nextBehaviorAt = 0L
    private var nextBlinkAt = 0L
    private var speaking = false
    private var dragMoved = false
    private var agentMoving = false
    private var dancing = false
    private var funAnim: String? = null
    private var funUntil = 0L
    private var xf = 80f
    private var lastRawX = 0f
    private var lastAppReact = 0L
    private var lastNightNudge = 0L
    private var lowBattNotified = false

    private val cancelFlag = AtomicBoolean(false)
    private val stopTypingFlag = AtomicBoolean(false)
    private var speechRecognizer: SpeechRecognizer? = null

    private var teal = Color.parseColor("#00E5CC")
    private var pink = Color.parseColor("#FF4D8D")
    private var th: Theme.C = Theme.compute(this)
    /** Цвета и имя плавающего окна берутся из текущей модели (.json). */
    private fun refreshTheme() { th = Theme.compute(this); teal = th.accent; pink = th.accent2 }
    private fun modelTitle(): String = (if (ModelPack.active) (ModelPack.name ?: "MIKU") else "MIKU").uppercase()
    private val panelBg = Color.parseColor("#F0111314")
    private val lastWarnTimes = mutableMapOf<String, Long>()
    private var torchOn = false
    private var timerEndMs = 0L

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> { goSleep(); setShake(false) }
                Intent.ACTION_SCREEN_ON -> { wakeUp(); setShake(true) }
                Intent.ACTION_USER_PRESENT -> { greetByTime(); if (prefs.notifDigest) thread { Thread.sleep(1300); showNotificationDigest(false) } }
                Intent.ACTION_POWER_CONNECTED -> playFun("sparkle", 3500)
                Intent.ACTION_POWER_DISCONNECTED -> emote("unplug")
                Intent.ACTION_HEADSET_PLUG -> if (intent.getIntExtra("state", 0) == 1) emote("headset") else emote("headset_off")
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                    lowBattery = level <= 20 && !isCharging
                    if (lowBattery && !lowBattNotified && ::miku.isInitialized) { lowBattNotified = true; playFun("sad", 3500); showUndertaleSpeech("Батарея $level%… Поставишь меня на зарядку?") }
                    if (!lowBattery) lowBattNotified = false
                    updateAnim()
                }
            }
        }
    }

    private fun neonBg(strokeColor: Int = teal, radius: Float = 38f): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(th.heroFill, th.cardFill)
        ).apply {
            setStroke(3, strokeColor)
            cornerRadius = radius
        }
    }

    // ---------- анимационная логика ----------
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    private val EMOTES: Map<String, Pair<String, List<String>>> = mapOf(
        "annoyed" to ("annoyed" to listOf("Ну хватит тыкать…", "Мне же щекотно!", "Это уже не смешно!")),
        "dizzy" to ("dizzy" to listOf("Ой… голова кружится…", "Всё вертится!", "Хватит, я сейчас упаду!")),
        "angry" to ("angry" to listOf("Всё, я обиделась!", "Сейчас рассержусь по-настоящему!")),
        "hug" to ("hug" to listOf("Обнимашки!", "Тепло-тепло…", "Мне так приятно!")),
        "fling" to ("spin" to listOf("Вжух!", "Ух, быстро!", "Я лечу!")),
        "shake" to ("dizzy" to listOf("Ай-ай, не тряси!", "Землетрясение?!", "Мир кружится!")),
        "unplug" to ("sigh" to listOf("Отключила от зарядки… ладно.", "Без провода свободнее, да?")),
        "headset" to ("dance" to listOf("Наушники! Что слушаем?", "Музыка-а! 🎵")),
        "headset_off" to ("sigh" to listOf("Наушники отключились.")),
        "begin" to ("excited" to emptyList()),
        "success" to ("proud" to emptyList()),
        "fail" to ("cry" to emptyList())
    )

    private fun emote(kind: String, say: Boolean = true) {
        val e = EMOTES[kind] ?: return
        val now = System.currentTimeMillis()
        if (now - lastEmoteAt < 600L) return
        lastEmoteAt = now
        playFun(e.first, 2600)
        if (say && e.second.isNotEmpty() && speechBubble == null && !isThinking) showUndertaleSpeech(e.second.random())
    }

    private fun emotionAnim(e: String): String? = when (e.lowercase().trim()) {
        "happy", "joy" -> "happy"
        "excited", "love", "laugh", "giggle", "surprised", "sad", "cry", "wink", "angry", "annoyed", "think", "proud", "sleepy",
        "confused", "scared", "bored", "dizzy", "hug", "nod", "shake_no", "bow", "clap", "sigh", "stretch", "peek", "wiggle",
        "dance", "wave", "sparkle" -> e.lowercase().trim()
        "shy", "embarrassed" -> "shy"
        else -> null
    }

    private fun greetByTime() {
        val now = System.currentTimeMillis()
        if (now - lastGreetAt < 5 * 3600000L || isThinking || agentMoving) return
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val (anim, text) = when (h) {
            in 5..10 -> "stretch" to "Доброе утро! Как спалось?"
            in 11..17 -> "wave" to "Привет! Чем займёмся?"
            in 18..22 -> "happy" to "Добрый вечер! Как прошёл день?"
            else -> "yawn" to "Ты ещё не спишь? Я рядом."
        }
        lastGreetAt = now
        playFun(anim, 2600)
        if (speechBubble == null) showUndertaleSpeech(text)
    }

    private val shakeListener = object : android.hardware.SensorEventListener {
        override fun onSensorChanged(e: android.hardware.SensorEvent) {
            val g = Math.sqrt((e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]).toDouble()).toFloat() / android.hardware.SensorManager.GRAVITY_EARTH
            val now = System.currentTimeMillis()
            if (g > 2.6f && now - lastShakeAt > 250L) {
                shakeHits = if (now - lastShakeAt < 1200L) shakeHits + 1 else 1
                lastShakeAt = now
                if (shakeHits >= 3 && !isThinking && !agentMoving) {
                    shakeHits = 0
                    handler.post { if (isSleeping) wakeUp(); emote("shake") }
                }
            }
        }

        override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
    }

    private fun setShake(on: Boolean) {
        try {
            val sm = getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager
            sm.unregisterListener(shakeListener)
            if (on) sm.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(shakeListener, it, android.hardware.SensorManager.SENSOR_DELAY_UI) }
        } catch (_: Exception) {}
    }

    private fun spontaneousWake() {
        wakeUp()
    }

    private fun baseAnimId(now: Long = System.currentTimeMillis()): String = when {
        isDragging && dragMoved -> "held"
        isSleeping -> "sleep"
        funAnim != null && now < funUntil -> funAnim!!
        isThinking -> "think"
        speaking -> "talk"
        dancing -> if (InternalAudioService.currentLevel > 0.5f) "dance_fast" else "dance"
        walking -> "walk"
        lowBattery || Relationship.isUpset(this) -> "sad"
        else -> "idle"
    }

    fun updateAnim() = onMain {
        if (!::miku.isInitialized || agentMoving) return@onMain
        miku.play(baseAnimId())
    }

    private fun playFun(id: String, ms: Long) = onMain {
        if (Registry_isLoop(id)) { funAnim = id; funUntil = System.currentTimeMillis() + ms; miku.play(id, true) }
        else miku.react(id) { updateAnim() }
    }

    private fun Registry_isLoop(id: String) = MikuAnimator.Registry.isLoop(id)

    private fun goSleep() = onMain {
        isSleeping = true; walking = false; funAnim = null
        sleepUntil = System.currentTimeMillis() + (50_000L..150_000L).random()
        miku.minFrameMs = 100L
        miku.play("sleep", true)
    }

    private fun wakeUp() = onMain {
        if (!isSleeping) return@onMain
        isSleeping = false
        lastInteractTime = System.currentTimeMillis()
        miku.play("idle", true)
        miku.react("yawn") { miku.react("wave") { updateAnim() } }
    }

    private fun reactToText(t: String) {
        val l = t.lowercase()
        when {
            "⏰" in t || "готово" in l || "ура" in l || "отлично" in l -> playFun("cheer", 2500)
            "спасибо" in l || "люблю" in l || "❤" in t -> playFun("love", 2500)
            "ой" in l || "не получилось" in l || "не удалось" in l || "ошиб" in l -> playFun("sad", 2500)
            "😂" in t || "хаха" in l -> playFun("laugh", 2200)
        }
    }

    private val animTick: (Float) -> Unit = { dt ->
        if (!isDragging) miku.extraRot *= 0.85f
        if (walking && !isSleeping && !isThinking && !agentMoving && !isDragging && panelView == null) {
            val d = resources.displayMetrics.density
            val speed = (if (prefs.powerMode == "live") 62f else 46f) * d
            xf += miku.facing * speed * dt
            val maxX = (resources.displayMetrics.widthPixels - curSize()).toFloat()
            if (xf > maxX) { xf = maxX; miku.facing = -1 } else if (xf < 8f) { xf = 8f; miku.facing = 1 }
            mascotParams.x = xf.toInt()
            try { windowManager.updateViewLayout(mascotView, mascotParams) } catch (_: Exception) {}
        }
    }

    private val walkRunnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val pMode = prefs.powerMode
            if (isSleeping && now > sleepUntil && (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive) spontaneousWake()
            miku.minFrameMs = when {
                isSleeping -> 100L
                lowBattery || pMode == "eco" -> 66L
                isCharging || pMode == "live" -> 16L
                else -> 33L
            }
            val calm = !isSleeping && !isThinking && !isDragging && panelView == null && !agentMoving
            if (!isDragging && !isThinking && panelView == null && !isSleeping && now - lastInteractTime > 45000L) goSleep()
            if (calm) {
                tickCount += 1
                // танец под музыку
                if (InternalAudioService.isListening && InternalAudioService.currentLevel > 0.14f) {
                    dancing = true; walking = false
                    miku.tempo = (0.8f + InternalAudioService.currentLevel * 1.4f).coerceIn(0.8f, 2f)
                } else { dancing = false; miku.tempo = 1f }
                // автономное поведение
                if (!dancing && !speaking && (funAnim == null || now >= funUntil)) {
                    funAnim = null
                    if (walking && now >= walkUntil) { walking = false; nextBehaviorAt = now + 2500L + (Math.random() * 3500).toLong() }
                    else if (!walking && now >= nextBehaviorAt && !miku.isReacting) {
                        val r = Math.random()
                        nextBehaviorAt = now + 3000L + (Math.random() * 5000).toLong()
                        when {
                            r < 0.40 && pMode != "eco" && !lowBattery -> { walking = true; walkUntil = now + 3000L + (Math.random() * 5000).toLong(); xf = mascotParams.x.toFloat(); miku.facing = if (Math.random() < 0.5) 1 else -1 }
                            r < 0.55 -> miku.react("look") { updateAnim() }
                            r < 0.65 -> miku.react("wave") { updateAnim() }
                            r < 0.72 -> miku.react("yawn") { updateAnim() }
                            r < 0.80 -> miku.react("hop") { updateAnim() }
                            r < 0.86 -> miku.react("wink") { updateAnim() }
                            r < 0.92 -> { funAnim = "dance"; funUntil = now + 3500L }
                            r < 0.96 -> { funAnim = "sparkle"; funUntil = now + 2500L }
                            else -> miku.react("shy") { updateAnim() }
                        }
                    }
                }
                // отношения: предупреждения и уход
                if (now - lastRelCheck > 30000L) {
                    lastRelCheck = now
                    if (Relationship.dueFarewell(this@FloatingMascotService)) farewell()
                    else if (speechBubble == null) Relationship.dueWarning(this@FloatingMascotService)?.let { playFun("sad", 3500); showUndertaleSpeech(it) }
                }
                if (now - lastCalCheck > 45000L && speechBubble == null) {
                    lastCalCheck = now
                    MikuCal.dueGreeting(this@FloatingMascotService)?.let { g -> MikuCal.markGreeted(this@FloatingMascotService, g.key); playFun(g.anim, 4500); showUndertaleSpeech(g.text) }
                }
                // моргание
                if (now >= nextBlinkAt) {
                    nextBlinkAt = now + 2200L + (Math.random() * 3000).toLong()
                    if (baseAnimId(now) == "idle" && !miku.isReacting) miku.react("blink") { updateAnim() }
                }
            }
            updateAnim()

            if (timerEndMs > 0L && now >= timerEndMs) {
                timerEndMs = 0L
                playFun("cheer", 4000)
                showUndertaleSpeech("⏰ Время вышло! Отличная работа!")
            }
            if (calm && speechBubble == null && tickCount % 130 == 0) {
                val health = PhoneMonitor.scan(this@FloatingMascotService)
                val warn = PhoneMonitor.checkWarning(health)
                if (warn != null) {
                    val lastT = lastWarnTimes[warn.first] ?: 0L
                    if (now - lastT > 300000L) {
                        lastWarnTimes[warn.first] = now
                        miku.react("surprised") { updateAnim() }
                        showUndertaleSpeech(warn.second)
                    }
                }
            }
            if (calm && speechBubble == null && tickCount % 76 == 0 && prefs.workMode != "companion") {
                val acc = AssistantAccessibilityService.instance
                if (acc != null) {
                    val snap = acc.dumpScreenElements()
                    val h = snap.hashCode()
                    if (lastScreenHash != 0 && h != lastScreenHash) {
                        miku.react("surprised") { updateAnim() }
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
            handler.postDelayed(this, if (isSleeping) 700L else 250L)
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
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_HEADSET_PLUG)
        }
        registerReceiver(systemReceiver, filter)

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        mascotView = ImageView(this).apply {
            setImageResource(R.drawable.miku_happy)
        }
        instance = this
        ModelPack.load(this)
        refreshTheme()
        miku = MikuAnimator(mascotView)
        miku.onTick = animTick

        mascotParams = WindowManager.LayoutParams(
            basePx,
            basePx,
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
            if (isSleeping) wakeUp()
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isDragging = true
                    dragMoved = false
                    walking = false
                    velX = 0f
                    longPressed = false
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, 650L)
                    lastRawX = event.rawX
                    startX = mascotParams.x
                    startY = mascotParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (abs(dx) > 20 || abs(dy) > 20) { dragMoved = true; handler.removeCallbacks(longPressRunnable); updateAnim() }
                    miku.extraRot = (miku.extraRot * 0.8f + (event.rawX - lastRawX) * 1.1f).coerceIn(-22f, 22f)
                    velX = velX * 0.6f + (event.rawX - lastRawX) * 0.4f
                    lastRawX = event.rawX
                    mascotParams.x = startX + dx.toInt()
                    mascotParams.y = startY + dy.toInt()
                    windowManager.updateViewLayout(mascotView, mascotParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressRunnable)
                    isDragging = false
                    xf = mascotParams.x.toFloat()
                    if (longPressed) { longPressed = false; updateAnim(); return@setOnTouchListener true }
                    if (dragMoved) {
                        dragMoved = false
                        miku.play(baseAnimId(), true)
                        if (abs(velX) > 38f) emote("fling") else miku.react("land") { updateAnim() }
                    } else miku.react(if (Math.random() < 0.5) "hop" else "poke") { updateAnim() }
                    val nowT = System.currentTimeMillis()
                    val isTap = abs(event.rawX - touchX) < 14 && abs(event.rawY - touchY) < 14
                    if (isTap) {
                        tapBurst = if (nowT - tapBurstAt < 1100L) tapBurst + 1 else 1
                        tapBurstAt = nowT
                        when (tapBurst) { 3 -> emote("annoyed"); 5 -> emote("dizzy"); 8 -> emote("angry") }
                    }
                    if (isTap && tapBurst < 3) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 280L) {
                            toggleMiniMode()
                        } else {
                            handler.postDelayed({
                                if (System.currentTimeMillis() - lastTapTime >= 270L) {
                                    toggleRadialMenu()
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

        mascotView.alpha = 0f
        windowManager.addView(mascotView, mascotParams)
        mascotView.animate().alpha(1f).setDuration(420).start()
        xf = mascotParams.x.toFloat()
        nextBehaviorAt = System.currentTimeMillis() + 4000L
        nextBlinkAt = System.currentTimeMillis() + 2500L
        miku.start()
        setShake(true)
        AssistantAccessibilityService.onAppChanged = { pkg -> handler.post { reactToApp(pkg) } }
        NotifStore.onSystemEvent = { kind -> handler.post { reactToSystemEvent(kind) } }
        miku.react("surprised") { miku.react("wave") { updateAnim() } }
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
        if (targetX <= 0 || targetY <= 0 || realtime) return
        val latch = CountDownLatch(1)
        val size = curSize()
        val destX = (targetX - size / 2).coerceAtLeast(0)
        val destY = (targetY - size / 2).coerceAtLeast(0)
        val startX = mascotParams.x
        val startY = mascotParams.y
        val frames = 34
        var i = 0
        val r = object : Runnable {
            override fun run() {
                if (i == 0) { agentMoving = true; walking = false; miku.facing = if (destX < startX) -1 else 1; miku.play("run", true) }
                i += 1
                val t = i.toFloat() / frames
                val ease = if (t < 0.5f) 2f * t * t else 1f - (-2f * t + 2f) * (-2f * t + 2f) / 2f
                mascotParams.x = (startX + (destX - startX) * ease).toInt()
                mascotParams.y = (startY + (destY - startY) * ease).toInt()
                windowManager.updateViewLayout(mascotView, mascotParams)
                if (i < frames) {
                    handler.postDelayed(this, 16)
                } else {
                    xf = mascotParams.x.toFloat()
                    agentMoving = false
                    updateAnim()
                    latch.countDown()
                }
            }
        }
        handler.post(r)
        latch.await()
    }

    /** Делает ВСЕ окна Мику (маскот, реплика, панель) «прозрачными для касаний», чтобы жест не попал в её же интерфейс. */
    private fun setOverlaysTouchable(touchable: Boolean) {
        val latch = CountDownLatch(1)
        handler.post {
            for (v in listOfNotNull<android.view.View>(mascotView, speechBubble, panelView)) {
                val lp = v.layoutParams as? WindowManager.LayoutParams ?: continue
                lp.flags = if (touchable) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                           else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                try { windowManager.updateViewLayout(v, lp) } catch (_: Exception) {}
            }
            latch.countDown()
        }
        latch.await()
    }

    private fun <T> unblocked(settleMs: Long = 60L, afterMs: Long = 240L, block: () -> T): T {
        setOverlaysTouchable(false)
        Thread.sleep(settleMs)
        try { return block() } finally { Thread.sleep(afterMs); setOverlaysTouchable(true) }
    }

    private fun performUnblockedTap(acc: AssistantAccessibilityService, x: Int, y: Int): Boolean =
        unblocked(60L, 240L) { acc.tapAt(x, y) }

    private fun performUnblockedSwipe(acc: AssistantAccessibilityService, x1: Int, y1: Int, x2: Int, y2: Int): Boolean =
        unblocked(50L, 320L) { acc.swipeOrDrag(x1, y1, x2, y2, 300L) }

    private fun pointFor(step: AgentStep, acc: AssistantAccessibilityService): android.graphics.Point? =
        (if (step.elementId > 0) acc.getCoordsById(step.elementId) else null)
            ?: (if (step.x > 0 && step.y > 0) android.graphics.Point(step.x, step.y) else if (step.target.isNotBlank()) acc.findCoordsByText(step.target) else null)

    private fun captureBitmapClean(acc: AssistantAccessibilityService?): android.graphics.Bitmap? {
        if (acc == null) return null
        val latch = CountDownLatch(1)
        handler.post { mascotView.visibility = android.view.View.INVISIBLE; speechBubble?.visibility = android.view.View.INVISIBLE; panelView?.visibility = android.view.View.INVISIBLE; latch.countDown() }
        latch.await()
        Thread.sleep(80)
        val b = ArtKit.shot(acc)
        handler.post { mascotView.visibility = android.view.View.VISIBLE; speechBubble?.visibility = android.view.View.VISIBLE; panelView?.visibility = android.view.View.VISIBLE }
        return b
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

    private fun performUnblockedDrawStrokes(acc: AssistantAccessibilityService, strokes: List<List<Pair<Int, Int>>>): Boolean =
        unblocked(50L, 160L) { acc.drawStrokes(strokes) { cancelFlag.get() } }

    private fun performUnblockedDraw(acc: AssistantAccessibilityService, pts: List<Pair<Int, Int>>): Boolean =
        unblocked(50L, (pts.size * 75L).coerceIn(300L, 2300L)) { acc.drawPath(pts) }

    @Volatile private var lastMarks: List<android.graphics.Point> = emptyList()

    private fun nv(v: Double, size: Int): Int = Math.round(v * 1000.0 / size).toInt()

    /** Элементы экрана → координаты 0..1000 (как на сетке скриншота). */
    private fun normScreen(json: String, sw: Int, sh: Int): String = try {
        val a = org.json.JSONArray(json)
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            for (k in listOf("x", "l", "r")) if (o.has(k)) o.put(k, nv(o.getDouble(k), sw))
            for (k in listOf("y", "t", "b")) if (o.has(k)) o.put(k, nv(o.getDouble(k), sh))
        }
        a.toString()
    } catch (_: Exception) { json }

    private fun normText(t: String, sw: Int, sh: Int): String =
        t.replace(Regex("@\\((\\d+),(\\d+)\\)")) { m -> "@(${nv(m.groupValues[1].toDouble(), sw)},${nv(m.groupValues[2].toDouble(), sh)})" }
         .replace(Regex("\\[(\\d+),(\\d+),(\\d+),(\\d+)\\]")) { m ->
            "[${nv(m.groupValues[1].toDouble(), sw)},${nv(m.groupValues[2].toDouble(), sh)},${nv(m.groupValues[3].toDouble(), sw)},${nv(m.groupValues[4].toDouble(), sh)}]" }

    /** Ответ модели (0..1000) → пиксели экрана. Если модель всё же дала пиксели (>1000) — не трогаем. */
    private fun denorm(s: AgentStep, sw: Int, sh: Int): AgentStep {
        val all = ArrayList<Int>()
        all += listOf(s.x, s.y, s.x2, s.y2)
        s.points.forEach { all += it.first; all += it.second }
        if (!s.normalized) s.strokes.forEach { st -> st.forEach { all += it.first; all += it.second } }
        s.steps.forEach { all += listOf(it.x, it.y, it.x2, it.y2); it.fingers.forEach { f -> all += f.take(4) } }
        all += s.canvas
        if (all.any { it > 1000 }) return s
        fun cx(v: Int) = if (v <= 0) v else (v * sw / 1000).coerceIn(1, sw - 1)
        fun cy(v: Int) = if (v <= 0) v else (v * sh / 1000).coerceIn(1, sh - 1)
        return s.copy(
            x = cx(s.x), y = cy(s.y), x2 = cx(s.x2), y2 = cy(s.y2),
            points = s.points.map { cx(it.first) to cy(it.second) },
            strokes = if (s.normalized) s.strokes else s.strokes.map { st -> st.map { cx(it.first) to cy(it.second) } },
            steps = s.steps.map { t -> t.copy(x = cx(t.x), y = cy(t.y), x2 = cx(t.x2), y2 = cy(t.y2),
                fingers = t.fingers.map { f -> f.mapIndexed { i, v -> if (i > 3) v else if (i % 2 == 0) cx(v) else cy(v) } }) },
            canvas = if (s.canvas.size == 4) listOf(cx(s.canvas[0]), cy(s.canvas[1]), cx(s.canvas[2]), cy(s.canvas[3])) else s.canvas
        )
    }

    private fun captureCleanAnnotated(acc: AssistantAccessibilityService?, fast: Boolean = false): Pair<String?, String> {
        if (acc == null) return null to ""
        val latch = CountDownLatch(1)
        handler.post {
            mascotView.visibility = android.view.View.INVISIBLE
            speechBubble?.visibility = android.view.View.INVISIBLE
            panelView?.visibility = android.view.View.INVISIBLE
            stopView?.visibility = android.view.View.INVISIBLE
            latch.countDown()
        }
        latch.await()
        Thread.sleep(55)
        val res = acc.captureAnnotatedScreenBase64(fast, lastMarks)
        handler.post {
            mascotView.visibility = android.view.View.VISIBLE
            speechBubble?.visibility = android.view.View.VISIBLE
            panelView?.visibility = android.view.View.VISIBLE
            stopView?.visibility = android.view.View.VISIBLE
        }
        return res
    }

    private fun toggleMiniMode() {
        isMini = !isMini
        val sz = curSize()
        mascotParams.width = sz
        mascotParams.height = sz
        windowManager.updateViewLayout(mascotView, mascotParams)
        miku.react("hop") { updateAnim() }
    }

    private fun showUndertaleSpeech(rawText: String, onComplete: (() -> Unit)? = null, emotion: String = "") {
        val fullText = if (Gender.isMale(prefs)) Gender.fix(rawText) else rawText
        val displayText = UndertaleSpeaker.stripTags(fullText).ifBlank { fullText }
        if (emotion.isNotBlank()) emotionAnim(emotion)?.let { playFun(it, 2400) }
        stopTypingFlag.set(false)
        handler.post {
            if (speechBubble == null) {
                refreshTheme()
                val m = resources.displayMetrics
                val w = (m.widthPixels * 0.90).toInt()
                val x0 = (m.widthPixels - w) / 2
                val box = SpeechBubbleView(this, th.accent, th.accent2, th.heroFill or 0xFF000000.toInt(), modelTitle(),
                    { stopAll(); speechTextView?.let { it.text = it.text.toString().removeSuffix(" ▍") + " ⏹" } }, { hideSpeechBubble() })
                box.setMaxTextHeight((m.heightPixels * 0.34).toInt())
                val mc = mascotParams.x + curSize() / 2
                val below = mascotParams.y < m.heightPixels * 0.45
                box.setTail(!below, ((mc - x0).toFloat() / w).coerceIn(0.1f, 0.9f))
                // высота реплики целиком — чтобы пузырь над Мику не наползал на неё, пока печатается
                box.textView.text = displayText
                box.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(m.heightPixels, android.view.View.MeasureSpec.AT_MOST))
                val fullH = box.measuredHeight
                box.textView.text = ""
                val gap = 6
                val y = (if (below) mascotParams.y + curSize() + gap else mascotParams.y - fullH - gap).coerceIn(40, (m.heightPixels - fullH - 40).coerceAtLeast(40))
                val lp = WindowManager.LayoutParams(
                    w,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = x0
                    this.y = y
                }
                makeDraggable(box, lp)
                speechBubble = box
                speechTextView = box.textView
                box.alpha = 0f
                windowManager.addView(box, lp)
                box.post { box.playIn() }
            }
            speechTextView?.text = ""
            if (prefs.ttsEnabled) speaker.speak(fullText, emotion)
            reactToText(displayText)
            speaking = true
            (speechBubble as? SpeechBubbleView)?.setSpeaking(true)
            updateAnim()

            thread {
                val sb = StringBuilder()
                val speed = prefs.typeSpeedMs.toLong().coerceAtLeast(8L)
                for (ch in displayText) {
                    if (stopTypingFlag.get()) break
                    sb.append(ch)
                    val snap = sb.toString()
                    handler.post { speechTextView?.text = snap + " ▍" }
                    if (!ch.isWhitespace() && prefs.beepEnabled) {
                        speaker.playChar(ch, prefs.beepVolume)
                    }
                    Thread.sleep(speed)
                }
                handler.post {
                    speechTextView?.let { it.text = it.text.toString().removeSuffix(" ▍") }
                    speaking = false; (speechBubble as? SpeechBubbleView)?.setSpeaking(false); updateAnim()
                }
                onComplete?.let { handler.post(it) }
            }
        }
    }

    private fun hideSpeechBubble() {
        stopTypingFlag.set(true)
        speaker.stopSpeaking()
        handler.post {
            val b = speechBubble ?: return@post
            speechBubble = null
            speechTextView = null
            val remove = { try { windowManager.removeView(b) } catch (_: Exception) {} }
            if (b is SpeechBubbleView) b.playOut(remove) else remove()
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
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
                                "Сервис речи Google оборвал связь (код 11). Проверь интернет/VPN или скачай офлайн-пакет русского языка в настройках Google."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                                "Нет разрешения на микрофон."
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                                "Не расслышала речь, попробуй сказать чуть громче."
                            else -> "Не расслышала (код $error). Попробуй ещё раз."
                        }
                        showUndertaleSpeech(msg)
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

    private fun dismissPanel() {
        val v = panelView ?: return
        panelView = null
        try { windowManager.removeView(v) } catch (_: Exception) {}
        updateAnim()
    }

    /** Круглое меню вокруг Мику: цвета и имя — из текущей модели. */
    private fun toggleRadialMenu() {
        if (panelView == null && (isThinking || speaking || agentMoving)) { stopAll(); if (isThinking) showUndertaleSpeech("Остановлено!"); return }
        if (panelView != null) { dismissPanel(); return }
        refreshTheme()
        val ctx = this
        fun mk(ic: Ic, label: String, a: () -> Unit) = RadialMenu.Item(ic, label, a)
        val items = listOf(
            mk(Ic.MIC, "Голос") { dismissPanel(); startVoiceInput { spoken -> executeGoal(spoken) } },
            mk(Ic.TORCH, "Фонарь") { dismissPanel()
                try {
                    val cm = getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                    val id = cm.cameraIdList.firstOrNull()
                    if (id != null) { torchOn = !torchOn; cm.setTorchMode(id, torchOn); showUndertaleSpeech(if (torchOn) "🔦 Фонарик включён!" else "Фонарик выключен.") }
                } catch (_: Exception) { showUndertaleSpeech("Не удалось переключить фонарик.") } },
            mk(Ic.TIMER, "Таймер") { dismissPanel(); timerEndMs = System.currentTimeMillis() + 25 * 60 * 1000L; showUndertaleSpeech("⏱ Запустила таймер фокуса на 25 минут!") },
            mk(Ic.SCAN, "Скан") { dismissPanel(); showUndertaleSpeech(PhoneMonitor.formatReport(PhoneMonitor.scan(ctx))) },
            mk(Ic.CAMERA, "Камера") { dismissPanel(); executeCameraLook("Расскажи, что ты видишь передо мной?", false) },
            mk(Ic.SOUND, "Звук") { dismissPanel()
                if (InternalAudioService.isListening) { stopService(Intent(ctx, InternalAudioService::class.java)); showUndertaleSpeech("Перестала слушать звук внутри телефона.") }
                else startActivity(Intent(ctx, AudioCaptureActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }) },
            mk(Ic.NOTE, "Заметки") { dismissPanel(); showUndertaleSpeech(if (prefs.quickNotes.isBlank()) "Заметок пока нет. Открой «Команду» и напиши текст!" else "Заметки:\n" + prefs.quickNotes) },
            mk(Ic.CLIP, "Буфер") { dismissPanel()
                val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                if (clip.isNotEmpty()) executeGoal("Помоги с текстом: $clip") else showUndertaleSpeech("Буфер пуст.") },
            mk(Ic.HISTORY, "История") { dismissPanel()
                val hist = prefs.getHistory().takeLast(6).joinToString("\n") { "${it.first}: ${it.second}" }
                showUndertaleSpeech(if (hist.isBlank()) "История пока пуста." else hist) },
            mk(Ic.DANCE, "Танец") { dismissPanel(); playFun("dance", 6000); showUndertaleSpeech("Танцуем! ♪") },
            mk(Ic.MASK, "Эмоции") { dismissPanel(); runAnimDemo() },
            mk(Ic.BELL, "Уведом.") { dismissPanel(); thread { showNotificationDigest(true) } },
            mk(Ic.STOP, "Стоп") { dismissPanel(); stopAll(); showUndertaleSpeech("Остановлено!") },
            mk(Ic.CLOSE, "Убрать") { prefs.mascotDismissed = true; dismissPanel(); stopSelf() }
        )
        val center = mk(Ic.PLAY, "Команда") { dismissPanel(); showCommandBar() }
        val menu = RadialMenu(this, items, center, th.accent, th.accent2, th.heroFill or 0xFF000000.toInt(), modelTitle())
        val S = RadialMenu.sizePx(this)
        val m = resources.displayMetrics
        val mc = mascotParams.x + curSize() / 2; val my = mascotParams.y + curSize() / 2
        val pp = WindowManager.LayoutParams(S, S, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (mc - S / 2).coerceIn(0, (m.widthPixels - S).coerceAtLeast(0)); y = (my - S / 2).coerceIn(0, (m.heightPixels - S).coerceAtLeast(0))
        }
        panelView = menu
        menu.alpha = 0f; menu.scaleX = 0.6f; menu.scaleY = 0.6f
        windowManager.addView(menu, pp)
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(1.3f)).start()
        playFun("wave", 0)
    }

    /** Компактная строка ввода команды (вместо старой большой панели). */
    private fun showCommandBar() {
        refreshTheme()
        val m = resources.displayMetrics
        val bar = CommandBarView(this, th.accent, th.accent2, th.heroFill or 0xFF000000.toInt(), modelTitle(),
            { cmd -> dismissPanel(); cancelFlag.set(false); executeGoal(cmd) },
            { dismissPanel(); startVoiceInput { spoken -> executeGoal(spoken) } },
            { note ->
                prefs.quickNotes = (prefs.quickNotes + "\n• " + note).trim()
                dismissPanel(); showUndertaleSpeech("Записала!\n" + prefs.quickNotes)
            },
            { dismissPanel() })
        val pp = WindowManager.LayoutParams(
            (m.widthPixels * 0.92).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (m.widthPixels * 0.04).toInt(); y = (m.heightPixels * 0.18).toInt()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        }
        makeDraggable(bar, pp)
        panelView = bar
        bar.scaleX = 0.88f; bar.scaleY = 0.88f; bar.alpha = 0f
        windowManager.addView(bar, pp)
        bar.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(240).setInterpolator(android.view.animation.OvershootInterpolator(1.2f)).start()
        bar.input.requestFocus()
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
        updateAnim()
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
                if (!isSleeping) updateAnim()
            }, 1200)
        }
    }

    private fun executeGoal(goal: String) {
        cancelFlag.set(false)
        lastMarks = emptyList()
        realtime = false
        Relationship.shouldRefuse(this, goal)?.let { line ->
            prefs.appendHistory("Вы", goal); prefs.appendHistory("Мику", line)
            playFun("sad", 3000); showUndertaleSpeech(line); return
        }
        Regex("^(научись|правило)\\s*[:：]\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(goal.trim())?.let { m ->
            prefs.appendHistory("Вы", goal)
            Lessons.teach(this, "", m.groupValues[2])
            showUndertaleSpeech("Запомнила правило! 🎓")
            return
        }
        prefs.appendHistory("Вы", goal)
        isThinking = true
        updateAnim()
        showUndertaleSpeech("Думаю...")

        thread {
            val stepHistory = mutableListOf<String>()
            val okPath = mutableListOf<String>(); var outcome = 0; var lastApp = ""
            if (prefs.workMode == "agent") { showStopButton(); emote("begin", false) }
            if (Modules.isOn(prefs, "chess")) Engines.warm(this)
            var engineTapsLeft = 0; var guardRejects = 0; var engineConsec = 0; var lastEngineMove = ""
            try {
                val acc = AssistantAccessibilityService.instance
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                val maxSteps = if (prefs.workMode == "agent") 30 else 1

                val sw = resources.displayMetrics.widthPixels
                val sh = resources.displayMetrics.heightPixels
                val failedTaps = mutableListOf<Triple<String, Pair<Int, Int>, String>>()

                for (stepNum in 1..maxSteps) {
                    if (cancelFlag.get()) break
                    val screen = acc?.dumpScreenElements() ?: "[]"
                    val (screenB64, btnList0) = captureCleanAnnotated(acc, realtime)
                    val btnList = if (realtime || acc == null) btnList0 else btnList0 + " | Области экрана: " + acc.largestAreas()
                    val dw = acc?.lastShotW?.takeIf { it > 0 } ?: sw
                    val dh = acc?.lastShotH?.takeIf { it > 0 } ?: sh
                    val rawStep = AgentBrain.decideNextStep(prefs, goal, normScreen(screen, dw, dh) + "\nПронумерованные кнопки: " + normText(btnList, dw, dh), screenB64, dw, dh, stepHistory, clip, envInfo(), memoNote(goal))
                    val step = denorm(rawStep, dw, dh)
                    if (cancelFlag.get()) break
                    if (stepNum == 1) Relationship.onMessage(this, rawStep.tone, rawStep.risk, goal)
                    if (rawStep.lesson.isNotBlank()) Lessons.add(this, appLabel(AssistantAccessibilityService.currentPkg), rawStep.lesson, goal = goal)
                    realtime = step.realtime
                    if (step.remember.isNotBlank()) prefs.addFact(step.remember)
                    if (step.emotion.isNotBlank()) playEmotion(step.emotion)

                    if (step.reply.isNotBlank() && step.action != "engine") {
                        showUndertaleSpeech(step.reply, emotion = step.emotion)
                        prefs.appendHistory("Мику", UndertaleSpeaker.stripTags(step.reply).ifBlank { step.reply })
                    }

                    if (step.action == "done" && prefs.workMode == "agent") outcome = 1
                    if (prefs.workMode != "agent" || step.action == "done" || step.action == "ask") {
                        handler.post { playFun("happy", 2500) }
                        break
                    }

                    // Системные действия: работают и без нажатий по экрану
                    if (step.action in PhoneControl.SYSTEM_ACTIONS) {
                        val risky = step.requiresConfirm || step.action in setOf("sms", "dial", "power_menu", "lock_screen") || (step.action == "root" && RootShell.needsConfirm(step.text))
                        if (prefs.safeMode && risky && !askUserConfirm("${step.action}: ${step.target} ${step.text}")) {
                            showUndertaleSpeech("Хорошо, отменяю!")
                            break
                        }
                        var engineOut = ""
                        val okSys = when (step.action) {
                            "engine" -> {
                                engineConsec++
                                engineOut = Engines.run(this, prefs, step.target, step.text)
                                val mv = Regex("STOCKFISH: ([a-h][1-8][a-h][1-8])([qrbn]?)").find(engineOut)
                                var played = false
                                if (mv != null && acc != null && step.x2 > step.x && step.y2 > step.y) {
                                    val flip = step.target.endsWith("flip")
                                    fun sq(q: String): Pair<Int, Int> {
                                        var f = q[0] - 'a'; var r = 8 - (q[1] - '0')
                                        if (flip) { f = 7 - f; r = 7 - r }
                                        return (step.x + (step.x2 - step.x) * (2 * f + 1) / 16) to (step.y + (step.y2 - step.y) * (2 * r + 1) / 16)
                                    }
                                    val m4 = mv.groupValues[1]; val a = sq(m4.substring(0, 2)); val b = sq(m4.substring(2, 4))
                                    played = unblocked(40L, 100L) { acc.runTouchSequence(listOf(TouchStep("tap", a.first, a.second), TouchStep("wait", ms = 120L), TouchStep("tap", b.first, b.second), TouchStep("wait", ms = 250L))) { cancelFlag.get() } > 0 }
                                    if (played) { engineOut = "ХОД $m4 СДЕЛАН автоматически." + (if (mv.groupValues[2].isNotEmpty()) " Выбери фигуру превращения." else "") + " Теперь wait 2500 мс и новый скриншот; ходи снова, только когда очередь твоей стороны."; engineTapsLeft = 0; lastEngineMove = ""; engineConsec = 0 }
                                }
                                if (!played) {
                                    val got = engineOut.startsWith("ЛУЧШИЙ ХОД STOCKFISH")
                                    engineTapsLeft = if (got) 2 else 0
                                    lastEngineMove = if (got) engineOut.substringBefore(" Если король") else ""
                                    if (engineConsec >= 2) engineOut += " ВНИМАНИЕ: engine вызван несколько раз подряд без хода. Вероятно, сейчас ход СОПЕРНИКА: сделай wait amount=3000 и перечитай позицию; ходи, только когда очередь твоей стороны."
                                }
                                !engineOut.startsWith("ОШИБКА") && !engineOut.contains("не установлен")
                            }
                            "read_notifications" -> { showNotificationDigest(true); true }
                            "root" -> runRoot(step)
                            "paint_setup" -> denormSetup(step.setupJson, dw, dh)?.let { Painter.parseSetup(it); true } ?: false
                            "trace" -> denormSetup(step.setupJson, dw, dh)?.let { tj ->
                                val bmp = if (tj.optString("path").isBlank()) captureBitmapClean(acc) else null
                                val n = if (acc == null) 0 else unblocked(60L, 200L) { ArtKit.trace(acc, tj, bmp) { cancelFlag.get() } }
                                if (n < 0) showUndertaleSpeech("Сначала нужна настройка холста — paint_setup.")
                                n > 0
                            } ?: false
                            "game_setup" -> denormSetup(step.setupJson, dw, dh)?.let { GameControls.set(it); true } ?: false
                            else -> PhoneControl.execute(this, acc, step)
                        }
                        if (step.action == "engine") showUndertaleSpeech("♟ " + engineOut.substringBefore(" Если король").take(170))
                        if (step.action != "engine") engineConsec = 0
                        stepHistory.add("${step.action}(${step.target}) -> executed=$okSys" + if (engineOut.isNotBlank()) " | РЕЗУЛЬТАТ ДВИЖКА: $engineOut" else "")
                        if (!okSys) showUndertaleSpeech("Не получилось выполнить «${step.action}». Возможно, нужно включить Спец. возможности.")
                        Thread.sleep(if (step.action == "engine") 100L else 450L)
                        continue
                    }

                    if (acc == null) {
                        showUndertaleSpeech("Включи Спец. возможности в настройках, чтобы я могла нажимать!")
                        break
                    }
                    // Защита: не нажимать на собственное приложение
                    if (acc.foregroundPackageName() == packageName && step.action in setOf("click", "type", "swipe", "draw", "long_press", "double_tap", "tap_seq", "drag", "pinch_in", "pinch_out")) {
                        showUndertaleSpeech("Сейчас открыто моё приложение — я не буду нажимать сама на себя. Открой нужное приложение или скажи «открой …».")
                        break
                    }

                    if (prefs.safeMode && step.requiresConfirm) {
                        if (!askUserConfirm("${step.action}: ${step.target} ${step.text}")) {
                            showUndertaleSpeech("Хорошо, отменяю!")
                            break
                        }
                    }

                    // Шахматы: нажатия по доске разрешены только после ответа Stockfish (модель не должна играть сама)
                    val boardTap = step.action in setOf("tap_seq", "drag", "sequence") ||
                        (step.action in setOf("click", "long_press", "double_tap") && step.elementId <= 0 && step.target.isBlank())
                    if (Modules.isOn(prefs, "chess") && boardTap) {
                        val fgp = acc.foregroundPackageName().lowercase()
                        if (fgp.contains("chess") || fgp.contains("lichess")) {
                            if (engineTapsLeft <= 0) {
                                guardRejects++
                                stepHistory.add("${step.action} -> ОТКЛОНЕНО: в шахматах ходи ТОЛЬКО по ответу движка. Сначала action=\"engine\", target=\"chess\", text=<FEN позиции>, потом делай его ход.")
                                if (guardRejects >= 4) { showUndertaleSpeech("Не могу получить ход от движка — останавливаюсь."); break }
                                Thread.sleep(200); continue
                            }
                            engineTapsLeft = if (step.action in setOf("click", "long_press", "double_tap")) engineTapsLeft - 1 else 0
                            guardRejects = 0; engineConsec = 0
                        }
                    }

                    val foregroundBefore = acc.foregroundPackageName()
                    // запоминаем, куда нажимаем, — на следующем скриншоте это будут красные крестики
                    run {
                        val marks = ArrayList<android.graphics.Point>()
                        if (step.action in setOf("click", "long_press", "double_tap", "type", "pinch_in", "pinch_out")) pointFor(step, acc)?.let { marks.add(it) }
                        if (step.action in setOf("swipe", "drag") && step.x > 0) { marks.add(android.graphics.Point(step.x, step.y)); marks.add(android.graphics.Point(step.x2, step.y2)) }
                        step.points.take(8).forEach { marks.add(android.graphics.Point(it.first, it.second)) }
                        step.steps.take(10).forEach { t -> if (t.x > 0) marks.add(android.graphics.Point(t.x, t.y)); if (t.x2 > 0) marks.add(android.graphics.Point(t.x2, t.y2)) }
                        step.strokes.take(3).forEach { st -> if (!step.normalized && st.isNotEmpty()) marks.add(android.graphics.Point(st[0].first, st[0].second)) }
                        lastMarks = marks
                    }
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
                        "long_press" -> {
                            val pt = pointFor(step, acc)
                            if (pt != null) { walkToAndWait(pt.x, pt.y); unblocked(60L, 200L) { acc.longPress(pt.x, pt.y, if (step.amount > 0) step.amount.toLong() else 650L) } } else false
                        }
                        "double_tap" -> {
                            val pt = pointFor(step, acc)
                            if (pt != null) { walkToAndWait(pt.x, pt.y); unblocked(60L, 200L) { acc.doubleTap(pt.x, pt.y) } } else false
                        }
                        "tap_seq" -> {
                            if (step.points.isNotEmpty()) { walkToAndWait(step.points[0].first, step.points[0].second); unblocked(60L, 200L) { acc.tapSequence(step.points) } } else false
                        }
                        "drag" -> {
                            if (step.x > 0 && step.y > 0 && step.x2 > 0 && step.y2 > 0) {
                                walkToAndWait(step.x, step.y)
                                unblocked(50L, 250L) { acc.drag(step.x, step.y, step.x2, step.y2, if (step.amount > 0) step.amount.toLong() else 700L) }
                            } else false
                        }
                        "pinch_in", "pinch_out" -> {
                            val pt = pointFor(step, acc) ?: android.graphics.Point(sw / 2, sh / 2)
                            unblocked(50L, 250L) { acc.pinch(pt.x, pt.y, step.action == "pinch_out") }
                        }
                        "camera_look", "camera_front" -> {
                            val b64 = CameraEyeHelper.captureSingleFrameBase64(this, step.action == "camera_front")
                            val ans = if (b64 != null) AgentBrain.describeCameraView(prefs, goal, b64)
                                      else "Дай разрешение на камеру в настройках!"
                            showUndertaleSpeech(ans)
                            prefs.appendHistory("Мику", ans)
                            break
                        }
                        "paint" -> {
                            val la = if (step.layersJson.isNotBlank()) org.json.JSONArray(step.layersJson).let { if (noHatch(goal)) hatchFree(it) else it } else null
                            if (la == null) false else {
                                val n = unblocked(60L, 200L) { Painter.run(acc, la, if (step.canvas.size == 4) DrawCompiler.Canvas(step.canvas[0], step.canvas[1], step.canvas[2], step.canvas[3]) else null) { cancelFlag.get() } }
                                if (n < 0) { showUndertaleSpeech("Сначала нужно найти холст и инструменты — делаю настройку рисования."); false } else n > 0
                            }
                        }
                        "sequence", "multi_touch" -> {
                            if (step.steps.isNotEmpty()) unblocked(40L, 100L) { acc.runTouchSequence(step.steps) { cancelFlag.get() } > 0 } else false
                        }
                        "draw" -> {
                            val cv = if (step.canvas.size == 4) DrawCompiler.Canvas(step.canvas[0], step.canvas[1], step.canvas[2], step.canvas[3]) else DrawCompiler.Canvas(0, 0, sw, sh)
                            val compiled = if (step.shapesJson.isNotBlank() || step.normalized)
                                DrawCompiler.compile(cv, if (step.shapesJson.isNotBlank()) org.json.JSONArray(step.shapesJson).let { if (noHatch(goal)) dropFill(it) else it } else null, step.strokes, step.normalized)
                            else step.strokes
                            if (compiled.isNotEmpty() && (step.shapesJson.isNotBlank() || step.normalized)) {
                                walkToAndWait(compiled[0][0].first, compiled[0][0].second)
                                performUnblockedDrawStrokes(acc, compiled)
                            } else if (step.strokes.isNotEmpty()) {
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
                    Thread.sleep(if (step.action == "open_app") 1100 else if (realtime) 120 else 500)
                    val screenAfter = acc.dumpScreenElements()
                    val foregroundAfter = acc.foregroundPackageName()
                    val stateChanged = screenAfter != screen || foregroundAfter != foregroundBefore
                    stepHistory.add("${step.action}(${step.target}) at=(${rawStep.x},${rawStep.y})->(${rawStep.x2},${rawStep.y2}) pts=${rawStep.points.take(4)} -> executed=$ok; stateChanged=$stateChanged; foreground=$foregroundAfter; after=${screenAfter.take(700)}")
                    if (ok && stateChanged) { okPath.add(step.action + if (step.target.isNotBlank()) "(" + step.target.take(24) + ")" else ""); lastApp = appLabel(foregroundAfter) }
                    if (step.action in setOf("click", "long_press", "double_tap") && rawStep.x > 0 && rawStep.y > 0) {
                        if (!ok || !stateChanged) failedTaps.add(Triple(step.action, rawStep.x to rawStep.y, step.target))
                        else if (failedTaps.isNotEmpty()) {
                            val f = failedTaps.last()
                            if (Math.abs(f.second.first - rawStep.x) > 12 || Math.abs(f.second.second - rawStep.y) > 12)
                                Lessons.add(this, appLabel(foregroundAfter), "Цель «${step.target.ifBlank { "кнопка" }}»: нажатие в (${f.second.first},${f.second.second}) не сработало, сработало около (${rawStep.x},${rawStep.y}) [0..1000]. Целься в центр значка.")
                            failedTaps.clear()
                        }
                    }
                    if (!ok) {
                        showUndertaleSpeech("Не получилось выполнить этот шаг. Перепроверяю экран и ищу другой путь…")
                    } else if (!stateChanged && step.action in listOf("click", "open_app", "type", "scroll_down", "scroll_up")) {
                        showUndertaleSpeech("Экран не изменился — проверю, не промахнулась ли я.")
                    }
                    // A repeated identical failed action is a loop, not progress.
                    val repeatedFailure = stepHistory.takeLast(3).count { it.contains("executed=false") && it.substringBefore(" ->") == stepHistory.last().substringBefore(" ->") }
                    if (repeatedFailure >= 2) {
                        showUndertaleSpeech("Два раза не получилось. Останавливаюсь, чтобы не зациклиться.")
                        outcome = -1
                        break
                    }
                }
            } catch (_: Exception) {
                if (!cancelFlag.get()) showUndertaleSpeech("Ой, что-то пошло не так... Попробуй повторить чуть позже!")
            } finally {
                hideStopButton()
                if (!cancelFlag.get() && outcome != 0) {
                    emote(if (outcome > 0) "success" else "fail", false)
                    Lessons.feedback(this, outcome > 0)
                    if (outcome > 0 && okPath.size in 2..8) Lessons.recipe(this, lastApp, goal, okPath)
                }
                handler.postDelayed({
                    isThinking = false
                    if (!isSleeping) updateAnim()
                }, 1400)
            }
        }
    }

    /** Мгновенная остановка: речь, печать, запрос к нейросети, шаги агента. */
    private fun stopAll() {
        cancelFlag.set(true)
        hideStopButton()
        stopTypingFlag.set(true)
        realtime = false
        speaker.stopSpeaking()
        AgentBrain.cancelCurrent()
        onMain {
            speaking = false; isThinking = false; agentMoving = false; funAnim = null
            miku.react("blink") { updateAnim() }
            updateAnim()
        }
    }

    private fun reactToSystemEvent(kind: String) {
        val woke = isSleeping
        if (isSleeping) { isSleeping = false; lastInteractTime = System.currentTimeMillis(); miku.play("idle", true) }
        if (isThinking || agentMoving) return
        val say = when (kind) {
            "screenshot" -> {
                playFun("surprised", 0)
                handler.postDelayed({ playFun("wink", 0) }, 900)
                listOf("Щёлк! Скриншот 📸 Что-то интересное?", "Ой, ты сфоткал экран! Я успела сделать лицо получше!", "Скриншот сохранён… надеюсь, я хорошо вышла!").random()
            }
            "recording" -> {
                playFun("sparkle", 3500)
                listOf("Запись пошла! 🎬 Я постараюсь не мешать.", "Идёт запись экрана — буду вести себя прилично!", "Камера, мотор! Я готова, если что.").random()
            }
            else -> return
        }
        showUndertaleSpeech(say)
    }

    private fun appLabel(pkg: String?): String = if (pkg.isNullOrBlank()) "" else try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }

    private fun memoNote(goal: String): String {
        val parts = ArrayList<String>()
        parts.add(Relationship.promptNote(this))
        if (Relationship.isCrisis(goal)) parts.add("ВАЖНО: пользователю, возможно, плохо. Ответь тепло и бережно, без упрёков и шуток, предложи поговорить с близким человеком или позвонить в экстренную/кризисную службу своей страны. Не выполняй действий на экране.")
        val les = Lessons.forPrompt(this, appLabel(AssistantAccessibilityService.currentPkg), goal)
        if (les.isNotBlank()) parts.add(les)
        if (prefs.rootEnabled) parts.add("Root-режим: " + if (RootShell.available()) "ВКЛЮЧЁН" else "включён, но root на телефоне не найден")
        return parts.joinToString("\n")
    }

    /** Координаты внутри setup (x,y,r, canvas) из 0..1000 в пиксели. */
    private fun denormSetup(json: String, dw: Int, dh: Int): org.json.JSONObject? = try {
        val o = org.json.JSONObject(json)
        fun walk(x: Any?) {
            when (x) {
                is org.json.JSONObject -> {
                    if (x.has("x") && x.has("y") && x.optDouble("x") <= 1000 && x.optDouble("y") <= 1000) {
                        x.put("x", (x.getDouble("x") * dw / 1000).toInt().coerceIn(1, dw - 1)); x.put("y", (x.getDouble("y") * dh / 1000).toInt().coerceIn(1, dh - 1))
                        if (x.has("r")) x.put("r", (x.getDouble("r") * dw / 1000).toInt())
                        for (k in listOf("x0", "x2")) if (x.has(k)) x.put(k, (x.getDouble(k) * dw / 1000).toInt().coerceIn(1, dw - 1))
                        for (k in listOf("y0", "y2")) if (x.has(k)) x.put(k, (x.getDouble(k) * dh / 1000).toInt().coerceIn(1, dh - 1))
                    }
                    for (k in x.keys().asSequence().toList()) walk(x.get(k))
                }
                is org.json.JSONArray -> for (i in 0 until x.length()) walk(x.get(i))
            }
        }
        walk(o)
        o.optJSONArray("canvas")?.let { c -> if (c.length() == 4 && (0 until 4).all { c.optInt(it) <= 1000 }) {
            c.put(0, c.optInt(0) * dw / 1000); c.put(1, c.optInt(1) * dh / 1000); c.put(2, c.optInt(2) * dw / 1000); c.put(3, c.optInt(3) * dh / 1000) } }
        o
    } catch (_: Exception) { null }

    private fun runRoot(step: AgentStep): Boolean {
        if (!prefs.rootEnabled) { showUndertaleSpeech("Root-режим выключен в настройках приложения."); return false }
        if (!RootShell.available()) { showUndertaleSpeech("Root-доступ на этом телефоне не найден."); return false }
        RootShell.validate(step.text)?.let { showUndertaleSpeech(it); return false }
        return if (step.text.trim().startsWith("input")) unblocked(60L, 200L) { RootShell.exec(step.text).first } else RootShell.exec(step.text).first
    }

    /** Мику уходит: прощается, стирает свои данные и предлагает системное удаление (его подтверждает пользователь). */
    private fun farewell() {
        Relationship.leave(this)
        playFun("sad", 12000)
        showUndertaleSpeech("Я предупреждала всю неделю… Прощай. Я ухожу и больше не вернусь. (Системе понадобится твоё подтверждение удаления.)")
        handler.postDelayed({
            prefs.wipeAll(); ModelPack.reset(this)
            try { startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            stopSelf()
        }, 11000L)
    }

    private fun playEmotion(e: String) {
        when (e.lowercase()) {
            "happy" -> playFun("happy", 3500)
            "love" -> playFun("love", 3500)
            "laugh" -> playFun("laugh", 3000)
            "surprised" -> playFun("surprised", 0)
            "sad" -> playFun("sad", 3500)
            "shy" -> playFun("shy", 0)
            "wink" -> playFun("wink", 0)
            "angry" -> playFun("angry", 2500)
        }
    }

    private fun reactToApp(pkg: String) {
        val now = System.currentTimeMillis()
        if (isSleeping || isThinking || agentMoving || panelView != null || now - lastAppReact < 90000L || Math.random() > 0.45) return
        val p = pkg.lowercase()
        lastAppReact = now
        when {
            listOf("game", "chess", "supercell", "roblox", "mojang", "puzzle", "unity").any { it in p } -> { playFun("sparkle", 3000); if (Math.random() < 0.5) showUndertaleSpeech("О, игры! Если захочешь — сыграю с тобой.") }
            listOf("youtube", "netflix", "twitch", "tiktok", "video").any { it in p } -> playFun("look", 0)
            listOf("camera").any { it in p } -> { playFun("wink", 0); showUndertaleSpeech("Скажи «сыр»!") }
            listOf("music", "spotify", "yandex.music", "deezer").any { it in p } -> playFun("dance", 4500)
            listOf("telegram", "whatsapp", "vkontakte", "viber", "messenger").any { it in p } -> playFun("wave", 0)
            listOf("chrome", "browser", "firefox", "opera").any { it in p } -> playFun("peek", 0)
            listOf("photos", "gallery").any { it in p } -> playFun("sparkle", 2600)
            listOf("maps", "navigator", "taxi").any { it in p } -> playFun("nod", 0)
            listOf("bank", "sber", "tinkoff", "wallet").any { it in p } -> { playFun("peek", 0); if (Math.random() < 0.5) showUndertaleSpeech("Я не подглядываю!") }
            listOf("calculator", "calc").any { it in p } -> playFun("think", 2200)
            listOf("clock", "alarm").any { it in p } -> playFun("yawn", 0)
            "settings" in p -> playFun("think", 2500)
            else -> {}
        }
        // ночное напоминание
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        if (h in 1..4 && now - lastNightNudge > 3 * 3600000L && speechBubble == null) {
            lastNightNudge = now
            playFun("yawn", 0)
            showUndertaleSpeech("Уже глубокая ночь… Может, пора спать? Я посторожу телефон!")
        }
    }

    private fun envInfo(): String {
        val cal = java.util.Calendar.getInstance()
        val time = String.format("%02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
        val day = java.text.SimpleDateFormat("EEEE, d MMMM yyyy", java.util.Locale("ru")).format(java.util.Date())
        val bm = getSystemService(BATTERY_SERVICE) as android.os.BatteryManager
        val lvl = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val pkg = AssistantAccessibilityService.currentPkg
        val app = if (pkg.isBlank()) "неизвестно" else try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
        val notifs = if (prefs.notifAI && NotifStore.isEnabled(this)) NotifStore.recent(5).joinToString("; ") { "${it.app}: ${it.title}" } else ""
        return "$day, $time; батарея $lvl%${if (isCharging) " (заряжается)" else ""}; сейчас открыто: $app" + if (notifs.isNotBlank()) "; последние уведомления: $notifs" else ""
    }

    /** Рассказывает об уведомлениях: после разблокировки (manual=false) или по запросу (manual=true). Вызывать из фонового потока. */
    private fun showNotificationDigest(manual: Boolean) {
        if (!NotifStore.isEnabled(this)) {
            if (manual) {
                showUndertaleSpeech("Мне нужен доступ к уведомлениям. Открываю настройки — включи «Miku уведомления»!")
                handler.post { try { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
            }
            return
        }
        val items = if (manual) NotifStore.recent(12) else NotifStore.pending()
        if (items.isEmpty()) { if (manual) showUndertaleSpeech("Новых уведомлений нет — тишина и покой!"); return }
        if (!manual && (isThinking || speechBubble != null)) return
        val text = AgentBrain.summarizeNotifications(prefs, items)
        NotifStore.markShown()
        playFun("surprised", 0)
        showUndertaleSpeech(text)
        prefs.appendHistory("Мику", "(уведомления) " + text.take(300))
    }

    private fun runAnimDemo() {
        val ids = listOf("idle", "walk", "run", "talk", "think", "happy", "hop", "cheer", "laugh", "wave", "dance", "dance_fast",
            "surprised", "love", "shy", "wink", "sparkle", "sad", "angry", "yawn", "sleep", "held")
        fun next(i: Int) {
            if (i >= ids.size || cancelFlag.get()) { updateAnim(); return }
            val id = ids[i]
            funAnim = id; funUntil = System.currentTimeMillis() + 2300L
            miku.play(id, true)
            if (!MikuAnimator.Registry.isLoop(id)) miku.react(id)
            speechTextView?.text = id
            handler.postDelayed({ next(i + 1) }, 2300L)
        }
        cancelFlag.set(false)
        showUndertaleSpeech("Показываю все анимации: ${ids.size} шт.")
        handler.postDelayed({ next(0) }, 900L)
    }

    private var stopView: View? = null

    private fun showStopButton() {
        handler.post {
            if (stopView != null) return@post
            val d = resources.displayMetrics.density
            val sz = (46 * d).toInt()
            val v = TextView(this).apply {
                text = "■"
                textSize = 20f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xCCE53935.toInt()) }
                setOnClickListener { stopAll(); showUndertaleSpeech("Остановлено!") }
            }
            val lp = WindowManager.LayoutParams(sz, sz, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
                .apply { gravity = Gravity.TOP or Gravity.START; x = (8 * d).toInt(); y = (44 * d).toInt() }
            try { windowManager.addView(v, lp); stopView = v } catch (_: Exception) {}
        }
    }

    private fun hideStopButton() {
        handler.post {
            stopView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
            stopView = null
        }
    }

    private fun noHatch(goal: String) =
        Regex("(?iu)без\\s+(штрих|заштрих)|не\\s+(штрихуй|заштриховывай|используй\\s+штрих)").containsMatchIn(goal)

    private fun stripFill(x: Any?) {
        when (x) {
            is org.json.JSONObject -> { x.remove("fill"); x.remove("angle"); x.remove("cross"); x.keys().asSequence().toList().forEach { stripFill(x.opt(it)) } }
            is org.json.JSONArray -> for (i in 0 until x.length()) stripFill(x.opt(i))
        }
    }

    private fun dropFill(arr: org.json.JSONArray): org.json.JSONArray = arr.also { stripFill(it) }

    private fun dropFill(obj: org.json.JSONObject): org.json.JSONObject = obj.also { stripFill(it) }

    private fun centerOf(s: org.json.JSONObject): org.json.JSONArray? {
        if (s.optString("type") !in setOf("circle", "ellipse", "rect", "polygon", "star", "heart")) return null
        val p = s.optJSONArray("pts")
        val cx: Double
        val cy: Double
        when {
            s.has("cx") && s.has("cy") -> { cx = s.optDouble("cx"); cy = s.optDouble("cy") }
            s.has("x") && s.has("y") && s.has("w") && s.has("h") -> { cx = s.optDouble("x") + s.optDouble("w") / 2; cy = s.optDouble("y") + s.optDouble("h") / 2 }
            p != null && p.length() > 0 -> {
                var sx = 0.0
                var sy = 0.0
                for (i in 0 until p.length()) { val q = p.optJSONArray(i) ?: continue; sx += q.optDouble(0); sy += q.optDouble(1) }
                cx = sx / p.length(); cy = sy / p.length()
            }
            s.has("x") && s.has("y") -> { cx = s.optDouble("x"); cy = s.optDouble("y") }
            else -> return null
        }
        return org.json.JSONArray().put(cx).put(cy)
    }

    private fun hatchFree(layers: org.json.JSONArray): org.json.JSONArray {
        val out = org.json.JSONArray()
        for (i in 0 until layers.length()) {
            val l = layers.optJSONObject(i) ?: continue
            val shapes = l.optJSONArray("shapes")
            val pts = org.json.JSONArray()
            if (shapes != null) for (j in 0 until shapes.length()) {
                val sh = shapes.optJSONObject(j) ?: continue
                if (sh.optBoolean("fill", false)) centerOf(sh)?.let { pts.put(it) }
            }
            out.put(dropFill(l))
            if (pts.length() > 0 && l.optString("tool") != "fill") {
                val fl = org.json.JSONObject().put("tool", "fill").put("fill_points", pts)
                if (l.has("color")) fl.put("color", l.opt("color"))
                out.put(fl)
            }
        }
        return out
    }

    private fun startAsForeground() {
        val chId = "miku_overlay"
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(NotificationChannel(chId, "Miku Маскот", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, chId)
            .setContentTitle((if (ModelPack.active) (ModelPack.name ?: "Мику") else "Мику 2.0") + " активна")
            .setContentText("Тап по Мику — панель, 2× тап — мини-режим")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setLargeIcon(try { AppIcon.render(this, 128) } catch (_: Exception) { null })
            .addAction(R.mipmap.ic_launcher, "■ Стоп", android.app.PendingIntent.getService(this, 7, Intent(this, FloatingMascotService::class.java).setAction("miku_stop"), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        startForeground(101, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        setShake(false)
        unregisterReceiver(systemReceiver)
        handler.removeCallbacks(walkRunnable)
        miku.stop()
        AssistantAccessibilityService.onAppChanged = null
        NotifStore.onSystemEvent = null
        instance = null
        speaker.shutdown()
        speechRecognizer?.destroy()
        panelView?.let { windowManager.removeView(it) }
        speechBubble?.let { windowManager.removeView(it) }
        if (::mascotView.isInitialized) windowManager.removeView(mascotView)
    }


    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "miku_stop") { stopAll(); showUndertaleSpeech("Остановлено!") }
        if (intent?.getBooleanExtra("start_voice", false) == true) {
            lastInteractTime = System.currentTimeMillis()
            isSleeping = false
            handler.postDelayed({
                startVoiceInput { spoken -> executeGoal(spoken) }
            }, 260)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
