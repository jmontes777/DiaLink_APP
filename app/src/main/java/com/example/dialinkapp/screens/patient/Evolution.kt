package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val DAY_MILLIS = 24L * 60 * 60 * 1000

// Altura del área de dibujo; los textos de la gráfica quedan fuera y crecen con la fuente.
private val ChartHeight = 180.dp

// ---------- Datos de las gráficas (funciones puras, probadas en EvolutionTest) ----------

// Registros del periodo elegido, del más antiguo al más reciente para dibujar de izquierda a derecha.
internal fun recordsInPeriod(records: List<DailyRecord>, period: EvolutionPeriod, nowMillis: Long): List<DailyRecord> {
    val from = period.days?.let { nowMillis - it * DAY_MILLIS }
    return records.filter { from == null || it.recordedAtMillis in from..nowMillis }.sortedBy { it.recordedAtMillis }
}

// Escala vertical con un pequeño margen. Si todos los valores son iguales, se abre un intervalo de ±1.
internal fun chartRange(values: List<Double>): Pair<Double, Double> {
    val min = values.minOrNull() ?: return 0.0 to 1.0
    val max = values.max()
    // Redondear los límites hacia fuera y usar esos mismos límites para dibujar.
    val span = max - min
    if (!span.isFinite() || max > Double.MAX_VALUE - span * 0.1) return min to max
    val decimals = when {
        span == 0.0 || span >= 5 -> 0
        else -> (1 - kotlin.math.floor(kotlin.math.log10(span)).toInt()).coerceAtLeast(1)
    }
    val margin = if (span == 0.0) 1.0 else span * 0.1
    val lower = (min - margin).toBigDecimal().setScale(decimals, java.math.RoundingMode.FLOOR)
    val upper = (max + margin).toBigDecimal().setScale(decimals, java.math.RoundingMode.CEILING)
    return lower.toDouble() to upper.toDouble()
}

// Posición horizontal entre 0 y 1 según la fecha. Con una sola fecha se dibuja en el centro.
internal fun chartX(time: Long, first: Long, last: Long): Float =
    if (last == first) 0.5f else ((time - first).toDouble() / (last - first)).toFloat()

internal fun historyShortDate(millis: Long): String =
    SimpleDateFormat("dd/MM", Locale.forLanguageTag("es-ES"))
        .apply { timeZone = TimeZone.getTimeZone("Europe/Madrid") }
        .format(Date(millis))

// Una serie de la gráfica. square marca la diastólica: punto cuadrado y línea discontinua.
// Así las dos tensiones se distinguen por la forma y el trazo, no solo por el color.
private class ChartSeries(val label: String, val values: List<Double>, val color: Color, val square: Boolean)

// ---------- Pantalla ----------

