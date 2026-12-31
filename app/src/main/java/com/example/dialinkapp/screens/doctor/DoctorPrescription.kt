package com.example.dialinkapp.screens.doctor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dialinkapp.R
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.data.PrescriptionForm
import com.example.dialinkapp.screens.patient.FormErrorText
import com.example.dialinkapp.screens.patient.FormSectionTitle
import com.example.dialinkapp.screens.patient.recordLabel
import com.example.dialinkapp.ui.theme.Dimensions

private val action = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
private val gap = Arrangement.spacedBy(Dimensions.spacingMedium)

@Composable
internal fun DoctorPrescription(uid: String, patient: AssignedPatient) {
    val model = viewModel<PrescriptionViewModel>(key = "$uid/${patient.id}") {
        PrescriptionViewModel(uid, patient.id)
    }
    val activity = LocalActivity.current
    DisposableEffect(model) {
        onDispose { if (activity?.isChangingConfigurations != true) model.clearSession() }
    }
    val state by model.state.observeAsState(PrescriptionState(loading = true))
    BackHandler(state.page != PrescriptionPage.CURRENT) { model.back() }
    val name = "${patient.name} ${patient.surname} · ${patient.id}"
    key(state.page) {
        if (state.page == PrescriptionPage.HISTORY) {
            PrescriptionHistory(name, state, model::history, model::detail)
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimensions.screenPadding),
                verticalArrangement = gap) {
                val title = when (state.page) {
                    PrescriptionPage.FORM -> if (state.current == null) "Crear pauta" else "Modificar pauta"
                    PrescriptionPage.SUMMARY -> "Resumen de cambios"
                    PrescriptionPage.CONFLICT -> "La pauta ha cambiado"
                    PrescriptionPage.DETAIL -> "Versión publicada"
                    else -> "Pauta de diálisis"
                }
                PrescriptionHeader(title, name)
                when (state.page) {
                    PrescriptionPage.CURRENT -> CurrentPrescription(state, model)
                    PrescriptionPage.FORM -> PrescriptionFields(state, model::edit, model::review)
                    PrescriptionPage.SUMMARY -> {
                        Text("Al confirmar, la nueva pauta entrará en vigor de inmediato.")
                        Treatment(checkNotNull(state.request).treatment, state.current?.treatment)
                        state.error?.let { FormErrorText(it) }
                        if (state.loading) Progress("Comprobando la publicación…")
                        Button(model::confirm, action, enabled = !state.loading, shape = MaterialTheme.shapes.medium) {
                            Text(if (state.error == null) "Confirmar publicación" else "Reintentar")
                        }
                        OutlinedButton(model::back, action, enabled = !state.loading, shape = MaterialTheme.shapes.medium) {
                            Text("Volver al formulario")
                        }
                    }
                    PrescriptionPage.CONFLICT -> {
                        FormErrorText("Se publicó otra versión. Tu borrador se conserva. Revisa la nueva pauta vigente antes de continuar.")
                        VersionDetail(checkNotNull(state.current))
                        Button(model::back, action, shape = MaterialTheme.shapes.medium) { Text("Revisar mi borrador") }
                        OutlinedButton(model::refresh, action, shape = MaterialTheme.shapes.medium) { Text("Descartar borrador") }
                    }
                    PrescriptionPage.DETAIL -> VersionDetail(checkNotNull(state.selected))
                    PrescriptionPage.HISTORY -> Unit
                }
            }
        }
    }
}

