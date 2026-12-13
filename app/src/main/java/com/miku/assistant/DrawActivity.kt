package com.miku.assistant

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast

class DrawActivity : Activity() {
    private lateinit var cv: MikuCanvasView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        cv = MikuCanvasView(this)
        val d = resources.displayMetrics.density
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; textSize = 12f; typeface = Typeface.DEFAULT_BOLD; setOnClickListener { f() } }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(0xEE222233.toInt()); setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt()); gravity = Gravity.CENTER_VERTICAL }
        bar.addView(btn("↶") { cv.undo() }); bar.addView(btn("↷") { cv.redo() })
        bar.addView(btn("Ластик") { cv.eraser = !cv.eraser })
        bar.addView(btn("Слой") { cv.newLayer() })
        bar.addView(btn("Референс") { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 7) })
        bar.addView(btn("Сохранить") { save() })
        bar.addView(btn("Очистить") { cv.clearAll() })
        for (c in intArrayOf(Color.BLACK, 0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt(), 0xFF6D4C41.toInt(), Color.WHITE))
            bar.addView(Button(this).apply { setBackgroundColor(c); layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (36 * d).toInt()).apply { setMargins((4 * d).toInt(), 0, (4 * d).toInt(), 0) }; setOnClickListener { cv.color = c; cv.eraser = false } })
        bar.addView(SeekBar(this).apply { max = 60; progress = 8; layoutParams = LinearLayout.LayoutParams((140 * d).toInt(), -2)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { cv.size = 2f + p * d * 0.6f }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            }) })
        val root = FrameLayout(this)
        root.addView(cv, FrameLayout.LayoutParams(-1, -1))
        root.addView(HorizontalScrollView(this).apply { addView(bar) }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); MikuCanvasHost.view = cv }
    override fun onDestroy() { if (MikuCanvasHost.view === cv) MikuCanvasHost.view = null; super.onDestroy() }

    override fun onActivityResult(r: Int, c: Int, data: Intent?) {
        super.onActivityResult(r, c, data)
        if (r == 7 && c == RESULT_OK) data?.data?.let { u ->
            contentResolver.openInputStream(u)?.use { s -> BitmapFactory.decodeStream(s) }?.let { MikuCanvasHost.ref = it; cv.refBmp = it; cv.invalidate() }
        }
    }

    private fun save() {
        val v = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "Miku_art_${System.currentTimeMillis()}.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png"); put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Miku Art") }
        val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return
        contentResolver.openOutputStream(u)?.use { cv.flat().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
    }
}
