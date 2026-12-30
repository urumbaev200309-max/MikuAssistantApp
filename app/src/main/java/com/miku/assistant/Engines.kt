package com.miku.assistant

import android.content.Context
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Настоящие движки для модулей: Stockfish (UCI-процесс) и встроенные решатели настольных игр. */
object Engines {
    fun stockfishFile(ctx: Context): File? {
        val dir = File(ctx.applicationInfo.nativeLibraryDir)
        return dir.listFiles()?.firstOrNull { it.name.contains("stockfish", true) && it.length() > 100_000 }
    }

    private fun diag(ctx: Context): String {
        val dir = File(ctx.applicationInfo.nativeLibraryDir)
        val files = dir.listFiles()?.joinToString { "${it.name}(${it.length() / 1024}KB)" } ?: "папка недоступна"
        return "ABI телефона: ${android.os.Build.SUPPORTED_ABIS.joinToString("/")}; в папке нативных библиотек: [$files]"
    }
    fun hasStockfish(ctx: Context) = stockfishFile(ctx) != null

    /** target: chess | tictactoe | connect4 | sudoku; text — позиция. Возвращает текст результата для агента. */
    fun run(ctx: Context, prefs: PrefsManager, target: String, text: String): String = try {
        when (target.lowercase().trim()) {
            "chess", "chess-flip", "stockfish", "шахматы" ->
                if (!Modules.isOn(prefs, "chess")) "модуль «Шахматы» не установлен" else chess(ctx, text)
            "tictactoe", "ttt", "крестики" ->
                if (!Modules.isOn(prefs, "boardgames")) "модуль «Настольные игры» не установлен" else tictactoe(text)
            "connect4", "4inrow", "4вряд" ->
                if (!Modules.isOn(prefs, "boardgames")) "модуль «Настольные игры» не установлен" else connect4(text)
            "sudoku", "судоку" ->
                if (!Modules.isOn(prefs, "boardgames")) "модуль «Настольные игры» не установлен" else sudoku(text)
            else -> "неизвестный движок «$target». Доступны: chess, tictactoe, connect4, sudoku"
        }
    } catch (e: Throwable) { "ошибка движка: ${e.message?.take(80)}" }

    // ───────────────────────── Stockfish ─────────────────────────
    private fun fenOk(fen: String): Boolean {
        val rows = fen.substringBefore(' ').split('/')
        if (rows.size != 8) return false
        for (r in rows) { var n = 0; for (ch in r) n += if (ch.isDigit()) ch - '0' else if (ch in "pnbrqkPNBRQK") 1 else return false; if (n != 8) return false }
        val b = fen.substringBefore(' ')
        return b.count { it == 'K' } == 1 && b.count { it == 'k' } == 1
    }

    private var sf: Process? = null
    private var sfW: java.io.BufferedWriter? = null
    private var sfR: java.io.BufferedReader? = null

    @Synchronized private fun sfStart(exe: File) {
        if (sf?.isAlive == true) return
        val pr = ProcessBuilder(exe.absolutePath).redirectErrorStream(true).start()
        val w = pr.outputStream.bufferedWriter(); val r = pr.inputStream.bufferedReader()
        fun send(s: String) { w.write(s + "\n"); w.flush() }
        send("uci"); while (r.readLine()?.startsWith("uciok") == false) {}
        send("setoption name Threads value ${Runtime.getRuntime().availableProcessors().coerceIn(1, 8)}")
        send("setoption name Hash value 256")
        send("setoption name UCI_LimitStrength value false")
        send("isready"); while (r.readLine()?.startsWith("readyok") == false) {}
        sf = pr; sfW = w; sfR = r
    }

    fun sfStop() { try { sf?.destroy() } catch (_: Exception) {}; sf = null }

    fun warm(ctx: Context) { val exe = stockfishFile(ctx) ?: return; Thread { try { synchronized(this) { sfStart(exe) } } catch (_: Exception) {} }.start() }

