package com.example.dialinkapp.screens.appointments

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import com.example.dialinkapp.data.*
import com.example.dialinkapp.screens.patient.FormAction
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors

@Composable
internal fun AppointmentPage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium), content = content)
}

@Composable
internal fun AppointmentHeading(title: String, patient: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(patient, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun AppointmentMessage(text: String, success: Boolean = false) {
    Surface(color = if (success) StatusColors.successContainer else StatusColors.infoContainer,
        contentColor = if (success) StatusColors.onSuccessContainer else StatusColors.onInfoContainer,
        shape = MaterialTheme.shapes.medium) {
        Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(Dimensions.spacingMedium))
    }
}

@Composable
internal fun AppointmentProgress(load: AppointmentLoad, onRetry: () -> Unit) {
    when (load) {
        AppointmentLoad.LOADING -> Text("Consultando citas…")
        AppointmentLoad.ERROR -> {
            Text("No se pudieron consultar las citas.", color = MaterialTheme.colorScheme.error)
            FormAction("Reintentar", onClick = onRetry)
        }
        AppointmentLoad.DENIED -> Text("Ya no tienes acceso a las citas de esta ficha.",
            color = MaterialTheme.colorScheme.error)
        AppointmentLoad.READY -> Text("No se encontró la cita.")
    }
}

// patient es null cuando el propio paciente consulta sus citas.
@Composable
internal fun AppointmentList(
    patient: String?,
    state: AppointmentsState,
    onFilter: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    onCreate: (() -> Unit)? = null
) {
    val now = System.currentTimeMillis()
    val rows = state.visible(now)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)) {
        if (patient != null && state.load != AppointmentLoad.DENIED) item { AppointmentHeading("Citas", patient) }
        if (state.load != AppointmentLoad.READY) {
            item { Column { AppointmentProgress(state.load, onRefresh) } }
            return@LazyColumn
        }
        if (onCreate != null) item { AppointmentButton("Programar cita", onCreate) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                FormAction("Actualizar", onClick = onRefresh)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall),
                    verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall),
                    maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.15f) 1 else 2) {
                    for (history in listOf(false, true)) {
                        val active = history == state.history
                        val label = if (history) "Historial" else "Próximas"
                        FilledTonalButton(onClick = { onFilter(history) },
                            modifier = Modifier.weight(1f).heightIn(min = Dimensions.buttonHeight)
                                .semantics { selected = active },
                            shape = MaterialTheme.shapes.medium,
                            colors = if (active) ButtonDefaults.filledTonalButtonColors()
                                else ButtonDefaults.outlinedButtonColors()) { Text(label) }
                    }
                }
            }
        }
        if (rows.isEmpty()) item {
            Text(if (state.history) "No hay citas en el historial." else "No hay próximas citas.")
        }
        items(rows, key = { it.appointmentId }) { appointment ->
            Card(onClick = { onOpen(appointment.appointmentId) }, modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(Dimensions.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                    AppointmentSummary(appointment.details, appointment.status, now, full = false,
                        ownAppointment = patient == null)
                    Text("Ver detalle", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
internal fun AppointmentButton(label: String, action: () -> Unit) {
    Button(onClick = action, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)) { Text(label) }
}

@Composable
internal fun AppointmentSummary(
    details: AppointmentDraft,
    status: AppointmentStatus? = null,
    now: Long = System.currentTimeMillis(),
    full: Boolean = true,
    ownAppointment: Boolean = false
) {
    Text(appointmentTime(details.scheduledAtMillis), style = MaterialTheme.typography.titleLarge)
    // Al paciente solo se le muestra el desfase en la hora que se repite en octubre.
    val zone = if (ownAppointment && details.toForm().times().size == 1) "Hora de Madrid"
        else "Madrid · ${offsetLabel(details.scheduledAtMillis)}"
    Text(zone, style = MaterialTheme.typography.bodyMedium)
    if (status != null) {
        val label = when (status) {
            AppointmentStatus.SCHEDULED -> if (details.scheduledAtMillis < now)
                "Pendiente de confirmar realización" else "Programada"
            AppointmentStatus.COMPLETED -> "Realizada"
            AppointmentStatus.CANCELLED -> "Cancelada"
        }
        AppointmentMessage(label, status == AppointmentStatus.COMPLETED)
    }
    Text("Lugar", style = MaterialTheme.typography.titleMedium)
    Text(details.location)
    if (full) {
        Text("Motivo", style = MaterialTheme.typography.titleMedium)
        Text(details.reason)
        if (details.notes.isNotBlank()) {
            Text("Observaciones", style = MaterialTheme.typography.titleMedium)
            Text(details.notes)
        }
    }
}

@Composable
internal fun AppointmentDetail(
    patient: String?,
    appointment: Appointment,
    onRefresh: () -> Unit,
    message: String? = null,
    actions: @Composable () -> Unit = {}
) {
    AppointmentPage {
        if (patient != null) AppointmentHeading("Detalle de la cita", patient)
        if (message != null) AppointmentMessage(message, success = true)
        OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(Dimensions.cardPadding),
                verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                AppointmentSummary(appointment.details, appointment.status, ownAppointment = patient == null)
            }
        }
        actions()
        FormAction("Actualizar", onClick = onRefresh)
    }
}
