package com.serhiy.measures

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

/** A measurement line. Coordinates are in image pixels. */
class MLine(
    var x1: Float, var y1: Float, var x2: Float, var y2: Float,
    var value: String = "", var unit: String = "cm",
    var color: Int = Color.rgb(170, 0, 170), var textScale: Float = 2.5f,
    var thickness: Float = 2.5f
) {
    val label get() = if (value.isBlank()) "?" else "$value $unit"

    fun toJson() = JSONObject()
        .put("x1", x1.toDouble()).put("y1", y1.toDouble())
        .put("x2", x2.toDouble()).put("y2", y2.toDouble())
        .put("value", value).put("unit", unit)
        .put("color", color).put("ts", textScale.toDouble()).put("th", thickness.toDouble())

    companion object {
        fun from(o: JSONObject) = MLine(
            o.getDouble("x1").toFloat(), o.getDouble("y1").toFloat(),
            o.getDouble("x2").toFloat(), o.getDouble("y2").toFloat(),
            o.optString("value"), o.optString("unit", "cm"),
            o.optInt("color", Color.rgb(170, 0, 170)), o.optDouble("ts", 1.0).toFloat(),
            o.optDouble("th", 1.0).toFloat()
        )
    }
}

class Group(val id: String, var name: String)

class Photo(
    val id: String, var title: String, var groupId: String,
    var lines: MutableList<MLine>, var rev: Long
)

object Store {
    lateinit var dir: File
    val groups = mutableListOf<Group>()
    val photos = mutableListOf<Photo>()

    private fun db() = File(dir, "data.json")
    fun file(p: Photo) = File(dir, "${p.id}.jpg")

    fun init(c: Context) {
        if (::dir.isInitialized) return
        dir = File(c.filesDir, "photos").apply { mkdirs() }
        try {
            if (db().exists()) {
                val o = JSONObject(db().readText())
                val g = o.getJSONArray("groups")
                for (i in 0 until g.length()) {
                    val x = g.getJSONObject(i)
                    groups += Group(x.getString("id"), x.getString("name"))
                }
                val a = o.getJSONArray("photos")
                for (i in 0 until a.length()) {
                    val x = a.getJSONObject(i)
                    val ls = x.getJSONArray("lines")
                    photos += Photo(
                        x.getString("id"), x.getString("title"), x.getString("group"),
                        MutableList(ls.length()) { MLine.from(ls.getJSONObject(it)) }, x.optLong("rev")
                    )
                }
            }
        } catch (_: Exception) { }
        if (groups.isEmpty()) groups += Group("default", "Default")
    }

    @Synchronized
    fun save() {
        val g = JSONArray(); groups.forEach { g.put(JSONObject().put("id", it.id).put("name", it.name)) }
        val a = JSONArray()
        photos.forEach { p ->
            a.put(JSONObject().put("id", p.id).put("title", p.title).put("group", p.groupId)
                .put("rev", p.rev).put("lines", JSONArray().also { arr -> p.lines.forEach { arr.put(it.toJson()) } }))
        }
        db().writeText(JSONObject().put("groups", g).put("photos", a).toString())
    }

    fun delete(p: Photo) { photos.remove(p); file(p).delete(); save() }

    /** Copies an image (gallery or camera) into app storage, fixes EXIF rotation, limits size to 3000px. */
    fun importUri(c: Context, uri: Uri, groupId: String): Photo {
        val r = c.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > 3000) s *= 2
        var bmp = r.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
        }!!
        val deg = r.openInputStream(uri)!!.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }
        if (deg != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
        val p = Photo(UUID.randomUUID().toString(), "Photo ${photos.size + 1}", groupId, mutableListOf(), System.currentTimeMillis())
        file(p).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        synchronized(this) { photos += p }
        save()
        return p
    }
}