    fun chess(ctx: Context, fenIn: String): String {
        val exe = stockfishFile(ctx) ?: return "ОШИБКА: Stockfish не найден в приложении. ${diag(ctx)}"
        var fen = fenIn.trim().replace(Regex("\\s+"), " ")
        if (!fen.contains(' ')) fen += " w - - 0 1"
        if (fen.split(' ').size == 2) fen += " - - 0 1"
        if (!fenOk(fen)) return "ОШИБКА: FEN некорректен («$fen»). Перечитай доску: 8 рядов, по одному королю у каждой стороны."
        val task = FutureTask(Callable {
            synchronized(this) {
                sfStart(exe)
                val w = sfW!!; val r = sfR!!
                fun send(s: String) { w.write(s + "\n"); w.flush() }
                send("position fen $fen"); send("go movetime 3000")
                var score = ""; var depth = 0; var best = ""
                while (true) {
                    val l = r.readLine() ?: break
                    if (l.startsWith("info") && " score " in l) {
                        Regex("depth (\\d+)").find(l)?.let { depth = it.groupValues[1].toInt() }
                        Regex("score (cp|mate) (-?\\d+)").find(l)?.let { score = if (it.groupValues[1] == "mate") "мат в ${it.groupValues[2]}" else "%+.2f".format(it.groupValues[2].toInt() / 100.0) }
                    }
                    if (l.startsWith("bestmove")) { best = l.split(' ').getOrElse(1) { "" }; break }
                }
                if (best.isBlank() || best == "(none)") "партия окончена: у стороны, которая ходит, нет легальных ходов (мат или пат)"
                else "ЛУЧШИЙ ХОД STOCKFISH: $best (из ${best.substring(0, 2)} в ${best.substring(2, 4)}${if (best.length > 4) ", превращение в «${best[4]}»" else ""}). Ход рассчитан для ${if (fen.split(' ')[1] == "b") "ЧЁРНЫХ" else "БЕЛЫХ"} (по твоему FEN). Оценка $score для стороны, что ходит, глубина $depth. Если король ходит на 2 клетки — это рокировка: двигай короля. Сделай ровно этот ход (центры клеток) и потом перечитай позицию."
            }
        })
        Thread(task).start()
        return try { task.get(25, TimeUnit.SECONDS) } catch (e: Exception) { task.cancel(true); sfStop(); "ОШИБКА: Stockfish не ответил (${e.javaClass.simpleName}). Проверь FEN и повтори." }
    }

    // ───────────────────────── Крестики-нолики ─────────────────────────
    private fun norm(c: Char): Int = when (c.lowercaseChar()) { 'x', 'r', '1', 'х' -> 1; 'o', 'y', '2', 'о', '0' -> if (c == '0') 0 else 2; else -> 0 }
    private fun cells(txt: String, n: Int): Pair<IntArray, Int>? {
        val parts = txt.split('|'); val raw = parts[0].filter { !it.isWhitespace() && it != '/' }
        if (raw.length != n) return null
        val b = IntArray(n) { norm(raw[it]) }
        val a = b.count { it == 1 }; val o = b.count { it == 2 }
        val turn = parts.getOrNull(1)?.trim()?.firstOrNull()?.let { norm(it) }?.takeIf { it != 0 } ?: if (a <= o) 1 else 2
        return b to turn
    }

