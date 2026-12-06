package com.miku.assistant

import java.util.concurrent.TimeUnit

/**
 * Необязательный root-режим. Приложение НЕ получает root само: если телефон рутован и пользователь включил галочку,
 * Мику может выполнять команды из белого списка через su. Опасные команды (rm, reboot, pm uninstall и т.п.) запрещены.
 */
object RootShell {
    @Volatile private var cached: Boolean? = null

    fun available(): Boolean {
        cached?.let { return it }
        val ok = try {
            val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(5, TimeUnit.SECONDS) && out.contains("uid=0")
        } catch (_: Exception) { false }
        cached = ok
        return ok
    }

    private val ALLOWED = listOf(
        Regex("^input (tap|swipe|keyevent|text|draganddrop|roll) [A-Za-z0-9_ .,-]{1,80}$"),
        Regex("^svc (wifi|data|bluetooth|nfc) (enable|disable)$"),
        Regex("^settings put system (screen_brightness|accelerometer_rotation|screen_off_timeout) \\d{1,7}$"),
        Regex("^am start [A-Za-z0-9_ .:/=-]{1,160}$"),
        Regex("^am force-stop [a-z][a-z0-9_.]{2,80}$"),
        Regex("^cmd statusbar (expand-notifications|expand-settings|collapse)$"),
        Regex("^cmd uimode night (yes|no|auto)$"),
        Regex("^media dispatch (play|pause|play-pause|next|previous|stop)$")
    )

    /** null — команда допустима, иначе причина отказа. */
    fun validate(cmd: String): String? {
        val c = cmd.trim()
        if (ALLOWED.none { it.matches(c) }) return "Эта root-команда не разрешена."
        if (c.startsWith("am force-stop") && (c.contains("com.miku.assistant") || c.contains("systemui"))) return "Эту программу останавливать нельзя."
        return null
    }

    fun needsConfirm(cmd: String) = !cmd.trim().startsWith("input ")

    fun exec(cmd: String): Pair<Boolean, String> = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        val ok = p.waitFor(12, TimeUnit.SECONDS) && p.exitValue() == 0
        ok to out.take(300)
    } catch (e: Exception) { false to (e.message ?: "ошибка") }
}