@Composable
private fun PrescriptionHeader(title: String, name: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
    Text(name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Progress(message: String) {
    LinearProgressIndicator(Modifier.fillMaxWidth())
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun CurrentPrescription(state: PrescriptionState, model: PrescriptionViewModel) {
    when {
        state.loading -> Progress("Consultando la pauta…")
        state.error != null -> {
            FormErrorText(state.error)
            Button(model::refresh, action, shape = MaterialTheme.shapes.medium) { Text("Reintentar") }
        }
        else -> {
            state.notice?.let {
                Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                    Icon(painterResource(R.drawable.ic_check_circle), null)
                    Text(it)
                }
            }
            if (state.current == null) Text("Este paciente aún no tiene una pauta.")
            else VersionDetail(state.current)
            Button(model::startForm, action, shape = MaterialTheme.shapes.medium) {
                Text(if (state.current == null) "Crear pauta" else "Modificar pauta")
            }
            if (state.current != null) {
                OutlinedButton(model::history, action, shape = MaterialTheme.shapes.medium) {
                    Icon(painterResource(R.drawable.ic_history), null)
                    Spacer(Modifier.width(Dimensions.spacingSmall))
                    Text("Historial de pautas")
                }
            }
            TextButton(model::refresh, action) { Text("Actualizar") }
        }
    }
}

@Composable
private fun VersionMetadata(version: Prescription) {
    Text("Vigente desde el ${recordLabel(version.effectiveAtMillis)} (Madrid)")
    Text("Autor · ${version.createdBy}", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun VersionDetail(version: Prescription) {
    VersionMetadata(version)
    Treatment(version.treatment)
}

@Composable
private fun PrescriptionHistory(
    name: String, state: PrescriptionState, retry: () -> Unit, detail: (Prescription) -> Unit
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = gap) {
        item { PrescriptionHeader("Historial de pautas", name) }
        when {
            state.loading -> item { Progress("Consultando versiones…") }
            state.error != null -> item {
                FormErrorText(state.error)
                Button(retry, action, shape = MaterialTheme.shapes.medium) { Text("Reintentar") }
            }
            state.history.isEmpty() -> item { Text("No hay versiones publicadas.") }
            else -> itemsIndexed(state.history, key = { _, version -> version.versionId }) { index, version ->
                Card(shape = MaterialTheme.shapes.large) {
                    Column(Modifier.fillMaxWidth().padding(Dimensions.cardPadding), verticalArrangement = gap) {
                        FormSectionTitle("Versión ${state.history.size - index}")
                        VersionMetadata(version)
                        OutlinedButton({ detail(version) }, action, shape = MaterialTheme.shapes.medium) {
                            Text("Ver versión ${state.history.size - index}")
                        }
                    }
                }
            }
        }
    }
}

private const val EXCHANGES = "Intercambios diarios"
private const val VOLUME = "Volumen de infusión por intercambio (mL)"
private const val SOLUTION = "Tipo de solución"
private const val DWELL = "Tiempo de permanencia (horas)"
private const val CARE = "Cuidados del catéter"
private const val DIET = "Indicaciones dietéticas"
private const val ACTIVITY = "Actividad física"

@Composable
private fun Treatment(form: PrescriptionForm, previous: PrescriptionForm? = null) {
    Card(shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(Dimensions.cardPadding), verticalArrangement = gap) {
            FormSectionTitle(if (previous == null) "Indicaciones" else "Cambios en la pauta")
            Value(EXCHANGES, form.exchangesPerDay, previous?.exchangesPerDay)
            Value(VOLUME, form.infusionVolumeMl, previous?.infusionVolumeMl)
            Value(SOLUTION, form.solutionType, previous?.solutionType)
            Value(DWELL, form.dwellHours, previous?.dwellHours)
            Value(CARE, form.catheterCare, previous?.catheterCare)
            Value(DIET, form.diet, previous?.diet)
            Value(ACTIVITY, form.physicalActivity, previous?.physicalActivity)
        }
    }
}

@Composable
private fun Value(label: String, value: String, old: String?) {
    if (value == old || (old == null && value.isBlank())) return
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        if (old == null) Text(value)
        else {
            Text("Antes · ${old.ifBlank { "Sin indicar" }}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Ahora · ${value.ifBlank { "Se elimina" }}", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun PrescriptionFields(
    state: PrescriptionState, edit: (PrescriptionForm) -> Unit, review: () -> Unit
) {
    val form = state.form
    val errors = state.errors
    FormSectionTitle("Datos obligatorios")
    Field(EXCHANGES, form.exchangesPerDay, errors["exchangesPerDay"], KeyboardType.Number) {
        edit(form.copy(exchangesPerDay = it))
    }
    Field(VOLUME, form.infusionVolumeMl, errors["infusionVolumeMl"], KeyboardType.Decimal) {
        edit(form.copy(infusionVolumeMl = it))
    }
    Field(SOLUTION, form.solutionType, errors["solutionType"]) { edit(form.copy(solutionType = it)) }
    Field(DWELL, form.dwellHours, errors["dwellHours"], KeyboardType.Decimal) { edit(form.copy(dwellHours = it)) }
    FormSectionTitle("Indicaciones opcionales")
    Field(CARE, form.catheterCare) { edit(form.copy(catheterCare = it)) }
    Field(DIET, form.diet) { edit(form.copy(diet = it)) }
    Field(ACTIVITY, form.physicalActivity) { edit(form.copy(physicalActivity = it)) }
    if (errors.isNotEmpty()) FormErrorText("Corrige los campos indicados antes de continuar.")
    state.error?.let { FormErrorText(it) }
    Button(review, action, shape = MaterialTheme.shapes.medium) { Text("Revisar cambios") }
}

// La etiqueta exterior admite varias líneas incluso con letra al 200 %.
@Composable
private fun Field(
    label: String, value: String, error: String? = null,
    keyboard: KeyboardType = KeyboardType.Text, edit: (String) -> Unit
) {
    val numeric = keyboard != KeyboardType.Text
    Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingExtraSmall)) {
        Text(label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value, edit,
            Modifier.fillMaxWidth().heightIn(min = Dimensions.textFieldHeight)
                .semantics { contentDescription = label },
            isError = error != null, singleLine = numeric, shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard,
                imeAction = if (numeric) ImeAction.Next else ImeAction.Default))
        error?.let { FormErrorText(it) }
    }
}
