package com.miku.assistant

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import java.util.Locale

data class PhoneHealth(
    val tempC: Float,
    val batteryPct: Int,
    val isCharging: Boolean,
    val ramFreePct: Int,
    val lowRam: Boolean,
    val storageFreeGb: Float
)

object PhoneMonitor {

    fun scan(context: Context): PhoneHealth {
        val batIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tempTenths = batIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val tempC = tempTenths / 10f
        val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
        val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (scale > 0) (level * 100 / scale) else 100
        val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val ramFreePct = if (mi.totalMem > 0) ((mi.availMem * 100) / mi.totalMem).toInt() else 50

        val stat = StatFs(Environment.getDataDirectory().path)
        val freeBytes = stat.availableBytes
        val freeGb = freeBytes / (1024f * 1024f * 1024f)

        return PhoneHealth(tempC, pct, charging, ramFreePct, mi.lowMemory, freeGb)
    }

    fun formatReport(h: PhoneHealth): String {
        val tempStr = String.format(Locale.US, "%.1f", h.tempC)
        val gbStr = String.format(Locale.US, "%.1f", h.storageFreeGb)
        val chStr = if (h.isCharging) " (заряжается)" else ""
        return "Скан готов! Температура: ${tempStr}°C, заряд: ${h.batteryPct}%$chStr, свободно ОЗУ: ${h.ramFreePct}%, память: $gbStr ГБ."
    }

    fun checkWarning(h: PhoneHealth): Pair<String, String>? {
        return when {
            h.tempC >= 42.0f -> "temp_high" to "Ой, телефон горячий (${String.format(Locale.US, "%.1f", h.tempC)}°C)! Дай ему немного остыть!"
            h.tempC <= 4.0f -> "temp_low" to "Брр! Телефон слишком холодный (${String.format(Locale.US, "%.1f", h.tempC)}°C), береги батарею!"
            h.batteryPct <= 15 && !h.isCharging -> "low_bat" to "Заряд упал до ${h.batteryPct}%! Пора подключить зарядку!"
            h.lowRam || h.ramFreePct < 14 -> "high_ram" to "Телефон перегружен (свободно всего ${h.ramFreePct}% ОЗУ)! Закрой лишние приложения."
            h.storageFreeGb < 1.5f -> "low_storage" to "Мало места в памяти: осталось ${String.format(Locale.US, "%.1f", h.storageFreeGb)} ГБ!"
            else -> null
        }
    }
}
