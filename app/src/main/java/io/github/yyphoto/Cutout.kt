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

// Удаляется только связанная область: заливка останавливается на границе другого цвета.
// start < 0 — от краёв фото, иначе от точки касания.
private fun erase(b: Bitmap, t: Int, start: Int = -1) {
    val w = b.width; val h = b.height
    val px = IntArray(w * h)
    b.getPixels(px, 0, w, 0, 0, w, h)
    val refs = if (start < 0) intArrayOf(px[0], px[w - 1], px[w * (h - 1)], px[w * h - 1]) else intArrayOf(px[start])
    val seen = BooleanArray(w * h)
    val stack = IntArray(w * h)
    var n = 0
    fun add(i: Int) {
        // прозрачные пиксели пропускаем насквозь, чтобы повторное «Авто» шло дальше
        if (!seen[i] && ((start < 0 && C.alpha(px[i]) == 0) || refs.any { C.alpha(it) > 0 && near(px[i], it, t) })) {
            seen[i] = true; stack[n++] = i
        }
    }
    if (start < 0) {
        for (x in 0 until w) { add(x); add(w * (h - 1) + x) }
        for (y in 0 until h) { add(w * y); add(w * y + w - 1) }
    } else add(start)
    while (n > 0) {
        val i = stack[--n]
        if (i % w > 0) add(i - 1)
        if (i % w < w - 1) add(i + 1)
        if (i >= w) add(i - w)
        if (i < w * (h - 1)) add(i + w)
    }
    for (i in px.indices) if (seen[i]) px[i] = 0
    b.setPixels(px, 0, w, 0, 0, w, h)
}

@Composable
fun Cutout(store: Store, layer: Layer, done: (Layer) -> Unit, cancel: () -> Unit) {
    val origName = layer.orig.ifEmpty { layer.image }
    val original = remember { store.bitmap(origName)!! }
    val work = remember { store.bitmap(layer.image)!!.copy(Bitmap.Config.ARGB_8888, true).apply { setHasAlpha(true) } }
    var mode by remember { mutableIntStateOf(0) }
    var amount by remember { mutableFloatStateOf(40f) }
    var tolerance by remember { mutableFloatStateOf(30f) }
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
                                    val px = x.toInt().coerceIn(0, work.width - 1); val py = y.toInt().coerceIn(0, work.height - 1)
                                    if (C.alpha(work.getPixel(px, py)) > 0) run { erase(work, tolerance.toInt(), py * work.width + px) }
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
            Text(listOf("Водите пальцем, чтобы стереть", "Водите пальцем, чтобы вернуть", "Нажмите на фон: уберётся только эта область")[mode],
                style = MaterialTheme.typography.labelMedium)
            Chips(listOf("Стереть" to 0, "Вернуть" to 1, "По цвету" to 2), mode) { mode = it }
            if (mode == 2) {
                Text("Чувствительность: ${tolerance.toInt()}")
                Slider(tolerance, { tolerance = it }, valueRange = 3f..100f)
            } else {
                Text("Размер кисти")
                Slider(amount, { amount = it }, valueRange = 5f..120f)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TextButton(cancel) { Text("Отмена") }
                TextButton({ run { android.graphics.Canvas(work).drawBitmap(original, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }) } }) { Text("Сброс") }
                FilledTonalButton({ run { erase(work, tolerance.toInt()) } }) { Text("Авто") }
                Button({ scope.launch {
                    val name = withContext(Dispatchers.IO) { store.savePng(work) }
                    done(layer.copy(image = name, orig = origName))
                } }, enabled = !busy) { Text("Готово") }
            }
        }
    }
}

@Composable
fun Crop(b: Bitmap, done: (RectF, Float) -> Unit, canBlur: Boolean = true, cancel: () -> Unit) {
    var blur by remember { mutableFloatStateOf(0f) }
    val shown = remember(blur.toInt()) { blurred(b, blur.toInt().toFloat()) }
    var r by remember { mutableStateOf(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat())) }
    BackHandler(onBack = cancel)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().padding(24.dp), Arrangement.spacedBy(12.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val ratio = b.width.toFloat() / b.height
                Canvas(Modifier.aspectRatio(ratio, maxWidth / maxHeight > ratio).background(Color.Gray).pointerInput(Unit) {
                    awaitEachGesture {
                        var c = awaitFirstDown()
                        val k = b.width.toFloat() / size.width
                        val left = c.position.x * k < r.centerX(); val top = c.position.y * k < r.centerY()
                        while (c.pressed) {
                            val x = (c.position.x * k).coerceIn(0f, b.width.toFloat())
                            val y = (c.position.y * k).coerceIn(0f, b.height.toFloat())
                            r = RectF(r).apply {
                                if (left) this.left = minOf(x, right - 16).coerceAtLeast(0f) else right = maxOf(x, this.left + 16).coerceAtMost(b.width.toFloat())
                                if (top) this.top = minOf(y, bottom - 16).coerceAtLeast(0f) else bottom = maxOf(y, this.top + 16).coerceAtMost(b.height.toFloat())
                            }
                            c.consume()
                            c = awaitPointerEvent().changes.firstOrNull { it.id == c.id } ?: break
                        }
                    }
                }) {
                    val k = size.width / b.width
                    drawIntoCanvas { it.nativeCanvas.drawBitmap(shown, null, RectF(0f, 0f, size.width, size.height), null) }
                    val at = Offset(r.left * k, r.top * k); val s = Size(r.width() * k, r.height() * k)
                    drawRect(Color(0xFF7F67BE), at, s, style = Stroke(3.dp.toPx()))
                    listOf(at, at + Offset(s.width, 0f), at + Offset(0f, s.height), at + Offset(s.width, s.height))
                        .forEach { drawCircle(Color(0xFF7F67BE), 10.dp.toPx(), it) }
                }
            }
            Text("Тяните углы рамки · ${r.width().toInt()} × ${r.height().toInt()}")
            if (canBlur) {
                Text("Размытие: ${blur.toInt()}%")
                Slider(blur, { blur = it }, valueRange = 0f..100f)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TextButton(cancel) { Text("Отмена") }
                Button({ done(r, blur.toInt().toFloat()) }) { Text("Готово") }
            }
        }
    }
}
