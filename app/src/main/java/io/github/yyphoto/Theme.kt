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
    // шрифт скачивается при сборке, без него будет моноширинный
    val matrix = remember {
        runCatching { FontFamily(androidx.compose.ui.text.font.Typeface(Typeface.createFromAsset(c.assets, "matrix.ttf"))) }
            .getOrDefault(FontFamily.Monospace)
    }
    val t = Typography()
    val type = if (!prefs.nothing) t else Typography(
        t.displayLarge.copy(fontFamily = matrix), t.displayMedium.copy(fontFamily = matrix), t.displaySmall.copy(fontFamily = matrix),
        t.headlineLarge.copy(fontFamily = matrix), t.headlineMedium.copy(fontFamily = matrix), t.headlineSmall.copy(fontFamily = matrix),
        t.titleLarge.copy(fontFamily = matrix), t.titleMedium.copy(fontFamily = matrix), t.titleSmall.copy(fontFamily = matrix),
        t.bodyLarge.copy(fontFamily = matrix), t.bodyMedium.copy(fontFamily = matrix), t.bodySmall.copy(fontFamily = matrix),
        t.labelLarge.copy(fontFamily = matrix), t.labelMedium.copy(fontFamily = matrix), t.labelSmall.copy(fontFamily = matrix))
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}

@Composable
fun SettingsSheet(prefs: Prefs, change: (Prefs) -> Unit, close: () -> Unit) {
    val c = LocalContext.current
    val info = remember { c.packageManager.getPackageInfo(c.packageName, 0) }
    ModalBottomSheet(close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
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
            HorizontalDivider()
            Text("О приложении", style = MaterialTheme.typography.titleMedium)
            Text("yyPhoto · версия 1.0.${info.longVersionCode}")
            Text("Автор: @kyyrick_tech")
        }
    }
}