    private val L3 = listOf(intArrayOf(0,1,2), intArrayOf(3,4,5), intArrayOf(6,7,8), intArrayOf(0,3,6), intArrayOf(1,4,7), intArrayOf(2,5,8), intArrayOf(0,4,8), intArrayOf(2,4,6))
    private fun win3(b: IntArray): Int { for (l in L3) if (b[l[0]] != 0 && b[l[0]] == b[l[1]] && b[l[1]] == b[l[2]]) return b[l[0]]; return 0 }
    private fun mm3(b: IntArray, p: Int, me: Int, d: Int): Int {
        val w = win3(b); if (w != 0) return if (w == me) 10 - d else d - 10
        if (b.none { it == 0 }) return 0
        var best = if (p == me) -99 else 99
        for (i in 0..8) if (b[i] == 0) { b[i] = p; val s = mm3(b, 3 - p, me, d + 1); b[i] = 0; best = if (p == me) maxOf(best, s) else minOf(best, s) }
        return best
    }
    fun tictactoe(txt: String): String {
        val (b, me) = cells(txt, 9) ?: return "ОШИБКА: нужны 9 клеток по строкам сверху вниз, напр. «XO. .X. ..O»; X/O/точка — пусто. Чей ход — в конце после | (например «|O»)."
        if (win3(b) != 0 || b.none { it == 0 }) return "игра окончена"
        var bi = -1; var bs = -999
        for (i in 0..8) if (b[i] == 0) { b[i] = me; val s = mm3(b, 3 - me, me, 1); b[i] = 0; if (s > bs) { bs = s; bi = i } }
        return "ЛУЧШИЙ ХОД: строка ${bi / 3 + 1}, столбец ${bi % 3 + 1} (сверху/слева, с 1). Нажми в центр этой клетки."
    }

