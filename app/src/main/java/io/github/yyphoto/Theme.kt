@file:OptIn(ExperimentalMaterial3Api::class)
package io.github.yyphoto

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette

data class Prefs(val accent: Int = 0, val mode: Int = 0, val nothing: Boolean = false) {
    fun save(c: Context) = c.getSharedPreferences("ui", 0).edit()
        .putInt("accent", accent).putInt("mode", mode).putBoolean("nothing", nothing).apply()

    companion object {
        fun load(c: Context) = c.getSharedPreferences("ui", 0).run {
            Prefs(getInt("accent", 0), getInt("mode", 0), getBoolean("nothing", false))
        }
    }
}

private val red = Color(0xFFD71921)

@Composable
fun AppTheme(prefs: Prefs, dark: Boolean, content: @Composable () -> Unit) {
    val c = LocalContext.current
    val a = Color(prefs.accent)
    val scheme = when {
        prefs.nothing -> darkColorScheme(
            primary = red, onPrimary = Color.White, primaryContainer = red, onPrimaryContainer = Color.White,
            secondary = red, secondaryContainer = Color(0xFF2A0809), onSecondaryContainer = Color.White,
            background = Color.Black, surface = Color.Black, onBackground = Color.White, onSurface = Color.White,
            surfaceVariant = Color(0xFF161616), onSurfaceVariant = Color(0xFFCCCCCC), outline = red,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0C0C0C),
            surfaceContainer = Color(0xFF111111), surfaceContainerHigh = Color(0xFF181818),
            surfaceContainerHighest = Color(0xFF202020))
        prefs.accent == 0 && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
        prefs.accent == 0 -> if (dark) darkColorScheme() else lightColorScheme()
        dark -> lerp(a, Color.White, .4f).let { main ->
            val box = lerp(a, Color.Black, .55f)
            darkColorScheme(primary = main, onPrimary = Color.Black, primaryContainer = box, onPrimaryContainer = Color.White,
                secondaryContainer = box, onSecondaryContainer = Color.White)
        }
        else -> lerp(a, Color.White, .8f).let { box ->
            lightColorScheme(primary = a, onPrimary = Color.White, primaryContainer = box, onPrimaryContainer = Color.Black,
                secondaryContainer = box, onSecondaryContainer = Color.Black)
        }
    }
    // пиксельный шрифт из FontData.kt
    val matrix = remember {
        runCatching {
            val file = java.io.File(c.cacheDir, "matrix.ttf")
            file.writeBytes(android.util.Base64.decode(FONT_BASE64, android.util.Base64.DEFAULT))
            FontFamily(androidx.compose.ui.text.font.Typeface(Typeface.createFromFile(file)))
        }.getOrDefault(FontFamily.Monospace)
    }
    val t = Typography()
    val type = if (!prefs.nothing) t else Typography(
        t.displayLarge.copy(fontFamily = matrix), t.displayMedium.copy(fontFamily = matrix), t.displaySmall.copy(fontFamily = matrix),
        t.headlineLarge.copy(fontFamily = matrix), t.headlineMedium.copy(fontFamily = matrix), t.headlineSmall.copy(fontFamily = matrix),
        t.titleLarge.copy(fontFamily = matrix), t.titleMedium.copy(fontFamily = matrix), t.titleSmall.copy(fontFamily = matrix),
        t.bodyLarge.copy(fontFamily = matrix), t.bodyMedium.copy(fontFamily = matrix), t.bodySmall.copy(fontFamily = matrix),
        t.labelLarge.copy(fontFamily = matrix), t.labelMedium.copy(fontFamily = matrix), t.labelSmall.copy(fontFamily = matrix))
    CompositionLocalProvider(LocalDots provides prefs.nothing) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

@Composable
fun SettingsSheet(prefs: Prefs, change: (Prefs) -> Unit, close: () -> Unit) {
    val c = LocalContext.current
    val info = remember { c.packageManager.getPackageInfo(c.packageName, 0) }
    var section by remember { mutableStateOf<String?>(null) }
    val back = { if (section == null) close() else { section = null }; Unit }
    Dialog(back, DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(Modifier.fillMaxSize(), topBar = {
            TopAppBar({ Text(section ?: "Настройки") },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } })
        }) { pad ->
            Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp).fillMaxWidth(),
                Arrangement.spacedBy(12.dp)) {
                when (section) {
                    null -> {
                        ListItem({ Text("Внешний вид") }, Modifier.clickable { section = "Внешний вид" },
                            supportingContent = { Text("Дизайн, тема, акцент") },
                            leadingContent = { Icon(Icons.Default.Palette, null) })
                        ListItem({ Text("О приложении") }, Modifier.clickable { section = "О приложении" },
                            supportingContent = { Text("Версия и автор") },
                            leadingContent = { Icon(Icons.Default.Info, null) })
                    }
                    "Внешний вид" -> {
                        Text("Дизайн", style = MaterialTheme.typography.titleMedium)
                        Chips(listOf("Material 3" to false, "Nothing" to true), prefs.nothing) { change(prefs.copy(nothing = it)) }
                        if (!prefs.nothing) {
                            Text("Тема", style = MaterialTheme.typography.titleMedium)
                            Chips(listOf("Система" to 0, "Светлая" to 1, "Тёмная" to 2), prefs.mode) { change(prefs.copy(mode = it)) }
                            Text("Акцент", style = MaterialTheme.typography.titleMedium)
                            FilterChip(prefs.accent == 0, { change(prefs.copy(accent = 0)) }, { Text("Из обоев") })
                            Swatches(prefs.accent, listOf(0xFF6750A4, 0xFFB3261E, 0xFFE8710A, 0xFF386A20, 0xFF006A6A, 0xFF0061A4, 0xFF984061)
                                .map { it.toInt() }) { change(prefs.copy(accent = it)) }
                        }
                    }
                    else -> {
                        Text("yyPhoto", style = MaterialTheme.typography.headlineMedium)
                        Text("Версия 1.0.${info.longVersionCode}")
                        Text("Автор: @kyyrick_tech")
                        Text("Открытый код, лицензия MIT")
                    }
                }
            }
        }
    }
}
