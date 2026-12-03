package com.serhiy.measures

import android.content.DialogInterface
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private var groupId = "default"
    private var shown = listOf<Photo>()
    private lateinit var groupAdapter: GroupAdapter
    private lateinit var photoAdapter: PhotoAdapter
    private val camFile by lazy { File(cacheDir, "camera.jpg") }
    private val thumbs = LruCache<String, Bitmap>(60)
    private val pool = Executors.newFixedThreadPool(2)

    private val pick = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::addPhoto) }
    private val shoot = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) addPhoto(Uri.fromFile(camFile))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        groupId = Store.groups.first().id

        groupAdapter = GroupAdapter()
        photoAdapter = PhotoAdapter()

        val groupList = RecyclerView(this).apply { layoutManager = LinearLayoutManager(context); adapter = groupAdapter }
        val addGroup = Button(this).apply { text = "+ Group"; textSize = 12f; setOnClickListener { newGroup() } }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF2B2B2B.toInt())
            addView(groupList, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(addGroup, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        val photoList = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(context, 2); adapter = photoAdapter; setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val bNew = Button(this).apply { text = "New photo"; setOnClickListener { newPhoto() } }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(photoList, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(bNew, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        setContentView(LinearLayout(this).apply {
            addView(left, LinearLayout.LayoutParams(dp(104), MATCH_PARENT))
            addView(right, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        if (Store.groups.none { it.id == groupId }) groupId = Store.groups.first().id
        shown = Store.photos.filter { it.groupId == groupId }
        supportActionBar?.subtitle = Store.groups.first { it.id == groupId }.name
        groupAdapter.notifyDataSetChanged(); photoAdapter.notifyDataSetChanged()
    }

    // ---------- adding photos ----------
    private fun newPhoto() {
        AlertDialog.Builder(this).setItems(arrayOf("Take photo", "From gallery")) { _, i ->
            if (i == 0) shoot.launch(FileProvider.getUriForFile(this, "$packageName.fileprovider", camFile))
            else pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }.show()
    }

    private fun addPhoto(uri: Uri) {
        val gid = groupId
        pool.execute {
            try {
                val p = Store.importUri(this, uri, gid)
                runOnUiThread { startActivity(Intent(this, EditorActivity::class.java).putExtra("id", p.id)) }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Could not load the photo", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    // ---------- dialogs ----------
    private fun ask(title: String, init: String, ok: (String) -> Unit) {
        val et = EditText(this).apply { setText(init); setSelection(init.length); setSingleLine() }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(et) }
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("OK") { _, _ -> et.text.toString().trim().takeIf { it.isNotEmpty() }?.let(ok) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun confirm(msg: String, ok: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg)
            .setPositiveButton("Delete") { _: DialogInterface, _: Int -> ok() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun newGroup() = ask("New group", "") {
        val g = Group(UUID.randomUUID().toString(), it)
        Store.groups += g; Store.save(); groupId = g.id; refresh()
    }

    private fun groupMenu(g: Group) {
        val items = if (Store.groups.size > 1) arrayOf("Rename", "Delete") else arrayOf("Rename")
        AlertDialog.Builder(this).setTitle(g.name).setItems(items) { _, i ->
            if (i == 0) ask("Rename group", g.name) { g.name = it; Store.save(); refresh() }
            else confirm("Delete group \"${g.name}\"? Its photos move to another group.") {
                Store.groups.remove(g)
                val target = Store.groups.first().id
                Store.photos.filter { it.groupId == g.id }.forEach { it.groupId = target }
                Store.save(); refresh()
            }
        }.show()
    }

    private fun photoMenu(p: Photo) {
        val items = arrayOf("Open", "Rename", "Move to group", "Share image", "Share PDF", "Send to gallery", "Delete")
        AlertDialog.Builder(this).setTitle(p.title).setItems(items) { _, i ->
            when (i) {
                0 -> open(p)
                1 -> ask("Rename photo", p.title) { p.title = it; Store.save(); refresh() }
                2 -> AlertDialog.Builder(this).setTitle("Move to")
                    .setItems(Store.groups.map { it.name }.toTypedArray()) { _, gi ->
                        p.groupId = Store.groups[gi].id; Store.save(); refresh()
                    }.show()
                3 -> Exporter.shareImage(this, Exporter.render(p), p.title)
                4 -> Exporter.sharePdf(this, Exporter.render(p), p.title)
                5 -> Toast.makeText(this,
                    if (Exporter.saveToGallery(this, Exporter.render(p), p.title)) "Saved to Pictures/Photo measures" else "Save failed",
                    Toast.LENGTH_SHORT).show()
                6 -> confirm("Delete \"${p.title}\"?") { Store.delete(p); refresh() }
            }
        }.show()
    }

    private fun open(p: Photo) = startActivity(Intent(this, EditorActivity::class.java).putExtra("id", p.id))

    // ---------- thumbnails ----------
    private fun thumb(p: Photo): Bitmap {
        val f = Store.file(p).path
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f, o)
        var s = 1
        while (o.outWidth / s > 700) s *= 2
        val b = BitmapFactory.decodeFile(f, BitmapFactory.Options().apply { inSampleSize = s; inMutable = true })
            ?: return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(1f / s, 1f / s)
        Renderer.draw(c, p.lines.toList(), o.outWidth / 1000f)
        return b
    }

    // ---------- adapters ----------
    private inner class GroupAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = Store.groups.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = object : RecyclerView.ViewHolder(
            TextView(this@MainActivity).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                setPadding(dp(8), dp(14), dp(8), dp(14)); gravity = Gravity.CENTER
                setTextColor(Color.WHITE); textSize = 14f; maxLines = 2
            }) {}

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val g = Store.groups[i]
            (h.itemView as TextView).apply {
                text = g.name
                setBackgroundColor(if (g.id == groupId) 0xFF7B3A3A.toInt() else Color.TRANSPARENT)
                setOnClickListener { groupId = g.id; refresh() }
                setOnLongClickListener { groupMenu(g); true }
            }
        }
    }

    private inner class PH(val img: ImageView, val tv: TextView, root: LinearLayout) : RecyclerView.ViewHolder(root)

    private inner class PhotoAdapter : RecyclerView.Adapter<PH>() {
        override fun getItemCount() = shown.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): PH {
            val img = ImageView(this@MainActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFFDDDDDD.toInt()) }
            val tv = TextView(this@MainActivity).apply {
                gravity = Gravity.CENTER; setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(4), dp(4), dp(4), dp(6))
            }
            val root = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                addView(img, LinearLayout.LayoutParams(MATCH_PARENT, dp(130)))
                addView(tv, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            return PH(img, tv, root)
        }

        override fun onBindViewHolder(h: PH, i: Int) {
            val p = shown[i]
            h.tv.text = p.title
            val key = "${p.id}:${p.rev}"
            h.img.tag = key
            val cached = thumbs.get(key)
            if (cached != null) h.img.setImageBitmap(cached)
            else {
                h.img.setImageDrawable(null)
                pool.execute {
                    val t = thumb(p)
                    thumbs.put(key, t)
                    runOnUiThread { if (h.img.tag == key) h.img.setImageBitmap(t) }
                }
            }
            h.itemView.setOnClickListener { open(p) }
            h.itemView.setOnLongClickListener { photoMenu(p); true }
        }
    }
}
