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
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.animation.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import kotlinx.coroutines.*
import kotlin.math.*

private val handles = listOf(-1f, 0f, 1f).flatMap { x -> listOf(-1f, 0f, 1f).map { Offset(x, it) } } - Offset.Zero

@Composable
private fun TopAction(icon: ImageVector, label: String, enabled: Boolean = true, click: () -> Unit) =
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(click, enabled = enabled) { Icon(icon, label) }
        Text(label, style = MaterialTheme.typography.labelSmall)
    }

@Composable
private fun Tool(icon: ImageVector, label: String, selected: Boolean = false, click: () -> Unit) =
    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconToggleButton(selected, { click() }) { Icon(icon, label) }
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }

@Composable
fun Editor(store: Store, initial: Project, startCut: Boolean, close: () -> Unit) {
    var cut by remember { mutableStateOf(startCut) }
    var crop by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var drawing by remember { mutableStateOf(false) }
    var pen by remember { mutableIntStateOf(0xFFB3261E.toInt()) }
    var brush by remember { mutableIntStateOf(0) }
    var width by remember { mutableFloatStateOf(16f) }
    var live by remember { mutableStateOf(emptyList<Offset>()) }
    var cs by remember { mutableStateOf(IntSize.Zero) }
    var z by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    var menu by remember { mutableStateOf(false) }
    var layersOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var bgPanel by remember { mutableStateOf(false) }
    var shared by remember { mutableStateOf<android.net.Uri?>(null) }
    var renaming by remember { mutableStateOf<Int?>(null) }
    var adjust by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var param by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<String?>(null) }
    var p by remember { mutableStateOf(initial) }
    var sel by remember { mutableIntStateOf(if (startCut) 0 else -1) }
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
            if (name == null || store.bitmap(name) == null) toast("Не удалось открыть фото") else pending = name
        }
    }
    var history by remember { mutableStateOf(listOf(initial)) }
    var step by remember { mutableIntStateOf(0) }
    fun commit() {
        if (p != history[step]) {
            history = (history.take(step + 1) + p).takeLast(50)
            step = history.lastIndex
        }
    }
    fun go(d: Int) {
        commit()
        step = (step + d).coerceIn(0, history.lastIndex)
        p = history[step]; sel = -1
    }
    LaunchedEffect(p) { delay(300); commit(); store.save(p) }
    val target = p.layers.getOrNull(sel)
    if (cut && target != null && target.image.isNotEmpty()) {
        Cutout(store, target, { done -> edit { done }; cut = false }) { cut = false }
        return
    }
    if (crop) {
        val shot = remember { store.render(p) }
        Crop(shot, { r, _ ->
            p = p.copy(w = r.width().toInt().coerceAtLeast(16), h = r.height().toInt().coerceAtLeast(16),
                layers = p.layers.map { it.copy(x = it.x - r.left, y = it.y - r.top) })
            sel = -1; z = 1f; off = Offset.Zero; crop = false
        }, false) { crop = false }
        return
    }
    val name = pending
    if (name != null) {
        Crop(store.bitmap(name)!!, { r, blur ->
            val cut = store.cropped(name, r, blur); val b = store.bitmap(cut)!!
            add(Layer(image = cut, x = p.w / 2f, y = p.h / 2f, scale = min(p.w.toFloat() / b.width, p.h.toFloat() / b.height)))
            pending = null
        }) { pending = null }
        return
    }
    fun stroke(q: List<Offset>): Layer {
        val cx = (q.minOf { it.x } + q.maxOf { it.x }) / 2; val cy = (q.minOf { it.y } + q.maxOf { it.y }) / 2
        return Layer(shape = 100, text = q.joinToString(" ") { "${it.x - cx},${it.y - cy}" }, x = cx, y = cy,
            color = pen, font = width.toInt(), fx = brush)
    }
    fun title(l: Layer) = l.name.ifEmpty {
        when {
            l.image.isNotEmpty() -> "Фото"
            l.shape == 100 -> when (l.fx) { 10 -> "Ластик"; 11 -> "Размытие"; else -> "Штрих" }
            l.shape > 0 -> shapes[l.shape - 1]
            else -> l.text
        }
    }
    fun move(l: Layer, d: Int): Boolean {
        val from = p.layers.indexOfFirst { it === l }
        if (from < 0 || from + d !in p.layers.indices) return false
        val selected = p.layers.getOrNull(sel)
        val list = p.layers.toMutableList().apply { add(from + d, removeAt(from)) }
        p = p.copy(layers = list)
        sel = list.indexOfFirst { it === selected }
        return true
    }
    val back = { store.save(p); close() }
    BackHandler(onBack = back)

    Scaffold(
        topBar = { TopAppBar({ Text(p.name, maxLines = 1) },
            navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
            actions = { TopAction(Icons.AutoMirrored.Filled.Undo, "Назад", step > 0 || p != history[step]) { go(-1) }
                TopAction(Icons.AutoMirrored.Filled.Redo, "Вперёд", step < history.lastIndex && p == history[step]) { go(1) }
                if (z != 1f || off != Offset.Zero) TopAction(Icons.Default.FitScreen, "Вписать") { z = 1f; off = Offset.Zero }
                FilledTonalButton({ export = true }) { Text("Экспорт") } }) },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth()) {
                    Text(when {
                        picking -> "Нажмите на холст, чтобы взять цвет"
                        drawing -> "Палец рисует, два пальца двигают холст"
                        sel >= 0 -> "Точки меняют размер, два пальца крутят"
                        else -> "Нажмите на объект, чтобы выбрать"
                    }, style = MaterialTheme.typography.labelMedium)
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    if (bgPanel) {
                        Text("Цвет фона")
                        Swatches(p.bg) { p = p.copy(bg = it) }
                        Text("Градиент: второй цвет")
                        Swatches(p.grad) { p = p.copy(grad = it) }
                    }
                    if (drawing) {
                        Chips(brushes.mapIndexed { i, n -> n to i }, brush) { brush = it }
                        Slider(width, { width = it }, valueRange = 4f..80f)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledIconToggleButton(picking, { picking = it }) { Icon(Icons.Default.Colorize, "Пипетка") }
                            Swatches(pen, colors.drop(1)) { pen = it }
                        }
                    }
                    if (adjust) {
                        Chips(listOf("Фильтры" to false, "Настройки" to true), manual) { manual = it }
                        if (manual) {
                            Chips(params.mapIndexed { i, n -> n to i }, param) { param = it }
                            Text("${params[param]}: ${(p.adj[param] * 100).toInt()}")
                            Slider(p.adj[param], { v -> p = p.copy(adj = p.adj.mapIndexed { i, old -> if (i == param) v else old }) },
                                valueRange = -1f..1f)
                            TextButton({ p = p.copy(adj = List(7) { 0f }, filter = 0) }) { Text("Сбросить всё") }
                        } else Chips(filters.mapIndexed { i, f -> f.first to i }, p.filter) { p = p.copy(filter = it) }
                    }
                    p.layers.getOrNull(sel)?.let { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton({ add(l.copy(x = l.x + 40, y = l.y + 40)) }) { Icon(Icons.Default.ContentCopy, "Копировать") }
                            Text("Прозрачность", style = MaterialTheme.typography.labelMedium)
                            Slider(1f - l.alpha, { v -> edit { it.copy(alpha = 1f - v) } }, Modifier.weight(1f), valueRange = 0f..0.95f)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(l.flipX, { edit { it.copy(flipX = !it.flipX) } }, { Text("⇆ Отразить") })
                            FilterChip(l.flipY, { edit { it.copy(flipY = !it.flipY) } }, { Text("⇅ Отразить") })
                        }
                        if (l.image.isNotEmpty()) Chips(masks.mapIndexed { i, n -> n to i }, l.mask) { v -> edit { it.copy(mask = v) } }
                        if (l.image.isEmpty() && l.shape == 0) {
                            FilledTonalButton({ editing = true; textDialog = true }) { Text("Изменить текст") }
                            Chips(listOf("Слева" to 0, "Центр" to 1, "Справа" to 2), l.align) { v -> edit { it.copy(align = v) } }
                        }
                        if (l.image.isEmpty()) {
                            if (l.shape == 0) {
                            Chips(fonts.mapIndexed { i, f -> f.first to i }, l.font) { v -> edit { it.copy(font = v) } }
                            Chips(effects.mapIndexed { i, n -> n to i }, l.fx) { v -> edit { it.copy(fx = v) } }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledIconToggleButton(picking, { picking = it }) { Icon(Icons.Default.Colorize, "Пипетка") }
                            Swatches(l.color, colors.drop(1)) { c -> edit { it.copy(color = c) } }
                            }
                        }
                    }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
                        Tool(Icons.Default.AddPhotoAlternate, "Фото") { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                        Tool(Icons.Default.TextFields, "Текст") { textDialog = true }
                        Tool(Icons.Default.Category, "Фигуры") { menu = true }
                        Tool(Icons.Default.Brush, "Кисть", drawing) { drawing = !drawing; sel = -1; picking = false }
                        Tool(Icons.Default.Tune, "Коррекция", adjust) { adjust = !adjust }
                        Tool(Icons.Default.Wallpaper, "Фон", bgPanel) { bgPanel = !bgPanel }
                        Tool(Icons.Default.Crop, "Холст") { crop = true }
                        Tool(Icons.Default.Delete, "Удалить") { if (sel in p.layers.indices) {
                            p = p.copy(layers = p.layers.filterIndexed { n, _ -> n != sel }); sel = -1 } }
                    }
                }
            }
        }
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize().clipToBounds().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                commit()
                val middle = Offset(size.width / 2f, size.height / 2f)
                val k = p.w.toFloat() / cs.width.coerceAtLeast(1)
                fun at(q: Offset) = ((q - middle - off) / z + Offset(cs.width / 2f, cs.height / 2f)) * k
                fun local(l: Layer, o: Offset): Offset {
                    val a = -l.angle * PI.toFloat() / 180
                    val d = at(o) - Offset(l.x, l.y)
                    return Offset(d.x * cos(a) - d.y * sin(a), d.x * sin(a) + d.y * cos(a))
                }
                fun half(l: Layer) = store.size(l).let { (w, h) -> Offset(w * l.scale * l.sx / 2, h * l.scale * l.sy / 2) }
                fun inside(l: Layer) = local(l, down.position).let { q -> abs(q.x) <= half(l).x && abs(q.y) <= half(l).y }
                fun view(e: PointerEvent) {
                    val c = e.calculateCentroid()
                    if (c == Offset.Unspecified) return
                    val next = (z * e.calculateZoom()).coerceIn(0.5f, 8f)
                    val d = c - middle
                    off = d - (d - e.calculatePan() - off) * (next / z)
                    z = next
                }
                if (picking) {
                    val q = at(down.position)
                    val c = store.colorAt(p, q.x, q.y)
                    if (c ushr 24 != 0) { if (drawing) pen = c or 0xFF000000.toInt() else edit { it.copy(color = c or 0xFF000000.toInt()) } }
                    picking = false; down.consume()
                    return@awaitEachGesture
                }
                val selected = if (drawing) null else p.layers.getOrNull(sel)
                val handle = selected?.let { l ->
                    val q = local(l, down.position); val s = half(l)
                    handles.map { it to (q - Offset(it.x * s.x, it.y * s.y)).getDistance() }.minByOrNull { it.second }
                        ?.takeIf { it.second < 24.dp.toPx() * k / z }?.first
                }
                val onSelected = handle != null || (selected != null && inside(selected))
                val points = mutableListOf(at(down.position))
                var raw: Offset? = null
                var moved = false
                var multi = false
                do {
                    val e = awaitPointerEvent()
                    val pressed = e.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size > 1) { multi = true; live = emptyList() }
                    if (multi || (pressed[0].position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    val pan = e.calculatePan(); val zoom = e.calculateZoom(); val turn = e.calculateRotation()
                    when {
                        drawing && !multi -> { points.add(at(pressed[0].position)); live = points.toList() }
                        !moved -> {}
                        handle != null && !multi -> edit { l ->
                            val (w, h) = store.size(l); val q = local(l, pressed[0].position)
                            when {
                                handle.x != 0f && handle.y != 0f -> l.copy(scale = (l.scale * q.getDistance() /
                                    half(l).getDistance().coerceAtLeast(1f)).coerceIn(0.05f, 20f))
                                handle.x != 0f -> l.copy(sx = (abs(q.x) * 2 / (w * l.scale)).coerceIn(0.05f, 20f))
                                else -> l.copy(sy = (abs(q.y) * 2 / (h * l.scale)).coerceIn(0.05f, 20f))
                            }
                        }
                        onSelected -> edit {
                            val r = (raw ?: Offset(it.x, it.y)) + pan * (k / z)
                            raw = r
                            val near = 8.dp.toPx() * k / z
                            it.copy(x = if (abs(r.x - p.w / 2f) < near) p.w / 2f else r.x, y = if (abs(r.y - p.h / 2f) < near) p.h / 2f else r.y,
                            scale = (it.scale * zoom).coerceIn(0.05f, 20f), angle = it.angle + turn) }
                        else -> view(e)
                    }
                    e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
                if (drawing) {
                    if (!multi) p = p.copy(layers = p.layers + stroke(points))
                    live = emptyList()
                } else if (!moved && handle == null) {
                    val hit = p.layers.indexOfLast { !(it.shape == 100 && it.fx == 10) && inside(it) }
                    sel = if (hit == sel) -1 else hit
                }
            }
        }.padding(16.dp), Alignment.Center) {
            val wide = maxWidth / maxHeight > p.w.toFloat() / p.h
            Canvas(Modifier.aspectRatio(p.w.toFloat() / p.h, wide).onSizeChanged { cs = it }
                .graphicsLayer { scaleX = z; scaleY = z; translationX = off.x; translationY = off.y }) {
                val k = size.width / p.w
                clipRect {
                    if (p.bg == 0) {
                        val c = 12.dp.toPx()
                        for (i in 0..(size.width / c).toInt()) for (j in 0..(size.height / c).toInt())
                            drawRect(if ((i + j) % 2 == 0) Color.White else Color.LightGray, Offset(i * c, j * c), Size(c, c))
                    } else drawRect(Color(p.bg))
                    drawIntoCanvas {
                        val cv = it.nativeCanvas
                        cv.save(); cv.scale(k, k); store.draw(cv, if (live.isEmpty()) p else p.copy(layers = p.layers + stroke(live))); cv.restore()
                    }
                    p.layers.getOrNull(sel)?.let { l ->
                        val (w, h) = store.size(l)
                        val center = Offset(l.x * k, l.y * k)
                        if (l.x == p.w / 2f) drawLine(Color.Magenta, Offset(center.x, 0f), Offset(center.x, size.height), 1.dp.toPx() / z)
                        if (l.y == p.h / 2f) drawLine(Color.Magenta, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx() / z)
                        val box = Size(w * l.scale * l.sx * k, h * l.scale * l.sy * k)
                        rotate(l.angle, center) {
                            drawRect(Color(0xFF7F67BE), center - Offset(box.width / 2, box.height / 2), box, style = Stroke(2.dp.toPx() / z))
                            handles.forEach { drawCircle(Color(0xFF7F67BE), 7.dp.toPx() / z, center + Offset(it.x * box.width / 2, it.y * box.height / 2)) }
                        }
                    }
                }
            }
            SmallFloatingActionButton({ layersOpen = !layersOpen }, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Default.Layers, "Слои") }
            val panelHeight = (maxHeight - 56.dp).coerceAtLeast(64.dp)
            AnimatedVisibility(layersOpen, Modifier.align(Alignment.TopEnd).padding(top = 56.dp),
                enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) {
                Surface(Modifier.width(260.dp).heightIn(max = panelHeight)
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
                    shape = MaterialTheme.shapes.extraLarge, tonalElevation = 3.dp, shadowElevation = 6.dp) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
                        Text(if (p.layers.isEmpty()) "Слоёв пока нет" else "Слои", Modifier.padding(8.dp),
                            style = MaterialTheme.typography.titleMedium)
                        p.layers.asReversed().toList().forEach { l ->
                            key(System.identityHashCode(l)) {
                                val index = p.layers.indexOfFirst { it === l }
                                Surface({ sel = index }, Modifier.fillMaxWidth().height(64.dp).padding(vertical = 4.dp),
                                    shape = MaterialTheme.shapes.large,
                                    color = if (index == sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.DragHandle, "Перетащить", Modifier.pointerInput(Unit) {
                                            var moved = 0f
                                            val row = 64.dp.toPx()
                                            detectDragGestures(onDragStart = { moved = 0f }) { change, drag ->
                                                change.consume()
                                                moved += drag.y
                                                if (moved > row / 2 && move(l, -1)) moved -= row
                                                else if (moved < -row / 2 && move(l, 1)) moved += row
                                            }
                                        }.padding(12.dp))
                                        Text(title(l), Modifier.weight(1f), maxLines = 1)
                                        IconButton({ renaming = p.layers.indexOfFirst { it === l } }) { Icon(Icons.Default.Edit, "Переименовать") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (textDialog) {
        var t by remember { mutableStateOf(if (editing) p.layers.getOrNull(sel)?.text ?: "" else "") }
        val dismiss = { textDialog = false; editing = false }
        ModalBottomSheet(dismiss) {
            Column(Modifier.padding(24.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
                Text("Текст", style = MaterialTheme.typography.headlineSmall)
                RoundField(t, { t = it }, label = "Введите текст", lines = 2)
                Button({
                    if (t.isNotBlank()) {
                        if (editing) edit { it.copy(text = t.trim()) } else add(Layer(text = t.trim(), x = p.w / 2f, y = p.h / 2f))
                    }
                    dismiss()
                }, Modifier.fillMaxWidth()) { Text("Готово") }
            }
        }
    }
    if (menu) {
        val tint = MaterialTheme.colorScheme.primary.toArgb()
        ModalBottomSheet({ menu = false }) {
            LazyVerticalGrid(GridCells.Adaptive(80.dp), contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shapes.size) { n ->
                    Surface({ add(Layer(shape = n + 1, x = p.w / 2f, y = p.h / 2f, color = tint)); menu = false },
                        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Canvas(Modifier.aspectRatio(1f).padding(12.dp)) {
                            drawIntoCanvas {
                                val cv = it.nativeCanvas
                                cv.save(); cv.scale(size.width / 300f, size.width / 300f)
                                store.draw(cv, Project(name = "", w = 300, h = 300, bg = 0,
                                    layers = listOf(Layer(shape = n + 1, x = 150f, y = 150f, color = tint))))
                                cv.restore()
                            }
                        }
                    }
                }
            }
        }
    }
    renaming?.let { n ->
        var t by remember(n) { mutableStateOf(p.layers.getOrNull(n)?.let { title(it) } ?: "") }
        AlertDialog({ renaming = null }, title = { Text("Название слоя") },
            text = { RoundField(t, { t = it }) },
            confirmButton = { Button({
                p = p.copy(layers = p.layers.mapIndexed { i, l -> if (i == n) l.copy(name = t.trim()) else l })
                renaming = null
            }) { Text("Готово") } },
            dismissButton = { TextButton({ renaming = null }) { Text("Отмена") } })
    }
    shared?.let { uri ->
        AlertDialog({ shared = null }, title = { Text("Сохранено в Pictures/yyPhoto") },
            confirmButton = { Button({
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/*")
                    .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(android.content.Intent.createChooser(send, "Поделиться"))
                shared = null
            }) { Text("Поделиться") } },
            dismissButton = { TextButton({ shared = null }) { Text("Закрыть") } })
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
                        shared = withContext(Dispatchers.IO) { runCatching { store.export(snapshot, png, q.toInt(), k) }.getOrNull() }
                        if (shared == null) toast("Ошибка экспорта")
                    }
                }, Modifier.fillMaxWidth()) { Text("Сохранить") }
            }
        }
    }
}
