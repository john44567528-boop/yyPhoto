@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
package io.github.yyphoto

import android.os.*
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import kotlinx.coroutines.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.*

val colors = listOf(0, -1, 0xFF000000.toInt(), 0xFFEADDFF.toInt(), 0xFFB3261E.toInt(),
    0xFFFFD54F.toInt(), 0xFF386A20.toInt(), 0xFF0061A4.toInt())

val Cookie = GenericShape { s, _ ->
    for (i in 0..120) {
        val t = i / 120f * 2 * PI.toFloat()
        val r = s.minDimension / 2 * (0.93f + 0.07f * cos(8 * t))
        val x = s.width / 2 + r * cos(t); val y = s.height / 2 + r * sin(t)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

class MainActivity : ComponentActivity() {
    // значок на рабочем столе меняется после выхода из приложения, чтобы его не закрыло во время работы
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        val nothing = Prefs.load(this).nothing
        fun set(name: String, on: Boolean) {
            val part = android.content.ComponentName(this, "io.github.yyphoto.$name")
            val state = if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            if (packageManager.getComponentEnabledSetting(part) != state)
                packageManager.setComponentEnabledSetting(part, state, android.content.pm.PackageManager.DONT_KILL_APP)
        }
        // сначала включаем новый значок, потом выключаем старый
        set(if (nothing) "IconNothing" else "IconMaterial", true)
        set(if (nothing) "IconMaterial" else "IconNothing", false)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        val store = Store(applicationContext)
        setContent {
            var prefs by remember { mutableStateOf(Prefs.load(this)) }
            val dark = prefs.nothing || when (prefs.mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                val bar = SystemBarStyle.auto(0, 0) { dark }
                enableEdgeToEdge(bar, bar)
            }
            AppTheme(prefs, dark) {
                var open by remember { mutableStateOf<Project?>(null) }
                var cut by remember { mutableStateOf(false) }
                open?.let { Editor(store, it, cut) { open = null } } ?: Home(store, prefs, { prefs = it; it.save(this) }) { p, c -> cut = c; open = p }
            }
        }
    }
}

@Composable
fun Swatches(selected: Int, list: List<Int> = colors, pick: (Int) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        list.forEach { c ->
            Box(Modifier.size(44.dp).background(if (c == 0) Color.LightGray else Color(c), Cookie)
                .border(if (c == selected) 3.dp else 1.dp, MaterialTheme.colorScheme.primary, Cookie)
                .clickable { pick(c) }, Alignment.Center) {
                if (c == 0) Icon(Icons.Default.GridOn, "Прозрачный", tint = Color.DarkGray)
            }
        }
    }

@Composable
fun <T> Chips(items: List<Pair<String, T>>, value: T, pick: (T) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        items.forEach { (n, v) -> FilterChip(v == value, { pick(v) }, { Text(n) }) }
    }

@Composable
fun Home(store: Store, prefs: Prefs, change: (Prefs) -> Unit, open: (Project, Boolean) -> Unit) {
    var settings by remember { mutableStateOf(false) }
    if (settings) SettingsSheet(prefs, change) { settings = false }
    val cutScope = rememberCoroutineScope()
    val cutPicker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) cutScope.launch {
            val name = withContext(Dispatchers.IO) { runCatching { store.import(uri) }.getOrNull() } ?: return@launch
            val b = store.bitmap(name) ?: return@launch
            val p = Project(name = "Вырезка", w = b.width, h = b.height, bg = 0,
                layers = listOf(Layer(image = name, x = b.width / 2f, y = b.height / 2f)))
            store.save(p); open(p, true)
        }
    }
    var list by remember { mutableStateOf(store.all()) }
    var create by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Project?>(null) }
    Scaffold(
        topBar = { LargeTopAppBar({ Column {
            Text("yyPhoto")
            Text("Долгое нажатие на проект удаляет его", style = MaterialTheme.typography.labelMedium)
        } }, actions = { IconButton({ settings = true }) { Icon(Icons.Default.Settings, "Настройки") } }) },
        floatingActionButton = { Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ExtendedFloatingActionButton({ cutPicker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                containerColor = MaterialTheme.colorScheme.secondaryContainer) { Icon(Icons.Default.ContentCut, null); Spacer(Modifier.width(8.dp)); Text("Вырезать фон") }
            ExtendedFloatingActionButton({ create = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Новый проект") }
        } }
    ) { pad ->
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.id }) { p ->
                ElevatedCard(Modifier.combinedClickable(onLongClick = { remove = p }) { open(p, false) }, shape = MaterialTheme.shapes.extraLarge) {
                    val preview = remember(p) { store.thumbnail(p).asImageBitmap() }
                    Image(preview, p.name, Modifier.fillMaxWidth().aspectRatio(1f).padding(8.dp), contentScale = ContentScale.Fit)
                    Text(p.name, Modifier.padding(16.dp, 4.dp, 16.dp, 12.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
            }
        }
    }
    remove?.let { p ->
        AlertDialog({ remove = null }, title = { Text("Удалить «${p.name}»?") },
            confirmButton = { TextButton({ store.delete(p); list = store.all(); remove = null }) { Text("Удалить") } },
            dismissButton = { TextButton({ remove = null }) { Text("Отмена") } })
    }
    if (create) {
        var name by remember { mutableStateOf("Проект ${list.size + 1}") }
        var bg by remember { mutableIntStateOf(-1) }
        var format by remember { mutableIntStateOf(0) }
        var photo by remember { mutableStateOf<String?>(null) }
        var raw by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            if (uri != null) scope.launch {
                val name = withContext(Dispatchers.IO) { runCatching { store.import(uri) }.getOrNull() }
                if (name != null && store.bitmap(name) != null) raw = name
            }
        }
        raw?.let { name ->
            Dialog({ raw = null }, DialogProperties(usePlatformDefaultWidth = false)) {
                Crop(store.bitmap(name)!!, { r, blur -> photo = store.cropped(name, r, blur); bg = 0; raw = null }) { raw = null }
            }
        }
        if (raw == null) ModalBottomSheet({ create = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
                Text("Новый проект", style = MaterialTheme.typography.headlineSmall)
                RoundField(name, { name = it }, label = "Название")
                FilledTonalButton({ picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth()) { Text(if (photo == null) "Выбрать фото" else "Фото выбрано ✓") }
                if (photo == null) FormatPicker(format) { format = it }
                Swatches(bg) { bg = it }
                Button({
                    val b = photo?.let { store.bitmap(it) }
                    val p = Project(name = name.ifBlank { "Проект" }, w = b?.width ?: formats[format].second.first, h = b?.height ?: formats[format].second.second, bg = bg,
                        layers = if (b == null) emptyList() else listOf(Layer(image = photo!!, x = b.width / 2f, y = b.height / 2f)))
                    store.save(p); create = false; open(p, false)
                }, Modifier.fillMaxWidth()) { Text("Создать") }
            }
        }
    }
}
