package com.miku.assistant

import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.TileService
import android.widget.Toast

class MikuTileService : TileService() {
    override fun onClick() {
        super.onClick()
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Разрешите окно поверх приложений в Мику", Toast.LENGTH_SHORT).show()
            return
        }
        PrefsManager(this).mascotDismissed = false
        val svc = Intent(this, FloatingMascotService::class.java).apply {
            putExtra("start_voice", true)
        }
        startForegroundService(svc)
    }
}
