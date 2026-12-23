package io.github.yyphoto

import android.content.*
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import org.json.*
import java.io.File
import java.util.UUID
import kotlin.math.abs

data class Layer(val text: String = "", val image: String = "", val x: Float, val y: Float,
    val scale: Float = 1f, val angle: Float = 0f, val color: Int = Color.BLACK,
    val sx: Float = 1f, val sy: Float = 1f, val orig: String = "", val font: Int = 0, val fx: Int = 0,
    val shape: Int = 0, val name: String = "", val align: Int = 1, val alpha: Float = 1f,
    val flipX: Boolean = false, val flipY: Boolean = false, val mask: Int = 0)

val masks = listOf("Без формы", "Круг", "Сердце", "Звезда", "Скруглённое")

val params = listOf("Экспозиция", "Яркость", "Контраст", "Насыщенность", "Тепло", "Оттенок", "Блёклость")

// название и значения в порядке params
val filters = listOf(
    "Оригинал" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f),
    "Ч/Б" to floatArrayOf(0f, 0f, 0f, -1f, 0f, 0f, 0f),
    "Нуар" to floatArrayOf(-.1f, 0f, .5f, -1f, 0f, 0f, 0f),
    "Сепия" to floatArrayOf(0f, 0f, 0f, -1f, .9f, 0f, .2f),
    "Тёплый" to floatArrayOf(0f, 0f, 0f, .1f, .5f, 0f, 0f),
    "Холодный" to floatArrayOf(0f, 0f, 0f, 0f, -.5f, 0f, 0f),
    "Яркий" to floatArrayOf(.15f, 0f, .15f, .4f, 0f, 0f, 0f),
    "Винтаж" to floatArrayOf(0f, 0f, 0f, -.25f, .35f, 0f, .5f),
    "Мягкий" to floatArrayOf(0f, .05f, -.25f, -.2f, 0f, 0f, .4f),
    "Плёнка" to floatArrayOf(0f, 0f, .2f, -.1f, 0f, -.2f, .25f),
    "Негатив" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f))

