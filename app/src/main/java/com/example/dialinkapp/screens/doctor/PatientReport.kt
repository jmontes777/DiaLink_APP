package com.example.dialinkapp.screens.doctor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.example.dialinkapp.screens.nurse.*
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
internal fun PatientReport(
    state: DoctorReport?,
    onSelect: (String) -> Unit,
    onRetry: () -> Unit,
    onResolve: (() -> Unit)? = null,
    onPrescription: ((String) -> Unit)? = null,
    onSchedule: ((String) -> Unit)? = null
) {
    val incident = state?.incident
    val record = state?.selected
    val list = rememberLazyListState()
    LazyColumn(
        state = if (record == null && incident == null) list else rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item {
            Text(when {
                incident != null -> "Detalle de la incidencia"
                record != null -> "Detalle del registro"
                else -> "Registros clínicos"
            }, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        }
        if (state == null) {
            item { Text("Vuelve al listado y selecciona de nuevo el registro.") }
            return@LazyColumn
        }
        if (state.loading || state.error) {
            item { ClinicalLoadStatus("registros asociados", state.error, onRetry) }
            return@LazyColumn
        }
        item {
            Text("${state.patient.name} ${state.patient.surname} · Ficha ${state.patient.id}",
                style = MaterialTheme.typography.titleLarge)
        }
        if (incident != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                    IncidentStatus(incident.status)
                    Text("Derivada el ${dateTime(incident.createdAtMillis)}")
                    Text("Motivo de la derivación", style = MaterialTheme.typography.titleMedium)
                    Text(incident.reason)
                    incident.resolution?.let { ResolutionDetails(it) }
                    HorizontalDivider()
                    Text("Origen: ${incident.originLabel()}", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        if (record == null) {
            if (state.records.isEmpty()) item { Text("No hay constantes registradas.") }
            items(state.records, key = { it.id }) { daily ->
                Card(onClick = { onSelect(daily.id) }, modifier = Modifier.fillMaxWidth()) {
                    RecordValues(daily)
                    Text("Ver detalle e intercambios", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = Dimensions.cardPadding, bottom = Dimensions.cardPadding))
                }
            }
            return@LazyColumn
        }
        if (incident?.sourceType == "EXCHANGE") {
            item { ExchangeCard(state.exchanges.single()) }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                Text("Constantes", Modifier.padding(Dimensions.cardPadding),
                    style = MaterialTheme.typography.titleMedium)
                RecordValues(record)
                HorizontalDivider()
                Column(Modifier.padding(Dimensions.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                    Text("Observaciones del paciente", style = MaterialTheme.typography.titleMedium)
                    Text(record.notes?.takeIf { it.isNotBlank() } ?: "Sin observaciones.")
                    ReviewDetails(record.status, record.review)
                }
            }
        }
        if (incident?.status == "OPEN" && incident.resolution == null) {
            val action = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
            if (onPrescription != null) item {
                OutlinedButton(onClick = { onPrescription(incident.patient.id) },
                    shape = MaterialTheme.shapes.medium, modifier = action) {
                    Text("Ajustar pauta de diálisis")
                }
            }
            if (onSchedule != null) item {
                OutlinedButton(onClick = { onSchedule(incident.patient.id) },
                    shape = MaterialTheme.shapes.medium, modifier = action) {
                    Text("Programar cita")
                }
            }
            if (onResolve != null) item {
                Button(onClick = onResolve, shape = MaterialTheme.shapes.medium, modifier = action) {
                    Text("Resolver incidencia")
                }
            }
        }
        if (incident == null) {
            item { Text("Intercambios", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
            if (state.exchanges.isEmpty()) item { Text("Este registro no tiene intercambios.") }
            items(state.exchanges, key = { it.id }) { ExchangeCard(it) }
        }
    }
}
