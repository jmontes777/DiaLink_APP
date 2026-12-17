package com.example.dialinkapp.screens.nurse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import com.example.dialinkapp.data.MAX_NURSE_NOTES
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
internal fun ReviewDialog(
    state: ReviewDialogState,
    patient: String,
    date: String,
    onNotes: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val saving = state.step == ReviewStep.SAVING
    val done = state.step == ReviewStep.SAVED || state.step == ReviewStep.ALREADY_REVIEWED
    val tooLong = state.notes.length > MAX_NURSE_NOTES
    Dialog(onDismissRequest = onDismiss) {
        val focus = LocalFocusManager.current
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Dimensions.spacingLarge),
                verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
            ) {
                Text(
                    if (state.exchange == null) "Revisar constantes" else "Revisar toma ${state.exchange.exchangeNumber}",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
                Text("$patient\n$date", style = MaterialTheme.typography.titleMedium)
                if (done) {
                    ClinicalMessage(
                        if (state.step == ReviewStep.SAVED) "Revisión guardada."
                        else "Este registro ya se había validado. Se conserva la revisión anterior."
                    )
                } else {
                    Text("Al confirmar quedará constancia de tu revisión. No podrás modificarla después.",
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = state.notes, onValueChange = onNotes, readOnly = saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.textFieldHeight),
                        label = { Text("Observaciones de enfermería") },
                        shape = MaterialTheme.shapes.small,
                        minLines = 3, maxLines = 6, isError = tooLong,
                        supportingText = {
                            Text(if (tooLong) "Máximo $MAX_NURSE_NOTES caracteres."
                                else "Opcional · ${state.notes.length}/$MAX_NURSE_NOTES")
                        }
                    )
                    if (state.step == ReviewStep.ERROR) {
                        ClinicalMessage("No se pudo confirmar la revisión. Comprueba tu conexión o tus permisos.", error = true)
                    }
                }
                Button(
                    onClick = {
                        focus.clearFocus()
                        if (done) onDismiss() else onConfirm()
                    },
                    enabled = !saving && !tooLong, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
                ) {
                    if (saving) CircularProgressIndicator(modifier = Modifier.size(Dimensions.iconMedium))
                    Text(when {
                        done -> "Aceptar"
                        saving -> "Guardando…"
                        state.step == ReviewStep.ERROR -> "Reintentar"
                        else -> "Confirmar validación"
                    })
                }
                if (!done) {
                    TextButton(
                        onClick = onDismiss, enabled = !saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.minTouchTarget)
                    ) { Text("Cancelar") }
                }
            }
        }
    }
}

@Composable
internal fun ClinicalMessage(message: String, error: Boolean = false) {
    val color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
    ) {
        Icon(painterResource(if (error) R.drawable.ic_warning else R.drawable.ic_check_circle), null, tint = color)
        Text(message, color = color)
    }
}
