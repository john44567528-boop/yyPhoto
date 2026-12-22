package io.github.yyphoto

import android.content.*
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import org.json.*
import java.io.File
import java.util.UUID

data class Layer(val text: String = "", val image: String = "", val x: Float, val y: Float,
    val scale: Float = 1f, val angle: Float = 0f, val color: Int = Color.BLACK)

data class Project(val id: String = UUID.randomUUID().toString(), val name: String,
    val w: Int, val h: Int, val bg: Int, val layers: List<Layer> = emptyList())

class Store(private val c: Context) {
    private val dir = File(c.filesDir, "projects").apply { mkdirs() }
    private val images = File(c.filesDir, "images").apply { mkdirs() }
    private val cache = HashMap<String, Bitmap?>()

    fun all() = dir.listFiles().orEmpty().filter { it.extension == "json" }
        .sortedByDescending { it.lastModified() }.mapNotNull { runCatching { read(it) }.getOrNull() }

    private fun read(f: File): Project {
        val o = JSONObject(f.readText()); val a = o.getJSONArray("layers")
        return Project(f.nameWithoutExtension, o.getString("name"), o.getInt("w"), o.getInt("h"), o.getInt("bg"),
            List(a.length()) { a.getJSONObject(it).run {
                Layer(getString("t"), getString("i"), getDouble("x").toFloat(), getDouble("y").toFloat(),
                    getDouble("s").toFloat(), getDouble("a").toFloat(), getInt("c"))
            } })
    }

    fun save(p: Project) {
        val a = JSONArray()
        p.layers.forEach { a.put(JSONObject().put("t", it.text).put("i", it.image).put("x", it.x).put("y", it.y)
            .put("s", it.scale).put("a", it.angle).put("c", it.color)) }
        File(dir, "${p.id}.json").writeText(JSONObject().put("name", p.name).put("w", p.w).put("h", p.h)
            .put("bg", p.bg).put("layers", a).toString())
    }

    fun delete(p: Project) {
        File(dir, "${p.id}.json").delete()
        p.layers.filter { it.image.isNotEmpty() }.forEach { File(images, it.image).delete() }
    }

    fun import(uri: Uri): String {
        val name = UUID.randomUUID().toString()
        c.contentResolver.openInputStream(uri)!!.use { i -> File(images, name).outputStream().use { i.copyTo(it) } }
        return name
    }

    fun bitmap(name: String) = cache.getOrPut(name) {
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(images, name))) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val k = minOf(1f, 2048f / maxOf(info.size.width, info.size.height))
                d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
            }
        }.getOrNull()
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        textSize = 96f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }

    fun size(l: Layer): Pair<Float, Float> {
        if (l.image.isEmpty()) return paint.measureText(l.text) to 120f
        val b = bitmap(l.image) ?: return 0f to 0f
        return b.width.toFloat() to b.height.toFloat()
    }

    fun draw(cv: Canvas, p: Project) {
        p.layers.forEach { l ->
            cv.save(); cv.translate(l.x, l.y); cv.rotate(l.angle); cv.scale(l.scale, l.scale)
            if (l.image.isEmpty()) {
                paint.color = l.color
                cv.drawText(l.text, 0f, 34f, paint)
            } else bitmap(l.image)?.let {
                paint.color = Color.BLACK
                cv.drawBitmap(it, -it.width / 2f, -it.height / 2f, paint)
            }
            cv.restore()
        }
    }

    fun export(p: Project, png: Boolean, quality: Int, k: Float) {
        val out = Bitmap.createBitmap((p.w * k).toInt(), (p.h * k).toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        if (!png) cv.drawColor(Color.WHITE)
        cv.drawColor(p.bg); cv.scale(k, k); draw(cv, p)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "yyPhoto_${System.currentTimeMillis()}.${if (png) "png" else "jpg"}")
            put(MediaStore.Images.Media.MIME_TYPE, if (png) "image/png" else "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/yyPhoto")
        }
        val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        c.contentResolver.openOutputStream(uri)!!.use {
            check(out.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, quality, it))
        }
        out.recycle()
    }
}
