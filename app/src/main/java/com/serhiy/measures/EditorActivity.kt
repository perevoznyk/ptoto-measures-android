package com.serhiy.measures

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class EditorActivity : AppCompatActivity() {
    private lateinit var photo: Photo
    private lateinit var mv: MeasureView
    private lateinit var bLine: Button
    private lateinit var bEdit: Button
    private lateinit var bColor: Button
    private lateinit var bDelete: Button

    private val colors = intArrayOf(
        0xFFAA00AA.toInt(), 0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt(),
        0xFFFB8C00.toInt(), 0xFFFDD835.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt()
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        photo = Store.photos.firstOrNull { it.id == intent.getStringExtra("id") } ?: run { finish(); return }
        title = photo.title

        mv = MeasureView(this)
        mv.setBackgroundColor(Color.BLACK)
        mv.setPhoto(BitmapFactory.decodeFile(Store.file(photo).path), photo.lines)
        mv.onSelection = { refreshUi() }
        mv.onCreated = { editLine(it) }

        fun btn(text: String, click: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            this.text = text; setOnClickListener { click() }
        }
        bLine = btn("Line") { mv.drawMode = !mv.drawMode; if (mv.drawMode) mv.select(null); refreshUi() }
        bEdit = btn("Edit") { mv.selected?.let { editLine(it) } }
        bColor = btn("Color") { mv.selected?.let { pickColor(it) } }
        bDelete = btn("Delete") { mv.deleteSelected() }
        val bExport = btn("Export") { export() }
        val bDone = btn("Done") { finish() }

        val bar = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER }
        listOf(bLine, bEdit, bColor, bDelete, bExport, bDone).forEach {
            bar.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(mv, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        setContentView(root)
        refreshUi()
    }

    private fun refreshUi() {
        val has = mv.selected != null
        bEdit.isEnabled = has; bColor.isEnabled = has; bDelete.isEnabled = has
        bLine.text = if (mv.drawMode) "Cancel" else "Line"
        supportActionBar?.subtitle = if (mv.drawMode) "Drag on the photo to draw a line"
        else if (has) "Drag: move • end dots: resize • top dot: rotate" else "Tap a line to select it"
    }

    private fun palette(cur: Int, pick: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply { setPadding(0, dp(12), 0, dp(4)) }
        var sel = cur
        val views = colors.map {
            View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { setMargins(dp(2), 0, dp(2), 0) } }
        }
        fun paint() = views.forEachIndexed { i, v ->
            val c = colors[i]
            val on = c == sel
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(c)
                setStroke(dp(if (on) 4 else 1), if (on) Color.DKGRAY else Color.GRAY)
            }
        }
        views.forEachIndexed { i, v -> v.setOnClickListener { sel = colors[i]; pick(sel); paint() }; row.addView(v) }
        paint()
        return row
    }

    private fun pickColor(l: MLine) {
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0) }
        var c = l.color
        box.addView(palette(c) { c = it })
        AlertDialog.Builder(this).setTitle("Line color").setView(box)
            .setPositiveButton("OK") { _, _ -> l.color = c; mv.currentColor = c; mv.invalidate() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun editLine(l: MLine) {
        val units = arrayOf("mm", "cm", "m")
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Length"; setText(l.value)
        }
        val sp = Spinner(this).apply {
            adapter = ArrayAdapter(this@EditorActivity, android.R.layout.simple_spinner_dropdown_item, units)
            setSelection(units.indexOf(l.unit).coerceAtLeast(0))
        }
        val row = LinearLayout(this).apply {
            addView(et, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)); addView(sp)
        }
        val sb = SeekBar(this).apply { max = 250; progress = (l.textScale * 100 - 50).toInt().coerceIn(0, 250) }
        var col = l.color
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
            addView(row)
            addView(TextView(this@EditorActivity).apply { text = "Text size"; setPadding(0, dp(12), 0, 0) })
            addView(sb)
            addView(palette(col) { col = it })
        }
        AlertDialog.Builder(this).setTitle("Measurement").setView(box)
            .setPositiveButton("OK") { _, _ ->
                l.value = et.text.toString().trim().replace(',', '.')
                l.unit = units[sp.selectedItemPosition]
                l.textScale = (sb.progress + 50) / 100f
                l.color = col; mv.currentColor = col
                mv.invalidate()
            }
            .setNegativeButton("Cancel", null).show()
        et.requestFocus()
    }

    private fun export() {
        AlertDialog.Builder(this).setTitle("Export")
            .setItems(arrayOf("Save to gallery", "Share image", "Share PDF")) { _, i ->
                val bmp = Exporter.render(photo)
                when (i) {
                    0 -> Toast.makeText(this,
                        if (Exporter.saveToGallery(this, bmp, photo.title)) "Saved to Pictures/Photo measures" else "Save failed",
                        Toast.LENGTH_SHORT).show()
                    1 -> Exporter.shareImage(this, bmp, photo.title)
                    else -> Exporter.sharePdf(this, bmp, photo.title)
                }
            }.show()
    }

    override fun onPause() {
        super.onPause()
        photo.rev = System.currentTimeMillis()
        Store.save()
    }
}
