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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import com.example.dialinkapp.R
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.MAX_INCIDENT_REASON
import com.example.dialinkapp.data.validIncidentReason
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors

@Composable
internal fun NurseIncidents(state: IncidentState, onReload: () -> Unit) {
    IncidentList(state, onReload)
}

@Composable
internal fun IncidentList(state: IncidentState, onReload: () -> Unit, onDetail: ((String) -> Unit)? = null) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Incidencias", style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f).semantics { heading() })
                if (!state.loading && !state.error) {
                    IconButton(onClick = onReload, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Actualizar incidencias")
                    }
                }
            }
        }
        when {
            state.loading -> item { IncidentProgress("Cargando incidencias…") }
            state.error -> item {
                ClinicalMessage("No se pudieron cargar las incidencias. Comprueba tu conexión o tus permisos.", error = true)
                Button(onClick = onReload, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)) { Text("Reintentar") }
            }
            state.incidents.isEmpty() -> item { Text("No hay incidencias de tus pacientes asignados.") }
            else -> {
                item { Text("Derivaciones a nefrología de tus pacientes asignados.") }
                items(state.incidents, key = { it.id }) { incident ->
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        elevation = CardDefaults.cardElevation(defaultElevation = Dimensions.cardElevation)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(Dimensions.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
                        ) {
                            Text("${incident.patient.name} ${incident.patient.surname}",
                                style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                            IncidentStatus(incident.status)
                            Text("Derivada el ${dateTime(incident.createdAtMillis)}", style = MaterialTheme.typography.bodyMedium)
                            val origin = if (incident.sourceType == "DAILY_RECORD") "Constantes" else "Intercambio"
                            Text("$origin · ${incident.sourceId}", style = MaterialTheme.typography.titleMedium)
                            Text(incident.reason)
                            if (onDetail != null) {
                                Button(
                                    onClick = { onDetail(incident.id) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
                                ) { Text("Ver incidencia y registro") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun IncidentStatus(status: String = "OPEN") {
    Surface(shape = MaterialTheme.shapes.small, color = StatusColors.infoContainer,
        contentColor = StatusColors.onInfoContainer) {
        Row(
            modifier = Modifier.padding(Dimensions.spacingSmall),
            horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painterResource(R.drawable.ic_medical_services), contentDescription = null)
            Text(if (status == "OPEN") "Incidencia abierta" else "Estado desconocido",
                style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun IncidentProgress(text: String) {
    Row(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
    ) {
        CircularProgressIndicator(modifier = Modifier.size(Dimensions.iconMedium))
        Text(text)
    }
}

@Composable
internal fun ReferralDialog(
    state: ReferralState,
    patient: AssignedPatient,
    onReason: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val step = state.step
    val done = step == ReferralStep.SENT || step == ReferralStep.ALREADY_SENT
    val retry = step == ReferralStep.ERROR || state.nephrologistId == null
    val exchange = state.source.exchange
    val source = if (exchange == null) "Constantes" else "Toma ${exchange.exchangeNumber}"
    val date = dateTime(exchange?.startedAtMillis ?: state.source.record.recordedAtMillis)
    Dialog(onDismissRequest = onDismiss) {
        val focus = LocalFocusManager.current
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Dimensions.spacingLarge),
                verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
            ) {
                Text("Derivación a nefrología", style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() })
                Text("${patient.name} ${patient.surname}\n$source · $date", style = MaterialTheme.typography.titleMedium)
                when (step) {
                    ReferralStep.LOADING -> IncidentProgress("Comprobando la asignación…")
                    ReferralStep.SAVING -> IncidentProgress("Guardando incidencia…")
                    ReferralStep.SENT -> ClinicalMessage("Incidencia guardada para el nefrólogo asignado.")
                    ReferralStep.ALREADY_SENT -> ClinicalMessage("Ya existe una incidencia para este registro.")
                    else -> {
                        if (state.nephrologistId != null) {
                            Text("Nefrólogo asignado\n${state.nephrologistId}", style = MaterialTheme.typography.bodyMedium)
                            ReasonField(state.reason, onReason, readOnly = step == ReferralStep.ERROR)
                        }
                        if (step == ReferralStep.ERROR) {
                            ClinicalMessage("No se pudo confirmar la derivación. Reintenta para comprobar la conexión y la asignación.", error = true)
                        } else if (state.nephrologistId == null) {
                            ClinicalMessage("La ficha no tiene un nefrólogo asignado.", error = true)
                        }
                    }
                }
                if (step != ReferralStep.SAVING && step != ReferralStep.LOADING) {
                    Button(
                        onClick = {
                            focus.clearFocus()
                            if (done) onDismiss() else onConfirm()
                        },
                        enabled = done || retry || validIncidentReason(state.reason),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
                    ) {
                        Text(when {
                            done -> "Aceptar"
                            retry -> "Reintentar"
                            else -> "Confirmar derivación"
                        })
                    }
                }
                if (!done && step != ReferralStep.SAVING) {
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.minTouchTarget)) {
                        Text("Cancelar")
                    }
                }
            }
        }
    }
}

@Composable
private fun ReasonField(reason: String, onReason: (String) -> Unit, readOnly: Boolean) {
    val invalid = reason.isNotEmpty() && !validIncidentReason(reason)
    OutlinedTextField(
        value = reason, onValueChange = onReason, readOnly = readOnly,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.textFieldHeight),
        label = { Text("Motivo de la derivación") },
        shape = MaterialTheme.shapes.small,
        minLines = 3, maxLines = 6, isError = invalid,
        supportingText = {
            Text(when {
                reason.length > MAX_INCIDENT_REASON -> "Máximo $MAX_INCIDENT_REASON caracteres."
                invalid -> "Escribe un motivo."
                else -> "Obligatorio · ${reason.length}/$MAX_INCIDENT_REASON"
            })
        }
    )
}