private fun colorFilter(p: Project): ColorFilter? {
    if (p.filter == 0 && p.adj.all { it == 0f }) return null
    val v = FloatArray(7) { filters[p.filter].second[it] + p.adj[it] }
    val m = ColorMatrix().apply { setSaturation((1 + v[3]).coerceAtLeast(0f)) }
    val c = (1 + v[2] * .8f).coerceAtLeast(0f)
    val fade = v[6].coerceIn(0f, 1f)
    val gain = Math.pow(2.0, v[0].toDouble()).toFloat() * c * (1 - fade * .3f)
    val base = (128 * (1 - c) + v[1] * 100) * (1 - fade * .3f) + fade * 60
    m.postConcat(ColorMatrix(floatArrayOf(
        gain, 0f, 0f, 0f, base + v[4] * 35,
        0f, gain, 0f, 0f, base - v[5] * 30,
        0f, 0f, gain, 0f, base - v[4] * 35,
        0f, 0f, 0f, 1f, 0f)))
    if (p.filter == 10) m.postConcat(ColorMatrix(floatArrayOf(
        -1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
    return ColorMatrixColorFilter(m)
}

val brushes = listOf("Ручка", "Маркер", "Неон", "Пунктир", "Спрей", "Карандаш", "Перо", "Радуга", "Точки", "Звёзды", "Ластик", "Размытие")
// размытие через плавное уменьшение и увеличение, percent от 0 до 100
fun blurred(src: Bitmap, percent: Float): Bitmap {
    if (percent < 1f) return src
    val f = 1 + percent / 100 * 31
    val tw = (src.width / f).toInt().coerceAtLeast(2); val th = (src.height / f).toInt().coerceAtLeast(2)
    var b = src
    while (b.width / 2 > tw && b.height / 2 > th) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
    b = Bitmap.createScaledBitmap(b, tw, th, true)
    while (b.width * 2 < src.width && b.height * 2 < src.height) b = Bitmap.createScaledBitmap(b, b.width * 2, b.height * 2, true)
    return Bitmap.createScaledBitmap(b, src.width, src.height, true)
}

val shapes = listOf("Квадрат", "Круг", "Скруглённый", "Треугольник", "Звезда", "Печенька",
    "Стрелка", "Двойная стрелка", "Тонкая стрелка", "Шеврон", "Изогнутая стрелка")

val fonts = listOf("Обычный" to "sans-serif", "Жирный" to "sans-serif-black", "Узкий" to "sans-serif-condensed",
    "С засечками" to "serif", "Моно" to "monospace", "Капитель" to "sans-serif-smallcaps", "Minecraft" to "minecraft")
val effects = listOf("Без", "Контур", "Тень", "Неон", "Плашка", "Дуга")

data class Project(val id: String = UUID.randomUUID().toString(), val name: String,
    val w: Int, val h: Int, val bg: Int, val layers: List<Layer> = emptyList(),
    val filter: Int = 0, val adj: List<Float> = List(7) { 0f }, val grad: Int = 0)

class Store(private val c: Context) {
    private val dir = File(c.filesDir, "projects").apply { mkdirs() }
    private val images = File(c.filesDir, "images").apply { mkdirs() }
    private val cache = object : android.util.LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 4096).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    fun all() = dir.listFiles().orEmpty().filter { it.extension == "json" }
        .sortedByDescending { it.lastModified() }.mapNotNull { runCatching { read(it) }.getOrNull() }

    private fun read(f: File): Project {
        val o = JSONObject(f.readText()); val a = o.getJSONArray("layers")
        return Project(f.nameWithoutExtension, o.getString("name"), o.getInt("w"), o.getInt("h"), o.getInt("bg"),
            List(a.length()) { a.getJSONObject(it).run {
                Layer(getString("t"), getString("i"), getDouble("x").toFloat(), getDouble("y").toFloat(),
                    getDouble("s").toFloat(), getDouble("a").toFloat(), getInt("c"),
                    optDouble("sx", 1.0).toFloat(), optDouble("sy", 1.0).toFloat(), optString("o"), optInt("f"), optInt("e"), optInt("sh"), optString("n"), optInt("al", 1), optDouble("op", 1.0).toFloat(), optBoolean("fx"), optBoolean("fy"), optInt("m"))
            } }, o.optInt("fl"),
            o.optString("adj").split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 7 } ?: List(7) { 0f }, o.optInt("g"))
    }

    fun save(p: Project) {
        val a = JSONArray()
        p.layers.forEach { a.put(JSONObject().put("t", it.text).put("i", it.image).put("x", it.x).put("y", it.y)
            .put("s", it.scale).put("a", it.angle).put("c", it.color)
            .put("sx", it.sx).put("sy", it.sy).put("o", it.orig).put("f", it.font).put("e", it.fx).put("sh", it.shape).put("n", it.name).put("al", it.align).put("op", it.alpha).put("fx", it.flipX).put("fy", it.flipY).put("m", it.mask)) }
        File(dir, "${p.id}.json").writeText(JSONObject().put("name", p.name).put("w", p.w).put("h", p.h)
            .put("bg", p.bg).put("g", p.grad).put("fl", p.filter).put("adj", p.adj.joinToString(",")).put("layers", a).toString())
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

    private val pixel by lazy {
        val file = File(c.cacheDir, "text-font.ttf")
        file.writeBytes(android.util.Base64.decode(FONT_BASE64, android.util.Base64.DEFAULT))
        Typeface.createFromFile(file)
    }

    private fun font(i: Int): Typeface {
        val family = fonts.getOrElse(i) { fonts[0] }.second
        return if (family == "minecraft") pixel else Typeface.create(family, Typeface.NORMAL)
    }

    private val behind = java.util.concurrent.ConcurrentHashMap<Project, Bitmap>()

    // всё, что лежит под кистью размытия, в уменьшенном и размытом виде
    private fun behind(p: Project, index: Int): Bitmap {
        val key = p.copy(id = "", name = "", filter = 0, adj = List(7) { 0f },
            layers = p.layers.take(index).filterNot { it.shape == 100 && (it.fx == 10 || it.fx == 11) })
        behind[key]?.let { return it }
        val small = Bitmap.createBitmap((key.w / 4).coerceAtLeast(2), (key.h / 4).coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        val cv = Canvas(small)
        cv.scale(small.width.toFloat() / key.w, small.height.toFloat() / key.h)
        cv.drawColor(key.bg); draw(cv, key)
        val result = blurred(small, 18f)
        if (behind.size > 3) behind.clear()
        behind[key] = result
        return result
    }

    private fun drawMasked(cv: Canvas, b: Bitmap, mask: Int) {
        val w = b.width / 2f; val h = b.height / 2f; val r = minOf(w, h)
        val path = Path()
        when (mask) {
            1 -> path.addCircle(0f, 0f, r, Path.Direction.CW)
            2 -> {
                path.moveTo(0f, r * .9f)
                path.cubicTo(-r * 1.5f, 0f, -r * .8f, -r * 1.2f, 0f, -r * .45f)
                path.cubicTo(r * .8f, -r * 1.2f, r * 1.5f, 0f, 0f, r * .9f)
            }
            3 -> for (i in 0 until 10) {
                val t = i * Math.PI / 5 - Math.PI / 2
                val d = if (i % 2 == 0) r else r * .45f
                val x = (d * kotlin.math.cos(t)).toFloat(); val y = (d * kotlin.math.sin(t)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            else -> path.addRoundRect(-w, -h, w, h, r * .25f, r * .25f, Path.Direction.CW)
        }
        path.close()
        // заливка самим фото даёт гладкие края
        paint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setTranslate(-w, -h) })
        }
        cv.drawPath(path, paint)
        paint.shader = null
    }

    private fun isEraser(l: Layer) = l.shape == 100 && l.fx == 10

    // контур штриха ластика в координатах холста
    private fun outline(l: Layer): Path {
        val q = points(l)
        val line = Path().apply { moveTo(q[0].first, q[0].second); lineTo(q[0].first + 0.1f, q[0].second); q.forEach { lineTo(it.first, it.second) } }
        val out = Path()
        Paint().apply { style = Paint.Style.STROKE; strokeWidth = l.font.toFloat(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            .getFillPath(line, out)
        out.transform(Matrix().apply { setScale(l.scale * l.sx * (if (l.flipX) -1 else 1), l.scale * l.sy * (if (l.flipY) -1 else 1)); postRotate(l.angle); postTranslate(l.x, l.y) })
        return out
    }

    fun bitmap(name: String): Bitmap? = cache.get(name) ?: runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(images, name))) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val k = minOf(1f, 2048f / maxOf(info.size.width, info.size.height))
                d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
            }
        }.getOrNull()?.also { cache.put(name, it) }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        textSize = 96f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }

    fun size(l: Layer): Pair<Float, Float> {
        if (l.shape == 100) points(l).let { q -> return (q.maxOf { abs(it.first) } * 2 + l.font) to (q.maxOf { abs(it.second) } * 2 + l.font) }
        if (l.shape > 0) return 300f to 300f
        if (l.image.isEmpty()) paint.typeface = font(l.font)
        if (l.image.isEmpty()) return l.text.split('\n').let { t -> (t.maxOf { paint.measureText(it) } + 48f) to if (l.fx == 5) 280f else t.size * 120f + 20f }
        val b = bitmap(l.image) ?: return 0f to 0f
        return b.width.toFloat() to b.height.toFloat()
    }

    fun draw(cv: Canvas, p: Project) {
        val saved = cv.save()
        colorFilter(p)?.let { f ->
            cv.saveLayer(0f, 0f, p.w.toFloat(), p.h.toFloat(), Paint().apply { colorFilter = f })
            cv.drawRect(0f, 0f, p.w.toFloat(), p.h.toFloat(), Paint().apply { color = p.bg })
        }
        if (p.grad != 0) cv.drawRect(0f, 0f, p.w.toFloat(), p.h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, p.h.toFloat(), p.bg, p.grad, Shader.TileMode.CLAMP)
        })
        val erasers = p.layers.mapIndexedNotNull { i, l -> if (isEraser(l)) i to outline(l) else null }
        p.layers.forEachIndexed { index, l ->
            if (isEraser(l)) return@forEachIndexed
            val count = cv.save()
            // ластик стирает только рисунки, нанесённые раньше него
            if (l.shape == 100) erasers.forEach { (i, path) -> if (i > index) cv.clipOutPath(path) }
            if (l.alpha < 1f) cv.saveLayerAlpha(null, (l.alpha * 255).toInt())
            if (l.shape == 100 && l.fx == 11) {
                val source = behind(p, index)
                cv.clipPath(outline(l))
                cv.drawBitmap(source, null, RectF(0f, 0f, p.w.toFloat(), p.h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                cv.restoreToCount(count)
                return@forEachIndexed
            }
            cv.translate(l.x, l.y); cv.rotate(l.angle); cv.scale(l.scale * l.sx * (if (l.flipX) -1 else 1), l.scale * l.sy * (if (l.flipY) -1 else 1))
            if (l.shape == 100) drawStroke(cv, l)
            else if (l.shape > 0) drawShape(cv, l)
            else if (l.image.isEmpty()) {
                drawText(cv, l)
            } else bitmap(l.image)?.let {
                paint.color = Color.BLACK
                if (l.mask == 0) cv.drawBitmap(it, -it.width / 2f, -it.height / 2f, paint)
                else drawMasked(cv, it, l.mask)
            }
            cv.restoreToCount(count)
        }
        cv.restoreToCount(saved)
    }

    private fun points(l: Layer) = l.text.split(' ').map { it.substringBefore(',').toFloat() to it.substringAfter(',').toFloat() }

    private fun drawStroke(cv: Canvas, l: Layer) {
        val q = points(l)
        val w = l.font.toFloat()
        val s = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = l.color; style = Paint.Style.STROKE; strokeWidth = w
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val path = Path().apply { moveTo(q[0].first, q[0].second); lineTo(q[0].first + 0.1f, q[0].second); q.forEach { lineTo(it.first, it.second) } }
        when (l.fx) {
            1 -> { s.alpha = 110; s.strokeWidth = w * 2; s.strokeCap = Paint.Cap.SQUARE }
            2 -> s.setShadowLayer(w * 1.5f, 0f, 0f, l.color)
            3 -> s.pathEffect = DashPathEffect(floatArrayOf(w * 2, w * 2), 0f)
        }
        if (l.fx >= 5) {
            val random = java.util.Random(1)
            s.style = Paint.Style.FILL
            var n = 0
            fun at(x: Float, y: Float) {
                when (l.fx) {
                    5 -> repeat(5) { s.alpha = 120; cv.drawCircle(x + (random.nextFloat() - .5f) * w, y + (random.nextFloat() - .5f) * w, 1.5f, s) }
                    6 -> { s.strokeWidth = 4f; cv.drawLine(x - w / 2, y + w / 2, x + w / 2, y - w / 2, s) }
                    7 -> { s.color = Color.HSVToColor(floatArrayOf((n * 4f) % 360, .8f, 1f)); cv.drawCircle(x, y, w / 2, s) }
                    8 -> if (n % (w.toInt() / 2 + 4) == 0) cv.drawCircle(x, y, w / 2, s)
                    else -> if (n % (w.toInt() / 2 + 6) == 0) {
                        s.textSize = w * (1f + random.nextFloat()); s.textAlign = Paint.Align.CENTER
                        cv.drawText("★", x + (random.nextFloat() - .5f) * w, y + (random.nextFloat() - .5f) * w, s)
                    }
                }
                n++
            }
            val m = android.graphics.PathMeasure(path, false)
            val pos = FloatArray(2)
            var d = 0f
            while (d <= m.length) { m.getPosTan(d, pos, null); at(pos[0], pos[1]); d += 2f }
        } else if (l.fx == 4) {
            val random = java.util.Random(1)
            s.strokeWidth = 4f
            q.forEach { (x, y) -> repeat(14) { cv.drawPoint(x + random.nextGaussian().toFloat() * w / 2, y + random.nextGaussian().toFloat() * w / 2, s) } }
        } else cv.drawPath(path, s)
        if (l.fx == 2) { s.clearShadowLayer(); s.color = Color.WHITE; s.strokeWidth = w / 3; cv.drawPath(path, s) }
    }

    private fun drawArrow(cv: Canvas, type: Int) {
        fun poly(vararg v: Int) {
            val path = Path().apply {
                moveTo(v[0].toFloat(), v[1].toFloat())
                for (i in 2 until v.size step 2) lineTo(v[i].toFloat(), v[i + 1].toFloat())
                close()
            }
            cv.drawPath(path, paint)
        }
        when (type) {
            7 -> poly(-150, -50, 20, -50, 20, -120, 150, 0, 20, 120, 20, 50, -150, 50)
            8 -> poly(-150, 0, -50, -110, -50, -45, 50, -45, 50, -110, 150, 0, 50, 110, 50, 45, -50, 45, -50, 110)
            9 -> poly(-150, -10, 90, -10, 50, -55, 70, -70, 150, 0, 70, 70, 50, 55, 90, 10, -150, 10)
            10 -> poly(-90, -150, 90, 0, -90, 150, -90, 70, -10, 0, -90, -70)
            else -> {
                val stroke = Paint(paint).apply { style = Paint.Style.STROKE; strokeWidth = 44f }
                cv.drawPath(Path().apply { moveTo(-120f, 120f); quadTo(-120f, -70f, 60f, -70f) }, stroke)
                poly(50, -140, 150, -70, 50, 0)
            }
        }
    }

    private fun drawShape(cv: Canvas, l: Layer) {
        paint.color = l.color
        when (l.shape) {
            1 -> cv.drawRect(-150f, -150f, 150f, 150f, paint)
            2 -> cv.drawCircle(0f, 0f, 150f, paint)
            3 -> cv.drawRoundRect(-150f, -150f, 150f, 150f, 70f, 70f, paint)
            in 7..11 -> drawArrow(cv, l.shape)
            else -> {
                val n = when (l.shape) { 4 -> 3; 5 -> 10; else -> 120 }
                val path = Path()
                for (i in 0 until n) {
                    val t = i * 2 * Math.PI / n - Math.PI / 2
                    val r = when { l.shape == 5 && i % 2 == 1 -> 65.0
                        l.shape == 6 -> 150 * (0.93 + 0.07 * kotlin.math.cos(8 * t))
                        else -> 150.0 }
                    val x = (r * kotlin.math.cos(t)).toFloat(); val y = (r * kotlin.math.sin(t)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close(); cv.drawPath(path, paint)
            }
        }
    }

    fun render(p: Project): Bitmap {
        val b = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); cv.drawColor(p.bg); draw(cv, p)
        return b
    }

    fun cropped(name: String, r: RectF, blur: Float = 0f): String {
        val src = bitmap(name)!!
        val x = r.left.toInt().coerceIn(0, src.width - 1); val y = r.top.toInt().coerceIn(0, src.height - 1)
        val w = r.width().toInt().coerceIn(1, src.width - x); val h = r.height().toInt().coerceIn(1, src.height - y)
        return if (w == src.width && h == src.height && blur < 1f) name else savePng(blurred(Bitmap.createBitmap(src, x, y, w, h), blur))
    }

    fun thumbnail(p: Project): Bitmap {
        val k = 400f / maxOf(p.w, p.h)
        val b = Bitmap.createBitmap((p.w * k).toInt().coerceAtLeast(1), (p.h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); cv.drawColor(if (p.bg == 0) Color.LTGRAY else p.bg); cv.scale(k, k); draw(cv, p)
        return b
    }

    // цвет точки холста для пипетки
    fun colorAt(p: Project, x: Float, y: Float): Int {
        val b = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); cv.drawColor(p.bg); draw(cv, p.copy(filter = 0, adj = List(7) { 0f }))
        val c = b.getPixel(x.toInt().coerceIn(0, p.w - 1), y.toInt().coerceIn(0, p.h - 1))
        b.recycle()
        return c
    }

    private fun drawText(cv: Canvas, l: Layer) {
        paint.typeface = font(l.font)
        val lines = l.text.split('\n')
        val w = lines.maxOf { paint.measureText(it) }
        val contrast = if (Color.luminance(l.color) > 0.5f) Color.BLACK else Color.WHITE
        paint.color = l.color
        if (l.fx == 4) {
            val h = lines.size * 60f + 10
            cv.drawRoundRect(-w / 2 - 24, -h, w / 2 + 24, h, 36f, 36f, paint); paint.color = contrast
        }
        fun text() {
            if (l.fx == 5) {
                val arc = Path().apply { addArc(-w / 2, -60f, w / 2, 180f, 180f, 180f) }
                cv.drawTextOnPath(lines.joinToString(" "), arc, 0f, 0f, paint)
            } else lines.forEachIndexed { i, line ->
                val side = (w - paint.measureText(line)) / 2
                cv.drawText(line, (l.align - 1) * side, (i - (lines.size - 1) / 2f) * 120f + 34f, paint)
            }
        }
        when (l.fx) {
            1 -> { paint.style = Paint.Style.STROKE; paint.strokeWidth = 14f; paint.color = contrast
                text(); paint.style = Paint.Style.FILL; paint.color = l.color }
            2 -> paint.setShadowLayer(8f, 8f, 8f, 0x99000000.toInt())
            3 -> paint.setShadowLayer(30f, 0f, 0f, l.color)
        }
        text()
        if (l.fx == 3) { paint.color = Color.WHITE; text() }
        paint.clearShadowLayer()
    }

    fun export(p: Project, png: Boolean, quality: Int, k: Float): Uri {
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
        return uri
    }
}
