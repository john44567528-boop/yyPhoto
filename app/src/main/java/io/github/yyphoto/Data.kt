package io.github.yyphoto

import android.content.*
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import org.json.*
import java.io.File
import java.util.UUID

data class Layer(val text: String = "", val image: String = "", val x: Float, val y: Float,
    val scale: Float = 1f, val angle: Float = 0f, val color: Int = Color.BLACK,
    val sx: Float = 1f, val sy: Float = 1f, val orig: String = "", val font: Int = 0, val fx: Int = 0)

val fonts = listOf("Обычный" to "sans-serif", "Жирный" to "sans-serif-black", "Узкий" to "sans-serif-condensed",
    "С засечками" to "serif", "Моно" to "monospace", "Капитель" to "sans-serif-smallcaps", "Рукопись" to "cursive", "Casual" to "casual")
val effects = listOf("Без", "Контур", "Тень", "Неон", "Плашка", "Дуга")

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
                    getDouble("s").toFloat(), getDouble("a").toFloat(), getInt("c"),
                    optDouble("sx", 1.0).toFloat(), optDouble("sy", 1.0).toFloat(), optString("o"), optInt("f"), optInt("e"))
            } })
    }

    fun save(p: Project) {
        val a = JSONArray()
        p.layers.forEach { a.put(JSONObject().put("t", it.text).put("i", it.image).put("x", it.x).put("y", it.y)
            .put("s", it.scale).put("a", it.angle).put("c", it.color)
            .put("sx", it.sx).put("sy", it.sy).put("o", it.orig).put("f", it.font).put("e", it.fx)) }
        File(dir, "${p.id}.json").writeText(JSONObject().put("name", p.name).put("w", p.w).put("h", p.h)
            .put("bg", p.bg).put("layers", a).toString())
    }

    fun delete(p: Project) {
        File(dir, "${p.id}.json").delete()
        p.layers.flatMap { listOf(it.image, it.orig) }.filter { it.isNotEmpty() }.forEach { File(images, it).delete() }
    }

    fun import(uri: Uri): String {
        val name = UUID.randomUUID().toString()
        c.contentResolver.openInputStream(uri)!!.use { i -> File(images, name).outputStream().use { i.copyTo(it) } }
        return name
    }

    fun savePng(b: Bitmap): String {
        val name = UUID.randomUUID().toString()
        File(images, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return name
    }

    private fun font(i: Int) = Typeface.create(fonts.getOrElse(i) { fonts[0] }.second, Typeface.NORMAL)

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
        if (l.image.isEmpty()) paint.typeface = font(l.font)
        if (l.image.isEmpty()) return paint.measureText(l.text) + 48f to if (l.fx == 5) 280f else 140f
        val b = bitmap(l.image) ?: return 0f to 0f
        return b.width.toFloat() to b.height.toFloat()
    }

    fun draw(cv: Canvas, p: Project) {
        p.layers.forEach { l ->
            cv.save(); cv.translate(l.x, l.y); cv.rotate(l.angle); cv.scale(l.scale * l.sx, l.scale * l.sy)
            if (l.image.isEmpty()) {
                drawText(cv, l)
            } else bitmap(l.image)?.let {
                paint.color = Color.BLACK
                cv.drawBitmap(it, -it.width / 2f, -it.height / 2f, paint)
            }
            cv.restore()
        }
    }

    private fun drawText(cv: Canvas, l: Layer) {
        paint.typeface = font(l.font)
        val w = paint.measureText(l.text)
        val contrast = if (Color.luminance(l.color) > 0.5f) Color.BLACK else Color.WHITE
        paint.color = l.color
        when (l.fx) {
            1 -> { paint.style = Paint.Style.STROKE; paint.strokeWidth = 14f; paint.color = contrast
                cv.drawText(l.text, 0f, 34f, paint); paint.style = Paint.Style.FILL; paint.color = l.color }
            2 -> paint.setShadowLayer(8f, 8f, 8f, 0x99000000.toInt())
            3 -> paint.setShadowLayer(30f, 0f, 0f, l.color)
            4 -> { cv.drawRoundRect(-w / 2 - 24, -70f, w / 2 + 24, 70f, 36f, 36f, paint); paint.color = contrast }
        }
        if (l.fx == 5) {
            val arc = Path().apply { addArc(-w / 2, -60f, w / 2, 180f, 180f, 180f) }
            cv.drawTextOnPath(l.text, arc, 0f, 0f, paint)
        } else cv.drawText(l.text, 0f, 34f, paint)
        if (l.fx == 3) { paint.color = Color.WHITE; cv.drawText(l.text, 0f, 34f, paint) }
        paint.clearShadowLayer()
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
