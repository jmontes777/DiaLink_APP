package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.dialinkapp.R
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors

@Composable
fun RecordVitalSignsScreen(
    navController: NavHostController,
    viewModel: RecordVitalSignsViewModel = viewModel()
) {
    val errors by viewModel.errors.observeAsState(VitalSignsErrors())
    val saveState by viewModel.saveState.observeAsState(SaveState.Idle)

    // Solo se avanza tras la confirmación y mientras siga abierto este formulario.
    LaunchedEffect(saveState) {
        val saved = saveState as? SaveState.Saved ?: return@LaunchedEffect
        if (navController.currentDestination?.route == "RecordVitalSigns") {
            navController.navigate("RecordLiquid?dailyRecordId=${saved.id}") {
                popUpTo(PATIENT_HOME_ROUTE)
                launchSingleTop = true
            }
        }
    }

    Scaffold(
        topBar = {
            PatientSubScreenTopBar(
                title = "Registro de constantes",
                onBack = { navController.popBackStack(PATIENT_HOME_ROUTE, inclusive = false) }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        RecordVitalSignsContent(
            errors = errors,
            saveState = saveState,
            onEdit = viewModel::onFormEdited,
            onSave = viewModel::save,
            modifier = Modifier
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding()
        )
    }
}

@Composable
fun RecordVitalSignsContent(
    errors: VitalSignsErrors,
    saveState: SaveState,
    onEdit: () -> Unit,
    onSave: (String, String, String, OrificeStatus?, String, Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    // rememberSaveable conserva lo escrito al girar la pantalla
    var day by rememberSaveable { mutableStateOf<Long?>(null) }
    var minutes by rememberSaveable { mutableStateOf<Int?>(null) }
    var weight by rememberSaveable { mutableStateOf("") }
    var systolic by rememberSaveable { mutableStateOf("") }
    var diastolic by rememberSaveable { mutableStateOf("") }
    var orifice by rememberSaveable { mutableStateOf<OrificeStatus?>(null) }
    var notes by rememberSaveable { mutableStateOf("") }
    // Mientras se guarda no se editan los campos
    val editable = saveState != SaveState.Saving && saveState !is SaveState.Saved
    val submit = { onSave(weight, systolic, diastolic, orifice, notes, madridTime(day, minutes)) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        FormSectionTitle("Medición")
        Text("Hora de Madrid. Puedes registrar mediciones anteriores.")
        ExchangeDateTime("medición", day, minutes, editable,
            onDay = { day = it; onEdit() }, onTime = { minutes = it; onEdit() })
        errors.measurement?.let { FormErrorText(it) }

        FormSectionTitle("Peso diario")
        FormTextField(
            value = weight,
            onValueChange = { weight = it; onEdit() },
            label = "Peso",
            unit = "kg",
            error = errors.weight,
            keyboardType = KeyboardType.Decimal,
            enabled = editable
        )

        FormSectionTitle("Tensión arterial")
        FormTextField(
            value = systolic,
            onValueChange = { systolic = it; onEdit() },
            label = "Sistólica (máxima)",
            unit = "mmHg",
            error = errors.systolic,
            keyboardType = KeyboardType.Number,
            enabled = editable
        )
        FormTextField(
            value = diastolic,
            onValueChange = { diastolic = it; onEdit() },
            label = "Diastólica (mínima)",
            unit = "mmHg",
            error = errors.diastolic,
            keyboardType = KeyboardType.Number,
            enabled = editable
        )

        FormSectionTitle("Estado del orificio de salida")
        OrificeSelector(
            selected = orifice,
            enabled = editable,
            onSelect = { orifice = it; onEdit() }
        )
        errors.orifice?.let { FormErrorText(it) }

        // Observaciones o síntomas (IRQ-0002), opcionales
        FormSectionTitle("Observaciones o síntomas")
        FormTextField(
            value = notes,
            onValueChange = { notes = it; onEdit() },
            label = "Describe tus síntomas (opcional)",
            error = null,
            singleLine = false,
            minLines = 3,
            enabled = editable
        )

        Spacer(modifier = Modifier.size(Dimensions.spacingSmall))
        SaveRecordButton("Guardar constantes", saveState, onClick = submit)
        SaveStatusMessage(saveState = saveState, onRetry = submit)
    }
}

// Botonera Bien / Regular / Mal: cada opción lleva texto y marca, no solo color
@Composable
private fun OrificeSelector(selected: OrificeStatus?, enabled: Boolean, onSelect: (OrificeStatus) -> Unit) {
    val options = OrificeStatus.entries
    // Se mide el hueco disponible para las tres opciones, incluida la marca de selección.
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        if (maxWidth < 380.dp * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                options.forEach { option ->
                    OrificeOption(option, option == selected, enabled, { onSelect(option) }, Modifier.fillMaxWidth())
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                options.forEach { option ->
                    OrificeOption(option, option == selected, enabled, { onSelect(option) }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun OrificeOption(
    option: OrificeStatus,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Parejas de StatusColors con contraste superior a 4,5:1
    val (container, content) = when (option) {
        OrificeStatus.GOOD -> StatusColors.successContainer to StatusColors.onSuccessContainer
        OrificeStatus.MEDIUM -> StatusColors.warningContainer to StatusColors.onWarningContainer
        OrificeStatus.BAD -> StatusColors.alertContainer to StatusColors.onAlertContainer
    }
    Surface(
        modifier = modifier
            .heightIn(min = Dimensions.buttonHeight)
            .selectable(selected = isSelected, enabled = enabled, onClick = onClick, role = Role.RadioButton),
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) container else MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = if (isSelected) content else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            width = if (isSelected) 3.dp else Dimensions.borderWidth,
            color = if (isSelected) content else MaterialTheme.colorScheme.outline
        )
    ) {
        Row(
            modifier = Modifier.padding(Dimensions.spacingSmall),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelected) {
                Icon(
                    painter = painterResource(R.drawable.ic_check_circle),
                    contentDescription = null,
                    modifier = Modifier.size(Dimensions.iconMedium)
                )
                Spacer(modifier = Modifier.width(Dimensions.spacingExtraSmall))
            }
            Text(
                text = option.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                color = Color.Unspecified
            )
        }
    }
}

@Preview(name = "Registro de constantes", showBackground = true, widthDp = 360, heightDp = 900)
@Preview(name = "Registro de constantes - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun RecordVitalSignsPreview() {
    AppTheme {
        RecordVitalSignsContent(
            errors = VitalSignsErrors(weight = "Introduce tu peso"),
            saveState = SaveState.Error(SAVE_ERROR_MESSAGE),
            onEdit = {},
            onSave = { _, _, _, _, _, _ -> }
        )
    }
}
