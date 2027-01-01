package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.livedata.observeAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.R
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors

internal data class PrescriptionInfo(
    val effectiveDate: String,
    val dialysis: List<String>,
    val catheterCare: List<String>,
    val dietAndActivity: List<String>
)

internal fun effectiveDateLabel(version: Prescription) =
    "Vigente desde el ${recordLabel(version.effectiveAtMillis)} (Madrid)"

private fun Prescription.toInfo() = with(treatment) {
    PrescriptionInfo(
        effectiveDateLabel(this@toInfo),
        listOf(
            "Intercambios diarios: $exchangesPerDay",
            "Volumen de infusión por intercambio: $infusionVolumeMl mL",
            "Tipo de solución: $solutionType",
            "Tiempo de permanencia: $dwellHours h"
        ),
        listOf(catheterCare).filter { it.isNotBlank() },
        buildList {
            if (diet.isNotBlank()) add("Dieta: $diet")
            if (physicalActivity.isNotBlank()) add("Actividad física: $physicalActivity")
        }
    )
}

@Composable
internal fun PrescriptionScreen(onBack: () -> Unit, content: @Composable (Modifier) -> Unit) {
    Scaffold(
        topBar = { PatientSubScreenTopBar(title = "Ver prescripción", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding -> content(Modifier.padding(padding)) }
}

@Composable
internal fun currentPrescriptionModel(uid: String, patient: AssignedPatient? = null): CurrentPrescriptionViewModel {
    val model = viewModel<CurrentPrescriptionViewModel>(key = "$uid/${patient?.id}") {
        CurrentPrescriptionViewModel(uid, patient?.id)
    }
    DisposableEffect(model) {
        model.load()
        onDispose { model.clearSession() }
    }
    return model
}

@Composable
internal fun CurrentPrescription(
    uid: String,
    modifier: Modifier = Modifier,
    patient: AssignedPatient? = null,
    notifications: NotificationsViewModel? = null,
    onOpenAssistant: (() -> Unit)? = null
) {
    val model = currentPrescriptionModel(uid, patient)
    val state = model.state.observeAsState(CurrentPrescriptionState.Loading).value
    val opened = notifications?.opened?.observeAsState()?.value
    val current = (state as? CurrentPrescriptionState.Loaded)?.prescription
    LaunchedEffect(state, notifications) {
        if (opened != null) notifications.prescriptionLoaded(state)
    }
    PrescriptionContent(
        prescription = current?.toInfo(),
        replaced = opened != null && current != null && opened.notice.sourceId != current.versionId,
        onRetryRead = if (opened?.failed == true) {
            { notifications.prescriptionLoaded(state) }
        } else null,
        onOpenAssistant = onOpenAssistant,
        modifier = modifier,
        patientName = patient?.let { "${it.name} ${it.surname} · ${it.id}" },
        loading = state == CurrentPrescriptionState.Loading,
        error = state == CurrentPrescriptionState.Error,
        onReload = model::load
    )
}

@Composable
internal fun PrescriptionContent(
    prescription: PrescriptionInfo?,
    onOpenAssistant: (() -> Unit)?,
    modifier: Modifier = Modifier,
    patientName: String? = null,
    loading: Boolean = false,
    error: Boolean = false,
    replaced: Boolean = false,
    onRetryRead: (() -> Unit)? = null,
    onReload: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        if (patientName != null) FormSectionTitle(patientName)
        if (loading) {
            CircularProgressIndicator()
            Text("Consultando la pauta…")
        } else if (error) {
            FormErrorText("No se ha podido consultar la pauta. Comprueba la conexión o el acceso.")
        } else if (prescription == null) {
            if (patientName == null) NoPrescriptionMessage()
            else Text("Este paciente no tiene una pauta vigente.")
        } else {
            if (replaced) Text("Hay una pauta posterior a la de este aviso. Estás viendo la vigente.")
            if (onRetryRead != null) {
                FormErrorText("No se ha podido marcar el aviso como leído.")
                OutlinedButton(onClick = onRetryRead,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
                ) { Text("Reintentar marcado") }
            }
            Text(prescription.effectiveDate, style = MaterialTheme.typography.bodyLarge)
            // Cabeceras en contenedores del tema con texto blanco: contraste aproximado de 5,2:1
            PrescriptionSection(
                title = "Pauta de diálisis",
                lines = prescription.dialysis,
                headerColor = MaterialTheme.colorScheme.tertiaryContainer,
                headerContentColor = MaterialTheme.colorScheme.onTertiaryContainer
            )
            if (prescription.catheterCare.isNotEmpty()) PrescriptionSection(
                title = "Cuidado del catéter",
                lines = prescription.catheterCare,
                headerColor = MaterialTheme.colorScheme.primaryContainer,
                headerContentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
            if (prescription.dietAndActivity.isNotEmpty()) PrescriptionSection(
                title = "Dieta y actividad",
                lines = prescription.dietAndActivity,
                headerColor = MaterialTheme.colorScheme.secondaryContainer,
                headerContentColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }

        if (!loading) {
            OutlinedButton(
                onClick = onReload,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
            ) { Text(if (error) "Reintentar" else "Actualizar") }
        }
        if (onOpenAssistant != null) Button(
            onClick = onOpenAssistant,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Dimensions.buttonHeight),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary
            )
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_chat_info),
                contentDescription = null,
                modifier = Modifier.size(Dimensions.iconMedium)
            )
            Spacer(modifier = Modifier.width(Dimensions.spacingSmall))
            Text(text = "Abrir asistente automático", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun NoPrescriptionMessage() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = StatusColors.pendingContainer,
        contentColor = StatusColors.onPendingContainer
    ) {
        Row(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_prescriptions),
                contentDescription = null,
                modifier = Modifier.size(Dimensions.iconLarge)
            )
            Spacer(modifier = Modifier.width(Dimensions.spacingMedium))
            Text(
                text = "Tu prescripción todavía no está disponible en la aplicación. " +
                    "Sigue la pauta que te ha entregado tu equipo sanitario.",
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

@Composable
private fun PrescriptionSection(
    title: String,
    lines: List<String>,
    headerColor: Color,
    headerContentColor: Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = Dimensions.cardElevation)
    ) {
        Surface(color = headerColor, contentColor = headerContentColor) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimensions.cardPadding, vertical = Dimensions.spacingSmall)
                    .semantics { heading() }
            )
        }
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            lines.forEach { line ->
                Text(text = line, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Preview(name = "Prescripción (datos ficticios)", showBackground = true, widthDp = 360, heightDp = 900)
@Composable
private fun PrescriptionPreview() {
    AppTheme {
        // Datos ficticios tomados del prototipo, solo para la vista previa
        PrescriptionContent(
            prescription = PrescriptionInfo(
                effectiveDate = "Vigente desde el 01/01/2026 10:00 (Madrid)",
                dialysis = listOf("3 intercambios diarios", "Volumen de infusión: 2000 mL", "Permanencia: 4 horas"),
                catheterCare = listOf("Lavar con agua y jabón neutro", "Proteger el orificio con apósito seco"),
                dietAndActivity = listOf("Paseo diario de 30–45 minutos")
            ),
            onOpenAssistant = {}, onReload = {}
        )
    }
}

@Preview(name = "Prescripción sin datos", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun PrescriptionEmptyPreview() {
    AppTheme {
        PrescriptionContent(prescription = null, onOpenAssistant = {}, onReload = {})
    }
}
