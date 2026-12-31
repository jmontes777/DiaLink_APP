package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.dialinkapp.data.DailyRecordOption
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
internal fun RecordLiquidScreen(
    navController: NavHostController,
    initialRecordId: String? = null,
    viewModel: RecordLiquidViewModel = viewModel(),
    prescriptionState: CurrentPrescriptionState,
    onReloadPrescription: () -> Unit
) {
    val records by viewModel.records.observeAsState(RecordListState.Loading)
    val errors by viewModel.errors.observeAsState(LiquidErrors())
    val saveState by viewModel.saveState.observeAsState(SaveState.Idle)

    LaunchedEffect(saveState) {
        if (saveState is SaveState.Error) onReloadPrescription()
        if (saveState is SaveState.Saved) {
            val home = navController.previousBackStackEntry
            if (home?.destination?.route == PATIENT_HOME_ROUTE) {
                home.savedStateHandle[EXCHANGE_SAVED] = true
                navController.popBackStack(PATIENT_HOME_ROUTE, inclusive = false)
            }
        }
    }

    Scaffold(
        topBar = {
            PatientSubScreenTopBar(
                title = "Registro de líquido",
                onBack = { navController.popBackStack(PATIENT_HOME_ROUTE, inclusive = false) }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        RecordLiquidContent(
            records = records,
            initialRecordId = initialRecordId,
            onReload = viewModel::reload,
            onRegisterVitals = {
                if (navController.currentDestination?.route != "RecordVitalSigns") {
                    navController.navigate("RecordVitalSigns") { popUpTo(PATIENT_HOME_ROUTE) }
                }
            },
            errors = errors,
            prescriptionState = prescriptionState,
            onReloadPrescription = onReloadPrescription,
            onPrescription = { navController.navigate("Prescription") { launchSingleTop = true } },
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

// Registro de un intercambio de líquido peritoneal (FRQ-0003, IRQ-0003)
@Composable
internal fun RecordLiquidContent(
    records: RecordListState,
    initialRecordId: String?,
    onReload: () -> Unit,
    onRegisterVitals: () -> Unit,
    errors: LiquidErrors,
    saveState: SaveState,
    onEdit: () -> Unit,
    onSave: (Long?, String, LiquidAppearance?, String?, Long?, Long?, Prescription?) -> Unit,
    prescriptionState: CurrentPrescriptionState,
    onReloadPrescription: () -> Unit,
    onPrescription: () -> Unit,
    modifier: Modifier = Modifier
) {
    var numberText by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var appearance by rememberSaveable { mutableStateOf<LiquidAppearance?>(null) }
    // Mientras se guarda no se editan los campos
    val editable = saveState != SaveState.Saving && saveState !is SaveState.Saved
    var filterDay by rememberSaveable(initialRecordId) { mutableStateOf<Long?>(null) }
    var selectedId by rememberSaveable(initialRecordId) { mutableStateOf(initialRecordId) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        if (initialRecordId != null) {
            SaveConfirmation("Constantes guardadas. Puedes volver al inicio.")
        }
        if (selectedId == null) FormAction("Consultar pauta vigente", editable, onPrescription)
        FormSectionTitle("Registro de constantes")
        when (records) {
            RecordListState.Loading -> {
                Text("Consultando tus registros…")
                return@Column
            }
            RecordListState.Error -> {
                FormErrorText("No se han podido consultar tus constantes. Comprueba tu conexión y tu acceso.")
                FormAction("Reintentar", onClick = onReload)
                return@Column
            }
            is RecordListState.Loaded -> Unit
        }
        val options = records.records
        val selected = options.find { it.id == selectedId }
        if (selectedId != null && selected == null) {
            FormErrorText("No se encuentran las constantes seleccionadas. Actualiza la lista.")
            FormAction("Actualizar registros", onClick = onReload)
            return@Column
        }
        if (options.isEmpty()) {
            Text("Todavía no hay constantes confirmadas. Regístralas antes de guardar el intercambio.")
            FormAction("Registrar constantes", onClick = onRegisterVitals)
            FormAction("Actualizar registros", onClick = onReload)
            return@Column
        }
        if (initialRecordId == null) {
            DateField("constantes", filterDay, editable) { day ->
                if (day != filterDay) {
                    filterDay = day
                    selectedId = null
                    onEdit()
                }
            }
        }
        val choices = if (initialRecordId == null) {
            options.filter { pickerDay(it.recordedAtMillis) == filterDay }
        } else emptyList()
        if (initialRecordId != null && selected != null) {
            Text("Fecha y hora: " + recordLabel(selected.recordedAtMillis))
        } else if (choices.isNotEmpty()) {
            FormDropdownField(
                label = "Fecha y hora",
                options = choices,
                selected = selected,
                optionLabel = { recordLabel(it.recordedAtMillis) + " · " + (choices.indexOf(it) + 1) },
                onSelect = { selectedId = it.id; onEdit() },
                error = errors.dailyRecord,
                enabled = editable
            )
        } else if (filterDay != null) {
            Text("No hay constantes para ese día. Elige otra fecha o registra unas nuevas.")
            FormAction("Actualizar registros", onClick = onReload)
        }
        if (selected == null) {
            FormAction("Registrar constantes", onClick = onRegisterVitals)
            return@Column
        }

        var startDay by rememberSaveable(selected.id) { mutableStateOf<Long?>(null) }
        var endDay by rememberSaveable(selected.id) { mutableStateOf<Long?>(null) }
        var start by rememberSaveable(selected.id) { mutableStateOf<Int?>(null) }
        var end by rememberSaveable(selected.id) { mutableStateOf<Int?>(null) }
        FormSectionTitle("Horario del intercambio")
        Text("Hora de Madrid. Si acabaste después de medianoche, elige el día siguiente como fecha de fin.")
        ExchangeDateTime("inicio", startDay, start, editable,
            onDay = { startDay = it; onEdit() }, onTime = { start = it; onEdit() })
        ExchangeDateTime("fin", endDay, end, editable,
            onDay = { endDay = it; onEdit() }, onTime = { end = it; onEdit() })
        errors.interval?.let { FormErrorText(it) }

        val startedAt = madridTime(startDay, start)
        val current = (prescriptionState as? CurrentPrescriptionState.Loaded)?.prescription
        val applicable = current?.applicableAt(startedAt)
        val limit = applicable?.treatment?.exchangesPerDay?.toLong()
        FormSectionTitle("Pauta vigente")
        when (prescriptionState) {
            CurrentPrescriptionState.Loading -> Text("Consultando la pauta…")
            CurrentPrescriptionState.Error -> {
                FormErrorText("No se ha podido consultar la pauta. Puedes indicar la toma manualmente.")
                FormAction("Reintentar consulta", editable, onReloadPrescription)
            }
            is CurrentPrescriptionState.Loaded -> if (current == null) {
                Text("No hay pauta vigente. Indica el número de toma.")
            } else {
                Text(effectiveDateLabel(current))
                Text("Intercambios diarios: ${current.treatment.exchangesPerDay}")
                if (startedAt == null) Text("Indica el inicio para comprobar si se aplica esta pauta.")
                else if (applicable == null) {
                    Text("No se puede confirmar la pauta para ese inicio. Indica la toma manualmente.")
                }
            }
        }
        FormAction("Consultar pauta vigente", editable, onPrescription)

        val number = numberText.toLongOrNull()
        val submit = {
            onSave(number, amount, appearance, selected.id, startedAt, madridTime(endDay, end), current)
        }
        FormSectionTitle("Número de toma")
        // Evitar construir menús enormes. La entrada por teclado admite el mismo rango.
        if (limit != null && limit <= 50) {
            FormDropdownField(
                label = "Toma",
                options = (1L..limit).toList(),
                selected = number?.takeIf { it in 1L..limit },
                optionLabel = { "Toma $it" },
                onSelect = { numberText = it.toString(); onEdit() },
                error = errors.exchangeNumber ?: if (numberText.isNotEmpty() &&
                    (number == null || number !in 1L..limit)
                ) "La toma introducida no está entre 1 y $limit. Elige otra." else null,
                enabled = editable
            )
        } else {
            if (limit != null) Text("Introduce una toma del 1 al $limit.")
            FormTextField(
                value = numberText,
                onValueChange = { numberText = it; onEdit() },
                label = "Toma",
                error = errors.exchangeNumber,
                keyboardType = KeyboardType.Number,
                enabled = editable && prescriptionState != CurrentPrescriptionState.Loading
            )
        }

        FormSectionTitle("Volumen drenado")
        FormTextField(
            value = amount,
            onValueChange = { amount = it; onEdit() },
            label = "Volumen",
            unit = "mL",
            error = errors.amount,
            keyboardType = KeyboardType.Decimal,
            enabled = editable
        )

        FormSectionTitle("Aspecto del líquido")
        FormDropdownField(
            label = "Aspecto",
            options = LiquidAppearance.entries,
            selected = appearance,
            optionLabel = { it.label },
            onSelect = { appearance = it; onEdit() },
            error = errors.appearance,
            enabled = editable
        )

        Spacer(modifier = Modifier.size(Dimensions.spacingSmall))
        if (prescriptionState == CurrentPrescriptionState.Loading) {
            Text("Espera a que termine la consulta para guardar.")
        } else {
            SaveRecordButton("Guardar intercambio", saveState, onClick = submit)
            SaveStatusMessage(saveState = saveState, onRetry = submit)
        }
    }
}

@Preview(name = "Registro de líquido", showBackground = true, widthDp = 360, heightDp = 800)
@Preview(name = "Registro de líquido - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun RecordLiquidPreview() {
    AppTheme {
        RecordLiquidContent(
            records = RecordListState.Loaded(listOf(DailyRecordOption("preview", 0L))),
            initialRecordId = "preview",
            prescriptionState = CurrentPrescriptionState.Loaded(null),
            onReloadPrescription = {},
            onPrescription = {},
            onRegisterVitals = {},
            onReload = {},
            errors = LiquidErrors(appearance = "Selecciona el aspecto del líquido"),
            saveState = SaveState.Idle,
            onEdit = {},
            onSave = { _, _, _, _, _, _, _ -> }
        )
    }
}