    // ───────────────────────── 4 в ряд ─────────────────────────
    private class Timeout : RuntimeException()
    private val ORDER = intArrayOf(3, 2, 4, 1, 5, 0, 6)
    private fun drop(b: IntArray, c: Int): Int { for (r in 5 downTo 0) if (b[r * 7 + c] == 0) return r; return -1 }
    private fun wins(b: IntArray, r: Int, c: Int): Boolean {
        val p = b[r * 7 + c]
        for ((dr, dc) in listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)) {
            var n = 1
            for (s in intArrayOf(1, -1)) { var rr = r + dr * s; var cc = c + dc * s
                while (rr in 0..5 && cc in 0..6 && b[rr * 7 + cc] == p) { n++; rr += dr * s; cc += dc * s } }
            if (n >= 4) return true
        }
        return false
    }
    private fun heur(b: IntArray, p: Int): Int {
        var s = 0
        for (r in 0..5) if (b[r * 7 + 3] == p) s += 3 else if (b[r * 7 + 3] == 3 - p) s -= 3
        for ((dr, dc) in listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)) for (r in 0..5) for (c in 0..6) {
            val er = r + dr * 3; val ec = c + dc * 3; if (er !in 0..5 || ec !in 0..6) continue
            var m = 0; var o = 0
            for (k in 0..3) { val v = b[(r + dr * k) * 7 + c + dc * k]; if (v == p) m++ else if (v != 0) o++ }
            if (m > 0 && o > 0) continue
            s += when (m) { 1 -> 1; 2 -> 5; 3 -> 40; else -> 0 } - when (o) { 1 -> 1; 2 -> 5; 3 -> 45; else -> 0 }
        }
        return s
    }
    private fun nm(b: IntArray, p: Int, depth: Int, a0: Int, bt: Int, dl: Long): Int {
        if (System.nanoTime() > dl) throw Timeout()
        if (depth == 0) return heur(b, p)
        var a = a0; var any = false
        for (c in ORDER) { val r = drop(b, c); if (r < 0) continue; any = true
            b[r * 7 + c] = p
            val s = if (wins(b, r, c)) 100000 + depth else -nm(b, 3 - p, depth - 1, -bt, -a, dl)
            b[r * 7 + c] = 0
            if (s > a) a = s; if (a >= bt) break }
        return if (any) a else 0
    }
    fun connect4(txt: String): String {
        val (b, me) = cells(txt, 42) ?: return "ОШИБКА: нужны 42 клетки: 6 строк по 7, сверху вниз, строки через пробел или /, напр. «....... ....... ....... ...X... ..XO... .XOXO..»; X/O или R/Y, точка — пусто. Чей ход — в конце после | (например «|O»), иначе определится по числу фигур."
        var best = -1; val dl = System.nanoTime() + 3_500_000_000L
        // немедленная победа / блок
        for (pl in intArrayOf(me, 3 - me)) for (c in 0..6) { val r = drop(b, c); if (r < 0) continue; b[r * 7 + c] = pl; val w = wins(b, r, c); b[r * 7 + c] = 0
            if (w && (pl == me || best < 0)) { best = c; if (pl == me) return "ЛУЧШИЙ ХОД: столбец ${c + 1} (слева, с 1) — победа! Нажми на этот столбец." } }
        if (best >= 0) return "ЛУЧШИЙ ХОД: столбец ${best + 1} (слева, с 1) — обязательный блок: у соперника выигрыш в 1 ход. Нажми на этот столбец."
        var d = 1
        try { while (d <= 14) { var bs = -999999; var bc = -1
            for (c in ORDER) { val r = drop(b, c); if (r < 0) continue; b[r * 7 + c] = me
                val s = -nm(b, 3 - me, d - 1, -999999, 999999, dl); b[r * 7 + c] = 0
                if (s > bs) { bs = s; bc = c } }
            if (bc >= 0) best = bc; d++ } } catch (_: Timeout) { }
        return if (best < 0) "игра окончена (поле полное)" else "ЛУЧШИЙ ХОД: столбец ${best + 1} (слева, с 1), глубина ~${d - 1}. Нажми на этот столбец."
    }

    // ───────────────────────── Судоку ─────────────────────────
    fun sudoku(txt: String): String {
        val raw = txt.filter { it.isDigit() || it == '.' || it == '_' }
        if (raw.length != 81) return "ОШИБКА: нужны 81 символ (9 строк по 9, пусто — 0 или точка), получено ${raw.length}."
        val g = IntArray(81) { raw[it].let { ch -> if (ch.isDigit()) ch - '0' else 0 } }
        val rows = IntArray(9); val cols = IntArray(9); val box = IntArray(9)
        for (i in 0..80) if (g[i] != 0) { val bit = 1 shl g[i]; val r = i / 9; val c = i % 9; val bx = r / 3 * 3 + c / 3
            if (rows[r] and bit != 0 || cols[c] and bit != 0 || box[bx] and bit != 0) return "ОШИБКА: в считанной сетке есть повтор цифр — перечитай экран."
            rows[r] = rows[r] or bit; cols[c] = cols[c] or bit; box[bx] = box[bx] or bit }
        fun solve(): Boolean {
            var bi = -1; var bm = 0; var bc = 10
            for (i in 0..80) if (g[i] == 0) { val m = (rows[i / 9] or cols[i % 9] or box[i / 27 * 3 + i % 9 / 3]).inv() and 0x3FE; val n = Integer.bitCount(m)
                if (n < bc) { bc = n; bi = i; bm = m; if (n <= 1) break } }
            if (bi < 0) return true; if (bc == 0) return false
            val r = bi / 9; val c = bi % 9; val bx = r / 3 * 3 + c / 3
            for (v in 1..9) if (bm and (1 shl v) != 0) { val bit = 1 shl v
                g[bi] = v; rows[r] = rows[r] or bit; cols[c] = cols[c] or bit; box[bx] = box[bx] or bit
                if (solve()) return true
                g[bi] = 0; rows[r] = rows[r] and bit.inv(); cols[c] = cols[c] and bit.inv(); box[bx] = box[bx] and bit.inv() }
            return false
        }
        if (!solve()) return "решения нет — вероятно, сетка считана с ошибкой."
        return "РЕШЕНИЕ (9 строк сверху вниз):\n" + (0..8).joinToString("\n") { r -> (0..8).joinToString("") { g[r * 9 + it].toString() } }
    }
}
