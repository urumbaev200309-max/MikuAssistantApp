package com.miku.assistant

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AssistantAccessibilityService.screenOnAt > 0 && android.os.SystemClock.elapsedRealtime() - AssistantAccessibilityService.screenOnAt < 10_000L) { finish(); return }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Разрешите Мику окно поверх приложений", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        } else if (!PrefsManager(this).mascotDismissed) {
            val svc = Intent(this, FloatingMascotService::class.java).apply {
                putExtra("start_voice", true)
            }
            startForegroundService(svc)
        }
        finish()
    }
}
