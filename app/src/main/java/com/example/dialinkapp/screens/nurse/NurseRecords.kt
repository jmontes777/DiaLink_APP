package com.example.dialinkapp.screens.nurse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.example.dialinkapp.R
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.data.IncidentSource
import com.example.dialinkapp.data.NurseReview
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun dateTime(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy · HH:mm", Locale.forLanguageTag("es-ES")).format(Date(millis))

private fun decimal(value: Double): String =
    if (value.isFinite()) value.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')
    else "Sin dato"

@Composable
internal fun NurseRecords(
    panel: NurseState,
    state: ClinicalState?,
    onSelect: (String) -> Unit,
    onRetry: () -> Unit,
    onReview: (String?) -> Unit,
    onNotes: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onRefer: (String?) -> Unit
) {
    val list = rememberLazyListState()
    val record = state?.selected
    val pending = state?.pendingExchanges != null
    if (record != null && state.dialog != null) {
        val exchange = state.dialog.exchange
        ReviewDialog(
            state.dialog, "${state.patient.name} ${state.patient.surname}",
            dateTime(exchange?.startedAtMillis ?: record.recordedAtMillis), onNotes, onConfirm, onDismiss
        )
    }
    LazyColumn(
        state = if (record == null) list else rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            record != null -> "Detalle del registro"
                            pending -> "Registros pendientes"
                            else -> "Registros clínicos"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f).semantics { heading() }
                    )
                    if (record == null && state != null && !state.loading && !state.error) {
                        IconButton(onClick = onRetry, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Actualizar registros")
                        }
                    }
                }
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
                    Column(
                        Modifier.padding(Dimensions.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
                    ) {
                        Text("Observaciones del paciente", style = MaterialTheme.typography.titleMedium)
                        Text(record.notes?.takeIf { it.isNotBlank() } ?: "Sin observaciones.")
                        ReviewDetails(record.status, record.review, "Validar constantes",
                            enabled = !state.loading && !state.error) { onReview(null) }
                        ReferralAction(state, IncidentSource(record, null), onRefer)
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
            record == null && state.visibleRecords.isEmpty() -> item {
                EmptyRecords(if (pending) "No hay revisiones pendientes." else "Este paciente no tiene registros.")
            }
            record == null -> items(state.visibleRecords, key = { "record-${it.id}" }) { daily ->
                Card(
                    onClick = { onSelect(daily.id) },
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = Dimensions.cardElevation)
                ) {
                    RecordValues(daily, state.pendingExchanges?.get(daily.id))
                    Text(
                        "Ver detalle e intercambios",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = Dimensions.cardPadding, bottom = Dimensions.cardPadding)
                    )
                }
            }
            state.exchanges.isEmpty() -> item { EmptyRecords("Este registro no tiene intercambios.") }
            else -> items(state.exchanges, key = { "exchange-${it.id}" }) { exchange ->
                ExchangeCard(exchange, onReview = { onReview(exchange.id) }) {
                    ReferralAction(state, IncidentSource(record, exchange), onRefer)
                }
            }
        }
    }
}

@Composable
internal fun RecordValues(record: DailyRecord, pendingCount: Int? = null) {
    val orifice = when (record.orificeStatus) {
        "GOOD" -> "Bien"
        "MEDIUM" -> "Medio"
        "BAD" -> "Mal"
        else -> "Sin dato reconocido"
    }
    Column(
        modifier = Modifier.padding(Dimensions.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
    ) {
        Text(dateTime(record.recordedAtMillis), style = MaterialTheme.typography.titleLarge)
        ReviewStatus(record.status, constants = true)
        Text("Peso: ${decimal(record.weightKg)} kg")
        Text("Tensión arterial: ${record.systolic}/${record.diastolic} mmHg")
        Text("Orificio: $orifice")
        if (pendingCount != null && pendingCount > 0) {
            Text(if (pendingCount == 1) "1 intercambio pendiente" else "$pendingCount intercambios pendientes",
                style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
internal fun ExchangeCard(exchange: Exchange, onReview: (() -> Unit)? = null, referral: @Composable () -> Unit = {}) {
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
            ReviewStatus(exchange.status, constants = false)
            Text("Inicio: ${dateTime(exchange.startedAtMillis)}")
            Text("Fin: ${dateTime(exchange.endedAtMillis)}")
            Text("Volumen drenado: ${decimal(exchange.drainedVolumeMl)} ml")
            Text("Aspecto: $appearance")
            ReviewDetails(exchange.status, exchange.review, "Validar intercambio", onReview = onReview)
            referral()
        }
    }
}

@Composable
private fun ReferralAction(state: ClinicalState, source: IncidentSource, onRefer: (String?) -> Unit) {
    if (source.incidentId in state.referredIds) {
        IncidentStatus()
        return
    }
    val label = source.exchange?.let { "Derivar la toma ${it.exchangeNumber}" } ?: "Derivar las constantes"
    OutlinedButton(
        onClick = { onRefer(source.exchange?.id) },
        enabled = !state.loading && !state.error,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
            .semantics { onClick(label = label, action = null) }
    ) { Text("Derivar al nefrólogo") }
}

@Composable
private fun ReviewStatus(status: String, constants: Boolean) {
    val validated = status == "VALIDATED"
    val label = when (status) {
        "PENDING" -> if (constants) "Constantes pendientes" else "Intercambio pendiente"
        "VALIDATED" -> if (constants) "Constantes validadas" else "Intercambio validado"
        else -> "Estado de revisión desconocido"
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (validated) StatusColors.successContainer else StatusColors.pendingContainer,
        contentColor = if (validated) StatusColors.onSuccessContainer else StatusColors.onPendingContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dimensions.spacingSmall, vertical = Dimensions.spacingExtraSmall),
            horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painterResource(if (validated) R.drawable.ic_check_circle else R.drawable.ic_edit_note), null)
            Text(label, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
internal fun ReviewDetails(
    status: String,
    review: NurseReview?,
    action: String = "",
    enabled: Boolean = true,
    onReview: (() -> Unit)? = null
) {
    if (review != null) {
        HorizontalDivider()
        Text("Revisión de enfermería", style = MaterialTheme.typography.titleMedium)
        Text(dateTime(review.reviewedAtMillis), style = MaterialTheme.typography.bodyMedium)
        Text(review.nurseNotes.ifBlank { "Sin observaciones de enfermería." })
    } else if (status == "PENDING" && onReview != null) {
        Button(
            onClick = onReview, enabled = enabled, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
        ) { Text(action) }
    }
}

@Composable
internal fun ClinicalLoadStatus(subject: String, error: Boolean, onRetry: () -> Unit) {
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
