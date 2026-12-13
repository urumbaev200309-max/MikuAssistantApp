package com.miku.assistant

import android.accessibilityservice.AccessibilityService
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent

/** Управление телефоном без тыканья в экран: системные кнопки, звук, медиа, будильники, ссылки, настройки. */
object PhoneControl {

    val SYSTEM_ACTIONS = setOf(
        "notifications", "quick_settings", "recents", "lock_screen", "screenshot", "power_menu",
        "volume_up", "volume_down", "mute", "media_play_pause", "media_next", "media_prev",
        "set_alarm", "set_timer", "open_url", "web_search", "dial", "sms", "settings", "copy",
        "read_notifications", "wait", "root", "paint_setup", "canvas_open", "gen_art", "trace", "game_setup", "engine"
    )

    private fun launch(ctx: Context, i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i); true
    } catch (_: Exception) { false }

    private fun key(ctx: Context, code: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /** @return true, если действие выполнено. Вызывать из фонового потока допустимо. */
    fun execute(ctx: Context, acc: AssistantAccessibilityService?, step: AgentStep): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val n = if (step.amount > 0) step.amount.coerceAtMost(15) else 3
        return when (step.action) {
            "notifications" -> acc?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) ?: false
            "quick_settings" -> acc?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS) ?: false
            "recents" -> acc?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) ?: false
            "lock_screen" -> acc?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) ?: false
            "screenshot" -> acc?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) ?: false
            "power_menu" -> acc?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) ?: false
            "volume_up", "volume_down" -> {
                val dir = if (step.action == "volume_up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                repeat(n) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI); Thread.sleep(60) }
                true
            }
            "mute" -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI); true }
            "media_play_pause" -> { key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); true }
            "media_next" -> { key(ctx, KeyEvent.KEYCODE_MEDIA_NEXT); true }
            "media_prev" -> { key(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS); true }
            "set_alarm" -> {
                val m = Regex("(\\d{1,2})[:.](\\d{2})").find(step.text) ?: return false
                launch(ctx, Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, m.groupValues[1].toInt().coerceIn(0, 23))
                    putExtra(AlarmClock.EXTRA_MINUTES, m.groupValues[2].toInt().coerceIn(0, 59))
                    putExtra(AlarmClock.EXTRA_MESSAGE, step.target.take(40))
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                })
            }
            "set_timer" -> {
                val sec = if (step.amount > 0) step.amount else 60
                launch(ctx, Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, sec.coerceIn(1, 86400))
                    putExtra(AlarmClock.EXTRA_MESSAGE, step.target.take(40))
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                })
            }
            "open_url" -> {
                val u = step.text.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
                launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(u)))
            }
            "web_search" -> launch(ctx, Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, step.text))
            "dial" -> launch(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(step.target.ifBlank { step.text }))))
            "sms" -> launch(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(step.target))).putExtra("sms_body", step.text))
            "settings" -> {
                val a = when (step.target.lowercase()) {
                    "wifi", "internet", "сеть" -> if (android.os.Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS
                    "volume", "звук", "sound" -> if (android.os.Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "display", "экран", "brightness", "яркость" -> Settings.ACTION_DISPLAY_SETTINGS
                    "battery", "батарея" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                    "apps", "приложения" -> Settings.ACTION_APPLICATION_SETTINGS
                    "location", "геолокация" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                    "accessibility", "спецвозможности" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
                    "notifications_access" -> "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
                    "airplane", "авиарежим" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
                    else -> Settings.ACTION_SETTINGS
                }
                launch(ctx, Intent(a))
            }
            "copy" -> {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("miku", step.text)); true
            }
            "wait" -> { Thread.sleep((if (step.amount > 0) step.amount else 1000).coerceIn(200, 8000).toLong()); true }
            else -> false
        }
    }
}
