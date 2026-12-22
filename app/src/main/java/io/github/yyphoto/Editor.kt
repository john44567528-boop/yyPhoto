@file:OptIn(ExperimentalMaterial3Api::class)
package io.github.yyphoto

import android.widget.Toast
import androidx.activity.compose.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.*

@Composable
fun Editor(store: Store, initial: Project, close: () -> Unit) {
    var p by remember { mutableStateOf(initial) }
    var sel by remember { mutableIntStateOf(-1) }
    var textDialog by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun toast(s: String) = Toast.makeText(context, s, Toast.LENGTH_SHORT).show()
    fun add(l: Layer) { p = p.copy(layers = p.layers + l); sel = p.layers.lastIndex }
    fun edit(f: (Layer) -> Layer) {
        if (sel in p.layers.indices) p = p.copy(layers = p.layers.mapIndexed { i, l -> if (i == sel) f(l) else l })
    }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val name = withContext(Dispatchers.IO) { runCatching { store.import(uri) }.getOrNull() }
            val b = name?.let { store.bitmap(it) }
            if (b == null) toast("Не удалось открыть фото")
            else add(Layer(image = name, x = p.w / 2f, y = p.h / 2f, scale = min(p.w.toFloat() / b.width, p.h.toFloat() / b.height)))
        }
    }
    LaunchedEffect(p) { delay(300); store.save(p) }
    val back = { store.save(p); close() }
    BackHandler(onBack = back)

    Scaffold(
        topBar = { TopAppBar({ Text(p.name, maxLines = 1) },
            navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
            actions = { FilledTonalButton({ export = true }) { Text("Экспорт") } }) },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth()) {
                    p.layers.getOrNull(sel)?.let { l ->
                        if (l.image.isEmpty()) Swatches(l.color, colors.drop(1)) { c -> edit { it.copy(color = c) } }
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                        FilledTonalIconButton({ picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Icon(Icons.Default.AddPhotoAlternate, "Фото") }
                        FilledTonalIconButton({ textDialog = true }) { Icon(Icons.Default.TextFields, "Текст") }
                        IconButton({ if (sel in p.layers.indices) { val l = p.layers[sel]
                            p = p.copy(layers = p.layers - l + l); sel = p.layers.lastIndex } }) { Icon(Icons.Default.FlipToFront, "Наверх") }
                        IconButton({ if (sel in p.layers.indices) {
                            p = p.copy(layers = p.layers.filterIndexed { i, _ -> i != sel }); sel = -1 } }) { Icon(Icons.Default.Delete, "Удалить слой") }
                    }
                }
            }
        }
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).padding(16.dp).fillMaxSize(), Alignment.Center) {
            val wide = maxWidth / maxHeight > p.w.toFloat() / p.h
            Canvas(Modifier.aspectRatio(p.w.toFloat() / p.h, wide)
                .pointerInput(Unit) {
                    detectTapGestures { o ->
                        val k = p.w.toFloat() / size.width
                        sel = p.layers.indexOfLast { l ->
                            val (w, h) = store.size(l)
                            val a = -l.angle * PI.toFloat() / 180
                            val dx = o.x * k - l.x; val dy = o.y * k - l.y
                            abs(dx * cos(a) - dy * sin(a)) <= w * l.scale / 2 && abs(dx * sin(a) + dy * cos(a)) <= h * l.scale / 2
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, turn ->
                        val k = p.w.toFloat() / size.width
                        edit { it.copy(x = it.x + pan.x * k, y = it.y + pan.y * k,
                            scale = (it.scale * zoom).coerceIn(0.05f, 20f), angle = it.angle + turn) }
                    }
                }) {
                val k = size.width / p.w
                clipRect {
                    if (p.bg == 0) {
                        val c = 12.dp.toPx()
                        for (i in 0..(size.width / c).toInt()) for (j in 0..(size.height / c).toInt())
                            drawRect(if ((i + j) % 2 == 0) Color.White else Color.LightGray, Offset(i * c, j * c), Size(c, c))
                    } else drawRect(Color(p.bg))
                    drawIntoCanvas {
                        val cv = it.nativeCanvas
                        cv.save(); cv.scale(k, k); store.draw(cv, p); cv.restore()
                    }
                    p.layers.getOrNull(sel)?.let { l ->
                        val (w, h) = store.size(l)
                        val center = Offset(l.x * k, l.y * k)
                        val box = Size(w * l.scale * k, h * l.scale * k)
                        rotate(l.angle, center) {
                            drawRect(Color(0xFF7F67BE), center - Offset(box.width / 2, box.height / 2), box, style = Stroke(2.dp.toPx()))
                        }
                    }
                }
            }
        }
    }

    if (textDialog) {
        var t by remember { mutableStateOf("") }
        AlertDialog({ textDialog = false }, title = { Text("Текст") },
            text = { OutlinedTextField(t, { t = it }, singleLine = true, shape = MaterialTheme.shapes.large) },
            confirmButton = { Button({ if (t.isNotBlank()) add(Layer(text = t, x = p.w / 2f, y = p.h / 2f)); textDialog = false }) { Text("Добавить") } })
    }
    if (export) {
        var png by remember { mutableStateOf(true) }
        var q by remember { mutableFloatStateOf(90f) }
        var k by remember { mutableFloatStateOf(1f) }
        ModalBottomSheet({ export = false }) {
            Column(Modifier.padding(24.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
                Chips(listOf("PNG" to true, "JPG" to false), png) { png = it }
                Chips(listOf("0.5×" to 0.5f, "1×" to 1f, "2×" to 2f), k) { k = it }
                Text("${(p.w * k).toInt()} × ${(p.h * k).toInt()}")
                if (!png) { Text("Качество ${q.toInt()}%"); Slider(q, { q = it }, valueRange = 10f..100f) }
                Button({
                    export = false
                    val snapshot = p
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { runCatching { store.export(snapshot, png, q.toInt(), k) }.isSuccess }
                        toast(if (ok) "Сохранено в Pictures/yyPhoto" else "Ошибка экспорта")
                    }
                }, Modifier.fillMaxWidth()) { Text("Сохранить") }
            }
        }
    }
}
