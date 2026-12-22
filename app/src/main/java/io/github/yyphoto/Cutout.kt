package io.github.yyphoto

import android.graphics.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.abs
import android.graphics.Color as C
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

private fun near(a: Int, b: Int, t: Int) =
    abs(C.red(a) - C.red(b)) <= t && abs(C.green(a) - C.green(b)) <= t && abs(C.blue(a) - C.blue(b)) <= t

// edges = true: заливка от краёв, иначе удаляется весь цвет seed
private fun erase(b: Bitmap, t: Int, edges: Boolean, seed: Int = 0) {
    val w = b.width; val h = b.height
    val px = IntArray(w * h)
    b.getPixels(px, 0, w, 0, 0, w, h)
    if (!edges) {
        for (i in px.indices) if (near(px[i], seed, t)) px[i] = 0
    } else {
        val refs = intArrayOf(px[0], px[w - 1], px[w * (h - 1)], px[w * h - 1])
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var n = 0
        fun add(i: Int) {
            if (!seen[i] && refs.any { near(px[i], it, t) }) { seen[i] = true; stack[n++] = i }
        }
        for (x in 0 until w) { add(x); add(w * (h - 1) + x) }
        for (y in 0 until h) { add(w * y); add(w * y + w - 1) }
        while (n > 0) {
            val i = stack[--n]
            if (i % w > 0) add(i - 1)
            if (i % w < w - 1) add(i + 1)
            if (i >= w) add(i - w)
            if (i < w * (h - 1)) add(i + w)
        }
        for (i in px.indices) if (seen[i]) px[i] = 0
    }
    b.setPixels(px, 0, w, 0, 0, w, h)
}

@Composable
fun Cutout(store: Store, layer: Layer, done: (Layer) -> Unit, cancel: () -> Unit) {
    val origName = layer.orig.ifEmpty { layer.image }
    val original = remember { store.bitmap(origName)!! }
    val work = remember { store.bitmap(layer.image)!!.copy(Bitmap.Config.ARGB_8888, true).apply { setHasAlpha(true) } }
    var mode by remember { mutableIntStateOf(0) }
    var amount by remember { mutableFloatStateOf(40f) }
    var version by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun run(block: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch { withContext(Dispatchers.Default) { block() }; version++; busy = false }
    }
    BackHandler(onBack = cancel)
    Surface {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp), Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
                    val ratio = work.width.toFloat() / work.height
                    Canvas(Modifier.aspectRatio(ratio, maxWidth / maxHeight > ratio).background(Color.Gray)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                if (busy) return@awaitEachGesture
                                val k = work.width.toFloat() / size.width
                                var x = down.position.x * k; var y = down.position.y * k
                                if (mode == 2) {
                                    val seed = work.getPixel(x.toInt().coerceIn(0, work.width - 1), y.toInt().coerceIn(0, work.height - 1))
                                    if (C.alpha(seed) > 0) run { erase(work, amount.toInt(), false, seed) }
                                    return@awaitEachGesture
                                }
                                val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = amount * k
                                    if (mode == 0) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                                    else shader = BitmapShader(original, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                                }
                                val canvas = android.graphics.Canvas(work)
                                var c = down
                                while (c.pressed) {
                                    val nx = c.position.x * k; val ny = c.position.y * k
                                    canvas.drawLine(x, y, nx, ny, brush); x = nx; y = ny
                                    c.consume(); version++
                                    c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                }
                            }
                        }) {
                        version.let { _ ->
                            drawIntoCanvas { it.nativeCanvas.drawBitmap(work, null, RectF(0f, 0f, size.width, size.height), null) }
                        }
                    }
                }
                if (busy) CircularProgressIndicator()
            }
            Chips(listOf("Стереть" to 0, "Вернуть" to 1, "По цвету" to 2), mode) { mode = it }
            Text(if (mode == 2) "Чувствительность: нажмите на цвет" else "Размер кисти / чувствительность")
            Slider(amount, { amount = it }, valueRange = 5f..120f)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TextButton(cancel) { Text("Отмена") }
                TextButton({ run { android.graphics.Canvas(work).drawBitmap(original, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }) } }) { Text("Сброс") }
                FilledTonalButton({ run { erase(work, amount.toInt(), true) } }) { Text("Авто") }
                Button({ scope.launch {
                    val name = withContext(Dispatchers.IO) { store.savePng(work) }
                    done(layer.copy(image = name, orig = origName))
                } }, enabled = !busy) { Text("Готово") }
            }
        }
    }
}

@Composable
fun Crop(store: Store, layer: Layer, done: (Layer) -> Unit, cancel: () -> Unit) {
    val b = remember { store.bitmap(layer.image)!! }
    var r by remember { mutableStateOf(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat())) }
    BackHandler(onBack = cancel)
    fun cut(name: String): String {
        val src = store.bitmap(name)!!
        val x = r.left.toInt().coerceIn(0, src.width - 1); val y = r.top.toInt().coerceIn(0, src.height - 1)
        return store.savePng(Bitmap.createBitmap(src, x, y,
            r.width().toInt().coerceIn(1, src.width - x), r.height().toInt().coerceIn(1, src.height - y)))
    }
    Surface {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), Arrangement.spacedBy(12.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val ratio = b.width.toFloat() / b.height
                Canvas(Modifier.aspectRatio(ratio, maxWidth / maxHeight > ratio).pointerInput(Unit) {
                    awaitEachGesture {
                        var c = awaitFirstDown()
                        val k = b.width.toFloat() / size.width
                        val left = c.position.x * k < r.centerX(); val top = c.position.y * k < r.centerY()
                        while (c.pressed) {
                            val x = (c.position.x * k).coerceIn(0f, b.width.toFloat())
                            val y = (c.position.y * k).coerceIn(0f, b.height.toFloat())
                            r = RectF(r).apply {
                                if (left) this.left = minOf(x, right - 1) else right = maxOf(x, this.left + 1)
                                if (top) this.top = minOf(y, bottom - 1) else bottom = maxOf(y, this.top + 1)
                            }
                            c.consume()
                            c = awaitPointerEvent().changes.firstOrNull { it.id == c.id } ?: break
                        }
                    }
                }) {
                    val k = size.width / b.width
                    drawIntoCanvas { it.nativeCanvas.drawBitmap(b, null, RectF(0f, 0f, size.width, size.height), null) }
                    val at = Offset(r.left * k, r.top * k); val s = Size(r.width() * k, r.height() * k)
                    drawRect(Color(0xFF7F67BE), at, s, style = Stroke(3.dp.toPx()))
                    listOf(at, at + Offset(s.width, 0f), at + Offset(0f, s.height), at + Offset(s.width, s.height))
                        .forEach { drawCircle(Color(0xFF7F67BE), 10.dp.toPx(), it) }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TextButton(cancel) { Text("Отмена") }
                Button({
                    val dx = (r.centerX() - b.width / 2f) * layer.scale * layer.sx
                    val dy = (r.centerY() - b.height / 2f) * layer.scale * layer.sy
                    val a = Math.toRadians(layer.angle.toDouble())
                    done(layer.copy(image = cut(layer.image), orig = if (layer.orig.isEmpty()) "" else cut(layer.orig),
                        x = layer.x + (dx * kotlin.math.cos(a) - dy * kotlin.math.sin(a)).toFloat(),
                        y = layer.y + (dx * kotlin.math.sin(a) + dy * kotlin.math.cos(a)).toFloat()))
                }) { Text("Обрезать") }
            }
        }
    }
}
