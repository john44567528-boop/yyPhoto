package io.github.yyphoto

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

val LocalDots = staticCompositionLocalOf { false }

// перекрывает material3.Icon во всём пакете: в теме Nothing значки рисуются точками
@Composable
fun Icon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    if (!LocalDots.current) {
        androidx.compose.material3.Icon(imageVector, contentDescription, modifier, tint)
        return
    }
    val painter = rememberVectorPainter(imageVector)
    val label = if (contentDescription == null) Modifier else Modifier.semantics { this.contentDescription = contentDescription }
    Box(modifier.then(label).size(24.dp).drawWithCache {
        val n = 12
        val mask = ImageBitmap(n * 4, n * 4)
        CanvasDrawScope().draw(this, layoutDirection, Canvas(mask), Size(n * 4f, n * 4f)) {
            with(painter) { draw(Size(n * 4f, n * 4f)) }
        }
        val pixels = mask.toPixelMap()
        val cell = size.width / n
        val dots = buildList {
            for (x in 0 until n) for (y in 0 until n) {
                var sum = 0f
                for (i in 0..3) for (j in 0..3) sum += pixels[x * 4 + i, y * 4 + j].alpha
                if (sum > 5f) add(Offset((x + .5f) * cell, (y + .5f) * cell))
            }
        }
        onDrawBehind { dots.forEach { drawCircle(tint, cell * .38f, it) } }
    })
}

@Composable
fun RoundField(value: String, change: (String) -> Unit, modifier: Modifier = Modifier, label: String? = null, lines: Int = 1) =
    TextField(value, change, modifier.fillMaxWidth(), label = label?.let { { Text(it) } },
        singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 6,
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent))

val formats = listOf(
    "1:1" to (1080 to 1080), "4:5" to (1080 to 1350), "3:4" to (1080 to 1440), "2:3" to (1080 to 1620),
    "9:16" to (1080 to 1920), "A4" to (1240 to 1754), "5:4" to (1350 to 1080), "4:3" to (1440 to 1080),
    "3:2" to (1620 to 1080), "16:9" to (1920 to 1080), "Шапка" to (1500 to 500))

@Composable
fun FormatPicker(selected: Int, pick: (Int) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        formats.forEachIndexed { i, (name, size) ->
            val (w, h) = size
            Surface({ pick(i) }, shape = RoundedCornerShape(20.dp),
                color = if (i == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.width(88.dp).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(64.dp), Alignment.Center) {
                        val k = 64f / maxOf(w, h)
                        Box(Modifier.size((w * k).dp, (h * k).dp).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp)))
                    }
                    Text(name, style = MaterialTheme.typography.labelLarge)
                    Text("$w×$h", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
