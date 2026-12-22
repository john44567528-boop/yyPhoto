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
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        val store = Store(applicationContext)
        setContent {
            val dark = isSystemInDarkTheme()
            val scheme = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(scheme) {
                var open by remember { mutableStateOf<Project?>(null) }
                open?.let { Editor(store, it) { open = null } } ?: Home(store) { open = it }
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
fun Home(store: Store, open: (Project) -> Unit) {
    var list by remember { mutableStateOf(store.all()) }
    var create by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Project?>(null) }
    Scaffold(
        topBar = { LargeTopAppBar({ Text("yyPhoto") }) },
        floatingActionButton = { LargeFloatingActionButton({ create = true }, shape = Cookie) { Icon(Icons.Default.Add, "Новый проект") } }
    ) { pad ->
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.id }) { p ->
                Surface(Modifier.aspectRatio(1f).combinedClickable(onLongClick = { remove = p }) { open(p) },
                    MaterialTheme.shapes.extraLarge, MaterialTheme.colorScheme.secondaryContainer) {
                    Box(Modifier.padding(20.dp), Alignment.BottomStart) { Text(p.name, style = MaterialTheme.typography.titleMedium) }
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
        var h by remember { mutableIntStateOf(1080) }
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
                Crop(store.bitmap(name)!!, { r -> photo = store.cropped(name, r); bg = 0; raw = null }) { raw = null }
            }
        }
        if (raw == null) AlertDialog({ create = false }, title = { Text("Новый проект") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, shape = MaterialTheme.shapes.large)
                OutlinedButton({ picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Text(if (photo == null) "Выбрать фото" else "Фото выбрано ✓") }
                if (photo == null) Chips(listOf("1:1" to 1080, "4:5" to 1350, "9:16" to 1920), h) { h = it }
                Swatches(bg) { bg = it }
            } },
            confirmButton = { Button({ val b = photo?.let { store.bitmap(it) }
                val p = Project(name = name.ifBlank { "Проект" }, w = b?.width ?: 1080, h = b?.height ?: h, bg = bg,
                    layers = if (b == null) emptyList() else listOf(Layer(image = photo!!, x = b.width / 2f, y = b.height / 2f)))
                store.save(p); create = false; open(p) }) { Text("Создать") } })
    }
}
