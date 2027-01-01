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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import com.example.dialinkapp.R
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
internal fun NursePatientList(
    state: NurseState,
    onSearch: (String) -> Unit,
    onReload: () -> Unit,
    reviewMode: Boolean = false,
    onPatient: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (reviewMode) "Revisar registros" else "Mis pacientes",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                if (state is NurseState.Loaded) {
                    IconButton(onClick = onReload, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Actualizar pacientes")
                    }
                }
            }
        }
        when {
            state !is NurseState.Loaded -> item { PatientLoadStatus(state, onReload) }
            state.patients.isEmpty() -> item { PatientMessage("No tienes pacientes asignados.") }
            else -> {
                if (reviewMode) item { Text("Elige un paciente para ver sus constantes e intercambios pendientes.") }
                item { PatientSearch(state.query, onSearch) }
                if (state.matches.isEmpty()) {
                    item { PatientMessage("No hay resultados para esta búsqueda.") }
                } else {
                    item {
                        val count = state.matches.size
                        Text(
                            if (count == 1) "1 paciente" else "$count pacientes · Por apellidos",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    items(state.matches, key = { it.id }) { patient ->
                        PatientRow(patient, reviewMode, onClick = { onPatient(patient.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun PatientSearch(query: String, onSearch: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onSearch,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.textFieldHeight),
        label = { Text("Buscar") },
        placeholder = { Text("Nombre o apellidos") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onSearch("") }, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Borrar búsqueda")
                }
            }
        } else null,
        shape = MaterialTheme.shapes.small,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
    )
}

@Composable
private fun PatientRow(patient: AssignedPatient, reviewMode: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
            .semantics { onClick(label = if (reviewMode) "Ver registros pendientes" else "Abrir ficha", action = null) },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = Dimensions.cardElevation)
    ) {
        Row(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Icon(
                    painterResource(R.drawable.ic_person), contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(Dimensions.spacingSmall)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("${patient.surname}, ${patient.name}", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Ficha ${patient.id}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
internal fun NursePatientDetail(
    state: NurseState,
    patientId: String?,
    onRetry: () -> Unit,
    onPrescription: ((String) -> Unit)? = null,
    onAppointments: ((String) -> Unit)? = null,
    onRecords: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.sectionSpacing)
    ) {
        Text(
            "Ficha del paciente", style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() }
        )
        if (state !is NurseState.Loaded) {
            PatientLoadStatus(state, onRetry)
            return@Column
        }
        // La ruta solo identifica una ficha dentro del listado autorizado.
        val patient = state.patients.find { it.id == patientId }
        if (patient == null) {
            PatientMessage("Esta ficha ya no está disponible.")
            return@Column
        }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(Dimensions.cardPadding),
                verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
                ) {
                    Icon(
                        painterResource(R.drawable.ic_person), contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(Dimensions.iconLarge)
                    )
                    Text("Datos personales", style = MaterialTheme.typography.titleLarge)
                }
                HorizontalDivider()
                PatientField("Nombre", patient.name)
                PatientField("Apellidos", patient.surname)
                PatientField("Identificador de ficha", patient.id)
            }
        }
        Button(
            onClick = { onRecords(patient.id) },
            modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
            shape = MaterialTheme.shapes.medium
        ) {
            Icon(painterResource(R.drawable.ic_monitor_heart), contentDescription = null)
            Text("Ver registros clínicos", modifier = Modifier.padding(start = Dimensions.spacingSmall))
        }
        if (onPrescription != null) {
            OutlinedButton(
                onClick = { onPrescription(patient.id) },
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium
            ) {
                Icon(painterResource(R.drawable.ic_prescriptions), contentDescription = null)
                Text("Pauta de diálisis", modifier = Modifier.padding(start = Dimensions.spacingSmall))
            }
        }
        if (onAppointments != null) {
            OutlinedButton(onClick = { onAppointments(patient.id) },
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium) {
                Icon(painterResource(R.drawable.ic_calendar_month), contentDescription = null)
                Text("Citas", modifier = Modifier.padding(start = Dimensions.spacingSmall))
            }
        }
    }
}

@Composable
private fun PatientField(label: String, value: String) {
    Column(modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun PatientLoadStatus(state: NurseState, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (state == NurseState.Loading) {
            CircularProgressIndicator()
            Text("Cargando pacientes…")
        } else if (state == NurseState.Error) {
            Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
                "No se han podido cargar los pacientes. Comprueba tu conexión o tus permisos.",
                color = MaterialTheme.colorScheme.error
            )
            Button(
                onClick = onRetry, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = Dimensions.buttonHeight)
            ) { Text("Reintentar") }
        }
    }
}

@Composable
private fun PatientMessage(message: String) {
    Row(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
    ) {
        Icon(painterResource(R.drawable.ic_person), contentDescription = null)
        Text(message, style = MaterialTheme.typography.bodyLarge)
    }
}
