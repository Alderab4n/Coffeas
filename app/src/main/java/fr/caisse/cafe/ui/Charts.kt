package fr.caisse.cafe.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.caisse.cafe.data.ConsoPoint
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Regroupe les consommations par jour : quantités par défaut, ou la valeur donnée par [value].
 * Toutes les cases de la période sont présentes, même vides, pour que l'axe du temps soit régulier.
 */
fun consoBuckets(
    points: List<ConsoPoint>, from: Long, now: Long = System.currentTimeMillis(),
    value: (ConsoPoint) -> Float = { it.qty.toFloat() },
): List<Pair<String, Float>> {
    val start = if (from > 0) from else points.firstOrNull()?.ts ?: now
    val cal = Calendar.getInstance().apply {
        timeInMillis = start
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val fmt = SimpleDateFormat("dd/MM", Locale.FRANCE)
    val out = mutableListOf<Pair<String, Float>>()
    var i = 0
    while (cal.timeInMillis <= now) {
        val label = fmt.format(cal.time)
        cal.add(Calendar.DAY_OF_MONTH, 1)
        var sum = 0f
        while (i < points.size && points[i].ts < cal.timeInMillis) { if (points[i].ts >= start) sum += value(points[i]); i++ }
        out += label to sum
    }
    return out
}

/** Graphique en barres simple ; une étiquette de date sur quelques barres seulement pour rester lisible. */
@Composable
fun BarChart(bars: List<Pair<String, Float>>, modifier: Modifier = Modifier.fillMaxWidth().height(200.dp)) {
    val barColor = MaterialTheme.colorScheme.primary
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val textPx = with(LocalDensity.current) { 11.sp.toPx() }
    Canvas(modifier) {
        if (bars.isEmpty()) return@Canvas
        val paint = Paint().apply { color = textColor; textSize = textPx; isAntiAlias = true }
        val max = bars.maxOf { it.second }.coerceAtLeast(1f)
        val left = paint.measureText(max.toInt().toString()) + 8f
        val bottom = size.height - textPx - 8f
        val slot = (size.width - left) / bars.size
        val labelEvery = (bars.size / 7).coerceAtLeast(1)
        drawIntoCanvas { c ->
            c.nativeCanvas.drawText(max.toInt().toString(), 0f, textPx, paint)
            c.nativeCanvas.drawText("0", 0f, bottom, paint)
        }
        drawLine(gridColor, Offset(left, 0f), Offset(size.width, 0f))
        drawLine(gridColor, Offset(left, bottom), Offset(size.width, bottom))
        bars.forEachIndexed { i, (label, v) ->
            val h = (v / max) * (bottom - 4f)
            val x = left + i * slot + slot * 0.15f
            if (v > 0) drawRoundRect(barColor, Offset(x, bottom - h), Size(slot * 0.7f, h), CornerRadius(3f, 3f))
            if (i % labelEvery == 0) drawIntoCanvas { c ->
                c.nativeCanvas.drawText(label, left + i * slot, size.height - 2f, paint)
            }
        }
    }
}