@Composable
fun EvolutionContent(
    state: HistoryState,
    period: EvolutionPeriod,
    onSelectPeriod: (EvolutionPeriod) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis()
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item {
            FormDropdownField(
                label = "Periodo",
                options = EvolutionPeriod.entries,
                selected = period,
                optionLabel = { it.label },
                onSelect = onSelectPeriod,
                error = null
            )
        }
        when (state) {
            HistoryState.Loading -> item { LoadingMessage("Cargando tu evolución…") }
            HistoryState.Error -> item {
                ErrorMessage("No se ha podido cargar tu evolución. Comprueba tu conexión.", onRetry)
            }
            is HistoryState.Loaded -> {
                val records = recordsInPeriod(state.records, period, nowMillis)
                if (records.size < 2) {
                    item {
                        InfoMessage(
                            if (records.isEmpty()) "No tienes registros en este periodo."
                            else "Necesitas al menos dos registros en este periodo para ver la evolución."
                        )
                    }
                }
                if (records.isNotEmpty()) {
                    item { WeightChart(records) }
                    item { PressureChart(records) }
                    item {
                        // Las gráficas muestran datos registrados; no indican si son normales.
                        InfoMessage(
                            "Las gráficas muestran tus datos registrados. No indican si los valores " +
                                "son normales. Consulta cualquier duda con tu equipo sanitario."
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeightChart(records: List<DailyRecord>) {
    val last = records.last()
    val values = records.map { it.weightKg }
    ChartCard(
        title = "Peso",
        unit = "kg",
        records = records,
        series = listOf(ChartSeries("Peso", values, MaterialTheme.colorScheme.primary, square = false)),
        summary = "Último peso: ${historyDecimal(last.weightKg)} kg el ${historyShortDate(last.recordedAtMillis)}. " +
            "Mínimo ${historyDecimal(values.min())} kg y máximo ${historyDecimal(values.max())} kg " +
            "en ${records.size} registros.",
        rows = records.reversed().map { "${historyDateTime(it.recordedAtMillis)}: ${historyDecimal(it.weightKg)} kg" }
    )
}

@Composable
private fun PressureChart(records: List<DailyRecord>) {
    val last = records.last()
    ChartCard(
        title = "Tensión arterial",
        unit = "mmHg",
        records = records,
        series = listOf(
            ChartSeries("Sistólica", records.map { it.systolic.toDouble() }, MaterialTheme.colorScheme.primary, square = false),
            ChartSeries("Diastólica", records.map { it.diastolic.toDouble() }, MaterialTheme.colorScheme.tertiary, square = true)
        ),
        summary = "Última tensión: ${last.systolic}/${last.diastolic} mmHg el ${historyShortDate(last.recordedAtMillis)}, " +
            "en ${records.size} registros.",
        rows = records.reversed().map { "${historyDateTime(it.recordedAtMillis)}: ${it.systolic}/${it.diastolic} mmHg" }
    )
}

@Composable
private fun ChartCard(
    title: String,
    unit: String,
    records: List<DailyRecord>,
    series: List<ChartSeries>,
    summary: String,
    rows: List<String>
) {
    val (min, max) = chartRange(series.flatMap { it.values })
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Text(
                text = "$title ($unit)",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            if (series.size > 1) ChartLegend(series)
            // TalkBack lee el resumen en lugar del dibujo; la tabla de abajo da todos los valores.
            Row(modifier = Modifier.clearAndSetSemantics { contentDescription = "Gráfica de $title. $summary" }) {
                Column(
                    modifier = Modifier.height(ChartHeight),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(historyDecimal(max), style = MaterialTheme.typography.bodySmall)
                    Text(historyDecimal(min), style = MaterialTheme.typography.bodySmall)
                }
                LineChart(
                    times = records.map { it.recordedAtMillis },
                    series = series,
                    min = min,
                    max = max,
                    modifier = Modifier.weight(1f).height(ChartHeight)
                        .padding(start = Dimensions.spacingSmall)
                )
            }
            FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(historyShortDate(records.first().recordedAtMillis), style = MaterialTheme.typography.bodySmall)
                Text(historyShortDate(records.last().recordedAtMillis), style = MaterialTheme.typography.bodySmall)
            }
            Text(summary, style = MaterialTheme.typography.bodyLarge)
            HorizontalDivider()
            Text("Valores registrados", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            rows.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun ChartLegend(series: List<ChartSeries>) {
    // FlowRow pasa la segunda entrada a otra línea si no cabe con la fuente grande.
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingExtraSmall)
    ) {
        series.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(modifier = Modifier.size(width = Dimensions.iconLarge, height = Dimensions.iconSmall)) {
                    val middle = size.height / 2
                    drawLine(item.color, Offset(0f, middle), Offset(size.width, middle), strokeWidth = 2.dp.toPx(),
                        pathEffect = if (item.square) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null)
                    drawMarker(center, item.color, item.square, size.height / 3)
                }
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = Dimensions.spacingExtraSmall)
                )
            }
        }
    }
}

// Gráfica de líneas sencilla con Canvas: tres líneas guía, una línea por serie y un punto por registro.
@Composable
private fun LineChart(times: List<Long>, series: List<ChartSeries>, min: Double, max: Double, modifier: Modifier) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = modifier) {
        val marker = 5.dp.toPx()
        val width = size.width - 2 * marker
        val height = size.height - 2 * marker
        for (step in 0..2) {
            val y = marker + height * step / 2f
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        val first = times.first()
        val last = times.last()
        series.forEach { item ->
            val points = item.values.mapIndexed { index, value ->
                Offset(
                    marker + width * chartX(times[index], first, last),
                    marker + height * (1f - ((value - min) / (max - min)).toFloat())
                )
            }
            if (points.size > 1) {
                val path = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(path, item.color, style = seriesStroke(item.square, 3.dp.toPx()))
            }
            points.forEach { drawMarker(it, item.color, item.square, marker) }
        }
    }
}

private fun DrawScope.drawMarker(at: Offset, color: Color, square: Boolean, radius: Float) {
    if (square) drawRect(color, Offset(at.x - radius, at.y - radius), Size(radius * 2, radius * 2))
    else drawCircle(color, radius, at)
}

// ---------- Vistas previas con datos ficticios aislados ----------

private fun previewRecords(): List<DailyRecord> = listOf(
    Triple(70.5, 122L, 80L), Triple(69.8, 118L, 78L), Triple(70.1, 125L, 82L), Triple(69.5, 120L, 79L)
).mapIndexed { index, (weight, systolic, diastolic) ->
    DailyRecord("p$index", "DL-000", "ficticio", 0L, 1_797_750_000_000L - index * DAY_MILLIS,
        weight, systolic, diastolic, "GOOD", "PENDING", null)
}

@Preview(name = "Evolución", showBackground = true, widthDp = 360, heightDp = 1200)
@Preview(name = "Evolución - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun EvolutionPreview() {
    AppTheme {
        EvolutionContent(
            state = HistoryState.Loaded(previewRecords()),
            period = EvolutionPeriod.ALL,
            onSelectPeriod = {},
            onRetry = {},
            nowMillis = 1_797_760_000_000L
        )
    }
}

// Trazo continuo para el peso y la sistólica; discontinuo para la diastólica.
private fun seriesStroke(dashed: Boolean, width: Float) = Stroke(
    width = width,
    pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(width * 4, width * 2)) else null
)
