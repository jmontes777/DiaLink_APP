package com.example.dialinkapp.screens.doctor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import com.example.dialinkapp.data.Incident
import com.example.dialinkapp.data.MAX_INCIDENT_REASON
import com.example.dialinkapp.data.validIncidentReason
import com.example.dialinkapp.screens.nurse.ClinicalMessage
import com.example.dialinkapp.screens.nurse.originLabel
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
internal fun ResolutionDialog(
    state: ResolutionDialogState,
    incident: Incident,
    onNotes: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val step = state.step
    val done = step == ResolutionStep.SAVED || step == ResolutionStep.ALREADY_RESOLVED
    val valid = validIncidentReason(state.notes)
    Dialog(onDismissRequest = onDismiss) {
        val focus = LocalFocusManager.current
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Dimensions.cardPadding),
                verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
            ) {
                Text("Resolución", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text("${incident.patient.name} ${incident.patient.surname}\n${incident.originLabel()}")
                when (step) {
                    ResolutionStep.EDITING -> OutlinedTextField(
                        value = state.notes, onValueChange = onNotes,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.textFieldHeight),
                        label = { Text("Observación") }, shape = MaterialTheme.shapes.small,
                        minLines = 3, maxLines = 6, isError = state.notes.isNotEmpty() && !valid,
                        supportingText = {
                            Text(when {
                                state.notes.length > MAX_INCIDENT_REASON -> "Máximo $MAX_INCIDENT_REASON caracteres."
                                state.notes.isNotEmpty() && !valid -> "Escribe una observación."
                                else -> "Obligatoria · ${state.notes.length}/$MAX_INCIDENT_REASON"
                            })
                        }
                    )
                    ResolutionStep.CONFIRMING -> {
                        Text(state.notes)
                        Text("¿Confirmas la resolución? Después no podrás modificarla.")
                    }
                    ResolutionStep.SAVING -> {
                        CircularProgressIndicator(modifier = Modifier.size(Dimensions.iconMedium))
                        Text("Guardando resolución…")
                    }
                    ResolutionStep.ERROR -> {
                        ClinicalMessage("No se pudo confirmar la resolución. Comprueba tu conexión o tus permisos.", error = true)
                        Text(state.notes)
                    }
                    ResolutionStep.SAVED -> ClinicalMessage("Resolución guardada.")
                    ResolutionStep.ALREADY_RESOLVED -> ClinicalMessage("La incidencia ya estaba resuelta. Se conserva la resolución anterior.")
                }
                if (step != ResolutionStep.SAVING) {
                    Button(
                        onClick = {
                            focus.clearFocus()
                            if (done) onDismiss() else onConfirm()
                        },
                        enabled = done || valid, shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
                    ) {
                        Text(when (step) {
                            ResolutionStep.EDITING -> "Continuar"
                            ResolutionStep.CONFIRMING -> "Confirmar resolución"
                            ResolutionStep.ERROR -> "Reintentar"
                            else -> "Aceptar"
                        })
                    }
                    if (!done) {
                        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.minTouchTarget)) {
                            Text(if (step == ResolutionStep.EDITING) "Cancelar" else "Volver a editar")
                        }
                    }
                }
            }
        }
    }
}
