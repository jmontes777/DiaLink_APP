package com.example.dialinkapp.screens.appointments

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import com.example.dialinkapp.data.*
import com.example.dialinkapp.screens.patient.ExchangeDateTime
import com.example.dialinkapp.screens.patient.FormAction
import com.example.dialinkapp.screens.patient.FormErrorText
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
internal fun AppointmentFields(
    patient: String,
    state: AppointmentEditorState,
    onChange: (AppointmentForm) -> Unit,
    onReview: () -> Unit
) {
    val form = state.form
    val errors = state.errors
    AppointmentPage {
        AppointmentHeading(if (state.original == null) "Programar cita" else "Modificar cita", patient)
        Text("Fecha y hora de Madrid")
        ExchangeDateTime("la cita", form.day, form.minutes, true,
            { onChange(form.copy(day = it, occurrence = null)) },
            { onChange(form.copy(minutes = it, occurrence = null)) })
        val times = form.times()
        if (times.size > 1) {
            Text("Esta hora se repite en Madrid. Elige cuándo será la cita.")
            times.forEachIndexed { index, instant ->
                val selected = form.occurrence == instant
                val label = if (index == 0) "Primera vez" else "Segunda vez"
                FormAction("$label · ${offsetLabel(instant)}" + if (selected) " · Seleccionada" else "") {
                    onChange(form.copy(occurrence = instant))
                }
            }
        }
        errors.time?.let { FormErrorText(it) }
        AppointmentMessage("El paciente y los profesionales autorizados podrán ver todos los textos de la cita.")
        AppointmentText("Motivo", form.reason, 200, errors.reason) { onChange(form.copy(reason = it)) }
        AppointmentText("Lugar", form.location, 200, errors.location) { onChange(form.copy(location = it)) }
        AppointmentText("Observaciones (opcionales)", form.notes, 1000, errors.notes) {
            onChange(form.copy(notes = it))
        }
        errors.general?.let { FormErrorText(it) }
        if (errors != AppointmentErrors()) {
            Text("Revisa los campos indicados.", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error)
        }
        AppointmentButton("Continuar", onReview)
    }
}

@Composable
private fun AppointmentText(label: String, value: String, limit: Int, error: String?, change: (String) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value, change, isError = error != null, shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.textFieldHeight)
                .semantics { contentDescription = label },
            supportingText = { Text("${value.trim().length} de $limit caracteres") })
        error?.let { FormErrorText(it) }
    }
}

@Composable
internal fun AppointmentReview(
    patient: String,
    state: AppointmentEditorState,
    onConfirm: () -> Unit,
    onBack: () -> Unit
) {
    val label = when (state.action) {
        AppointmentAction.CREATE -> "Confirmar cita"
        AppointmentAction.UPDATE -> "Confirmar cambios"
        AppointmentAction.CANCEL -> "Confirmar cancelación"
        AppointmentAction.COMPLETE -> "Confirmar realización"
    }
    AppointmentPage {
        AppointmentHeading(label, patient)
        when (state.action) {
            AppointmentAction.CANCEL -> Text("La cita quedará cancelada. No podrás reabrirla.")
            AppointmentAction.COMPLETE -> Text("Confirma que la cita se ha realizado. No podrás reabrirla.")
            else -> Text("Revisa los datos antes de guardar.")
        }
        AppointmentSummary(state.form.draft() ?: checkNotNull(state.original).details)
        AppointmentButton(label, onConfirm)
        FormAction("Volver sin confirmar", onClick = onBack)
    }
}
