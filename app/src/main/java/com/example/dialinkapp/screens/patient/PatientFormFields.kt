package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.example.dialinkapp.R
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors

// Título de sección de los formularios del paciente
@Composable
fun FormSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.semantics { heading() }
    )
}

// Campo de texto con etiqueta persistente, unidad y error junto al campo
@Composable
fun FormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: String?,
    modifier: Modifier = Modifier,
    unit: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minLines: Int = 1,
    enabled: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.bodyMedium) },
        suffix = unit?.let { { Text(it, style = MaterialTheme.typography.bodyLarge) } },
        isError = error != null,
        supportingText = error?.let { { FormErrorText(it) } },
        singleLine = singleLine,
        minLines = minLines,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (singleLine) ImeAction.Next else ImeAction.Default
        ),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Dimensions.textFieldHeight)
    )
}

// Selector de opciones con ExposedDropdownMenuBox
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> FormDropdownField(
    label: String,
    options: List<T>,
    selected: T?,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    error: String?,
    enabled: Boolean = true
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it }
    ) {
        OutlinedTextField(
            value = selected?.let(optionLabel) ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label, style = MaterialTheme.typography.bodyMedium) },
            placeholder = { Text("Selecciona una opción", style = MaterialTheme.typography.bodyLarge) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            isError = error != null,
            supportingText = error?.let { { FormErrorText(it) } },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                .fillMaxWidth()
                .heightIn(min = Dimensions.textFieldHeight)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option), style = MaterialTheme.typography.bodyLarge) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    modifier = Modifier.heightIn(min = Dimensions.minTouchTarget)
                )
            }
        }
    }
}

// Mensaje de error con icono y texto, no solo color
@Composable
fun FormErrorText(text: String) {
    Row(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_warning),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(Dimensions.iconMedium)
        )
        Spacer(modifier = Modifier.width(Dimensions.spacingSmall))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error
        )
    }
}

// Botón de guardado: se desactiva mientras guarda o tras guardar, para evitar duplicados
@Composable
fun SaveRecordButton(label: String, saveState: SaveState, onClick: () -> Unit) {
    val isSaving = saveState == SaveState.Saving
    Button(
        onClick = onClick,
        enabled = saveState == SaveState.Idle,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimensions.buttonHeight),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = StatusColors.success,
            contentColor = StatusColors.onSuccess
        )
    ) {
        if (isSaving) {
            CircularProgressIndicator(
                modifier = Modifier.size(Dimensions.iconMedium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                strokeWidth = Dimensions.spacingExtraSmall / 2
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_save),
                contentDescription = null,
                modifier = Modifier.size(Dimensions.iconMedium)
            )
        }
        Spacer(modifier = Modifier.width(Dimensions.spacingSmall))
        Text(
            text = if (isSaving) "Guardando…" else label,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

// Resultado del guardado con icono y texto; TalkBack lo anuncia al aparecer
@Composable
fun SaveStatusMessage(saveState: SaveState, onRetry: () -> Unit) {
    when (saveState) {
        SaveState.Saving -> StatusMessage(
            iconRes = R.drawable.ic_warning,
            text = "Pendiente de confirmación del servidor. Si pierdes la conexión, espera sin repetir el envío.",
            container = StatusColors.pendingContainer,
            content = StatusColors.onPendingContainer
        )
        is SaveState.Error -> StatusMessage(
            iconRes = R.drawable.ic_warning,
            text = saveState.message,
            container = StatusColors.alertContainer,
            content = StatusColors.onAlertContainer,
            onRetry = onRetry
        )
        else -> Unit
    }
}

@Composable
internal fun SaveConfirmation(text: String) {
    StatusMessage(
        iconRes = R.drawable.ic_check_circle,
        text = text,
        container = StatusColors.successContainer,
        content = StatusColors.onSuccessContainer
    )
}

@Composable
private fun StatusMessage(
    iconRes: Int,
    text: String,
    container: Color,
    content: Color,
    onRetry: (() -> Unit)? = null
) {
    val message = remember { BringIntoViewRequester() }
    // El resultado puede quedar por debajo del botón al usar letra grande.
    LaunchedEffect(text) {
        if (onRetry != null) message.bringIntoView()
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(message)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.small,
        color = container,
        contentColor = content
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(Dimensions.iconMedium)
                )
                Spacer(modifier = Modifier.width(Dimensions.spacingSmall))
                Text(text = text, style = MaterialTheme.typography.bodyLarge)
            }
            if (onRetry != null) {
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier.heightIn(min = Dimensions.minTouchTarget),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = content)
                ) {
                    Text(text = "Reintentar", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
