package com.example.dialinkapp.screens.nurse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.dialinkapp.R
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.ui.theme.Dimensions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun dateTime(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy · HH:mm", Locale.forLanguageTag("es-ES")).format(Date(millis))

private fun decimal(value: Double): String =
    if (value.isFinite()) value.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')
    else "Sin dato"

@Composable
internal fun NurseRecords(
    panel: NurseState,
    state: ClinicalState?,
    onSelect: (String) -> Unit,
    onRetry: () -> Unit
) {
    val list = rememberLazyListState()
    val record = state?.selected
    LazyColumn(
        state = if (record == null) list else rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                Text(
                    if (record == null) "Registros clínicos" else "Detalle del registro",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
                if (state != null) {
                    Text("${state.patient.name} ${state.patient.surname}", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        if (state == null) {
            item {
                if (panel is NurseState.Loaded) Text("Esta ficha ya no está disponible.")
                else PatientLoadStatus(panel, onRetry)
            }
            return@LazyColumn
        }
        if (record != null) {
            item {
                Card(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    RecordValues(record)
                    HorizontalDivider()
                    Column(Modifier.padding(Dimensions.cardPadding)) {
                        Text("Observaciones", style = MaterialTheme.typography.titleMedium)
                        Text(record.notes?.takeIf { it.isNotBlank() } ?: "Sin observaciones.")
                    }
                }
            }
            item {
                Text("Intercambios", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() })
            }
        }
        val subject = if (record == null) "registros" else "intercambios"
        when {
            state.loading || state.error -> item { ClinicalLoadStatus(subject, state.error, onRetry) }
            record == null && state.records.isEmpty() -> item { EmptyRecords("Este paciente no tiene registros.") }
            record == null -> items(state.records, key = { "record-${it.id}" }) { daily ->
                Card(
                    onClick = { onSelect(daily.id) },
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = Dimensions.cardElevation)
                ) {
                    RecordValues(daily)
                    Text(
                        "Ver detalle e intercambios",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = Dimensions.cardPadding, bottom = Dimensions.cardPadding)
                    )
                }
            }
            state.exchanges.isEmpty() -> item { EmptyRecords("Este registro no tiene intercambios.") }
            else -> items(state.exchanges, key = { "exchange-${it.id}" }) { ExchangeCard(it) }
        }
    }
}

@Composable
private fun RecordValues(record: DailyRecord) {
    val orifice = when (record.orificeStatus) {
        "GOOD" -> "Bien"
        "MEDIUM" -> "Medio"
        "BAD" -> "Mal"
        else -> "Sin dato reconocido"
    }
    val review = if (record.status == "PENDING") "Pendiente de revisión" else "Estado de revisión desconocido"
    Column(
        modifier = Modifier.padding(Dimensions.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
    ) {
        Text(dateTime(record.recordedAtMillis), style = MaterialTheme.typography.titleLarge)
        Text("Peso: ${decimal(record.weightKg)} kg")
        Text("Tensión arterial: ${record.systolic}/${record.diastolic} mmHg")
        Text("Orificio: $orifice")
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painterResource(R.drawable.ic_edit_note), contentDescription = null)
            Text(review, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun ExchangeCard(exchange: Exchange) {
    val appearance = when (exchange.appearance) {
        "CLEAR" -> "Claro"
        "CLOUDY" -> "Turbio"
        "HEMATIC" -> "Hemático"
        else -> "Sin dato reconocido"
    }
    Card(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Text("Toma ${exchange.exchangeNumber}", style = MaterialTheme.typography.titleLarge)
            Text("Inicio: ${dateTime(exchange.startedAtMillis)}")
            Text("Fin: ${dateTime(exchange.endedAtMillis)}")
            Text("Volumen drenado: ${decimal(exchange.drainedVolumeMl)} ml")
            Text("Aspecto: $appearance")
        }
    }
}

@Composable
private fun ClinicalLoadStatus(subject: String, error: Boolean, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (error) {
            Icon(painterResource(R.drawable.ic_warning), null, tint = MaterialTheme.colorScheme.error)
            Text("No se han podido cargar los $subject. Comprueba tu conexión o tus permisos.",
                color = MaterialTheme.colorScheme.error)
            Button(
                onClick = onRetry, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = Dimensions.buttonHeight)
            ) { Text("Reintentar") }
        } else {
            CircularProgressIndicator()
            Text("Cargando $subject…")
        }
    }
}

@Composable
private fun EmptyRecords(message: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
        Icon(painterResource(R.drawable.ic_menu_book), contentDescription = null)
        Text(message)
    }
}
