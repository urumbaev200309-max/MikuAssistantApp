package com.miku.assistant

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.abs

class FloatingMascotService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var mascotView: ImageView
    private lateinit var mascotParams: WindowManager.LayoutParams
    private var panelView: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null

    private val handler = Handler(Looper.getMainLooper())
    private var walkStep = 0
    private var dirX = 4
    private var isThinking = false
    private var isDragging = false

    private val walkRunnable = object : Runnable {
        override fun run() {
            if (!isDragging && !isThinking && panelView == null) {
                val screenW = resources.displayMetrics.widthPixels
                mascotParams.x += dirX
                if (mascotParams.x > screenW - 140) {
                    dirX = -4
                    mascotView.scaleX = -1f
                } else if (mascotParams.x < 16) {
                    dirX = 4
                    mascotView.scaleX = 1f
                }
                walkStep = (walkStep + 1) % 2
                mascotView.setImageResource(if (walkStep == 0) R.drawable.miku_walk1 else R.drawable.miku_walk2)
                windowManager.updateViewLayout(mascotView, mascotParams)
            }
            handler.postDelayed(this, 180)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        mascotView = ImageView(this).apply {
            setImageResource(R.drawable.miku_idle)
        }

        mascotParams = WindowManager.LayoutParams(
            140,
            140,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 80
            y = 400
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f

        mascotView.setOnTouchListener { _, event ->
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
                    mascotParams.x = startX + (event.rawX - touchX).toInt()
                    mascotParams.y = startY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(mascotView, mascotParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    isDragging = false
                    if (abs(event.rawX - touchX) < 12 && abs(event.rawY - touchY) < 12) {
                        toggleConsolePanel()
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(mascotView, mascotParams)
        handler.post(walkRunnable)
    }

    private fun toggleConsolePanel() {
        if (panelView != null) {
            windowManager.removeView(panelView)
            panelView = null
            mascotView.setImageResource(R.drawable.miku_idle)
            return
        }

        val statusText = TextView(this).apply {
            text = "Miku Console — введите команду:"
            setTextColor(Color.WHITE)
            textSize = 13f
        }

        val input = EditText(this).apply {
            hint = "Напр.: Нажми Настройки"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }

        val runBtn = Button(this).apply {
            text = "Выполнить"
            setOnClickListener {
                val cmd = input.text.toString().trim()
                if (cmd.isNotEmpty()) executeGoal(cmd, statusText)
            }
        }

        val closeBtn = Button(this).apply {
            text = "Убрать Мику (выкл)"
            setOnClickListener { stopSelf() }
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E60F172A"))
            setPadding(28, 24, 28, 24)
            addView(statusText)
            addView(input)
            addView(runBtn)
            addView(closeBtn)
        }

        val pParams = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.85).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        panelView = container
        panelParams = pParams
        mascotView.setImageResource(R.drawable.miku_idle)
        windowManager.addView(container, pParams)
    }

    private fun executeGoal(goal: String, statusText: TextView) {
        val acc = AssistantAccessibilityService.instance
        if (acc == null) {
            statusText.text = "Включите Спец. возможности в настройках!"
            return
        }

        isThinking = true
        mascotView.setImageResource(R.drawable.miku_think)
        statusText.text = "Думаю..."

        val apiKey = getSharedPreferences("miku_prefs", Context.MODE_PRIVATE).getString("api_key", "").orEmpty()
        thread {
            try {
                for (stepNum in 1..6) {
                    val screen = acc.dumpScreenElements()
                    val step = AgentBrain.decideNextStep(apiKey, goal, screen)
                    handler.post { statusText.text = step.reply.ifEmpty { step.action } }

                    when (step.action) {
                        "click" -> acc.clickByText(step.target)
                        "type" -> acc.typeIntoField(step.target, step.text)
                        "back" -> acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                        "home" -> acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                        "done" -> break
                    }
                    Thread.sleep(900)
                }
            } catch (e: Exception) {
                handler.post { statusText.text = "Ошибка: ${e.message}" }
            } finally {
                handler.post {
                    isThinking = false
                    mascotView.setImageResource(R.drawable.miku_idle)
                }
            }
        }
    }

    private fun startAsForeground() {
        val chId = "miku_overlay"
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(NotificationChannel(chId, "Miku Маскот", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, chId)
            .setContentTitle("Мику активна")
            .setContentText("Нажмите на маскота для команды")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
        startForeground(101, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(walkRunnable)
        panelView?.let { windowManager.removeView(it) }
        if (::mascotView.isInitialized) windowManager.removeView(mascotView)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
