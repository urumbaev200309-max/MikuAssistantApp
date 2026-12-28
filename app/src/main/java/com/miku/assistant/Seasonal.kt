package com.miku.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable

object PixelIcons {
    val ICONS = mapOf(
        "snow" to listOf("...#...", "#..#..#", ".#.#.#.", "#######", ".#.#.#.", "#..#..#", "...#..."),
        "heart" to listOf(".##.##.", "#######", "#######", ".#####.", "..###..", "...#...", "......."),
        "star" to listOf("...#...", "...#...", "#######", ".#####.", "..###..", ".##.##.", ".#...#."),
        "leaf" to listOf("....###", "...####", "..#####", ".#####.", "#####..", "#.#....", "#......"),
        "pumpkin" to listOf("...#...", ".#####.", "#######", "#######", "#######", ".#####.", "......."),
        "note" to listOf("...####", "...#..#", "...#..#", "...#..#", ".###.##", "####.##", ".##...."),
        "cake" to listOf("...#...", "...#...", ".#####.", "#######", "#.#.#.#", "#######", "#######"),
        "smile" to listOf(".#####.", "#.....#", "#.#.#.#", "#.....#", "#.###.#", "#.....#", ".#####."),
        "gift" to listOf(".##.##.", "#..#..#", "#######", "#..#..#", "#######", "#..#..#", "#######"),
        "flag" to listOf("#######", "#####..", "####...", "###....", "#......", "#......", "#......"),
        "left" to listOf("...#", "..##", ".###", "####", ".###", "..##", "...#"),
        "right" to listOf("#...", "##..", "###.", "####", "###.", "##..", "#...")
    )

    fun draw(c: Canvas, name: String, x: Float, y: Float, px: Float, p: Paint) {
        val rows = ICONS[name] ?: return
        for (r in rows.indices) for (k in rows[r].indices) if (rows[r][k] == '#') c.drawRect(x + k * px, y + r * px, x + (k + 1) * px, y + (r + 1) * px, p)
    }
}

object Hats {
    private val NEWYEAR = listOf("..........WW..", ".........WWWW.", "........RRWWW.", ".......RRRRR..", "......RRRRRR..", ".....RRRRRDR..", "....RRRRRRR...", "..WWWWWWWWWW..", "..WWWWWWWWWW..")
    private val PARTY = listOf("....YY....", "....YY....", "...PPPP...", "...PPPP...", "..CCCCCC..", "..CCCCCC..", ".PPPPPPPP.", ".PPPPPPPP.", "CCCCCCCCCC", "CCCCCCCCCC")
    private val PAL = mapOf('R' to 0xFFD8343A.toInt(), 'D' to 0xFFA8242C.toInt(), 'W' to 0xFFFFFFFF.toInt(), 'Y' to 0xFFFFD54F.toInt(), 'P' to 0xFFFF4D8D.toInt(), 'C' to 0xFF29C4E6.toInt())
    private val cache = HashMap<String, Bitmap>()
    private val hatBmp = HashMap<String, Bitmap>()

    private fun hat(kind: String): Bitmap = hatBmp.getOrPut(kind) {
        val rows = if (kind == "party") PARTY else NEWYEAR
        val b = Bitmap.createBitmap(rows[0].length, rows.size, Bitmap.Config.ARGB_8888)
        for (y in rows.indices) for (x in rows[y].indices) PAL[rows[y][x]]?.let { b.setPixel(x, y, it) }
        b
    }

    fun drawable(ctx: Context, frame: String, src: Bitmap, kind: String): BitmapDrawable {
        val key = "${ModelPack.version}:$kind:$frame"
        if (cache.size > 90) cache.clear()
        val out = cache.getOrPut(key) { compose(src, kind) }
        return BitmapDrawable(ctx.resources, out).apply { isFilterBitmap = false }
    }

    private fun compose(src: Bitmap, kind: String): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        var minX = w; var maxX = -1; var minY = h; var maxY = -1
        for (y in 0 until h) for (x in 0 until w) if (Color.alpha(px[y * w + x]) > 40) {
            if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y
        }
        if (maxX < 0) return src
        val bw = maxX - minX + 1
        var headY = minY; var cx = (minX + maxX) / 2
        for (y in minY..maxY) {
            var n = 0; var sx = 0L
            for (x in minX..maxX) if (Color.alpha(px[y * w + x]) > 40) { n++; sx += x }
            if (n >= bw * 0.30) { headY = y; cx = (sx / n).toInt(); break }
        }
        val hb = hat(kind)
        val hw = (bw * (if (kind == "party") 0.30 else 0.44)).toFloat().coerceAtLeast(12f)
        val hh = hw * hb.height / hb.width
        val left = cx - hw / 2f + hw * 0.04f
        val top = (headY - hh + hh * 0.24f).coerceAtLeast(0f)
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(hb, null, RectF(left, top, left + hw, top + hh), Paint().apply { isFilterBitmap = false })
        return out
    }
}
