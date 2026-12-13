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
import androidx.compose.runtime.Composable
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
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
fun RecordLiquidScreen(
    navController: NavHostController,
    viewModel: RecordLiquidViewModel = viewModel()
) {
    val errors by viewModel.errors.observeAsState(LiquidErrors())
    val saveState by viewModel.saveState.observeAsState(SaveState.Idle)

    Scaffold(
        topBar = {
            PatientSubScreenTopBar(
                title = "Registro de líquido",
                onBack = { navController.popBackStack() }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        RecordLiquidContent(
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

// Registro de un intercambio de líquido peritoneal (FRQ-0003, IRQ-0003)
@Composable
fun RecordLiquidContent(
    errors: LiquidErrors,
    saveState: SaveState,
    onEdit: () -> Unit,
    onSave: (Int?, String, LiquidAppearance?) -> Unit,
    modifier: Modifier = Modifier
) {
    var exchangeNumber by rememberSaveable { mutableStateOf<Int?>(null) }
    var amount by rememberSaveable { mutableStateOf("") }
    var appearance by rememberSaveable { mutableStateOf<LiquidAppearance?>(null) }
    // Mientras se guarda no se editan los campos
    val editable = saveState != SaveState.Saving
    val submit = { onSave(exchangeNumber, amount, appearance) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        FormSectionTitle("Número de toma")
        FormDropdownField(
            label = "Toma",
            options = EXCHANGE_NUMBERS,
            selected = exchangeNumber,
            optionLabel = { "Toma $it" },
            onSelect = { exchangeNumber = it; onEdit() },
            error = errors.exchangeNumber,
            enabled = editable
        )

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
        SaveRecordButton(saveState = saveState, onClick = submit)
        SaveStatusMessage(saveState = saveState, onRetry = submit)
    }
}

@Preview(name = "Registro de líquido", showBackground = true, widthDp = 360, heightDp = 800)
@Preview(name = "Registro de líquido - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun RecordLiquidPreview() {
    AppTheme {
        RecordLiquidContent(
            errors = LiquidErrors(appearance = "Selecciona el aspecto del líquido"),
            saveState = SaveState.Saved,
            onEdit = {},
            onSave = { _, _, _ -> }
        )
    }
}
