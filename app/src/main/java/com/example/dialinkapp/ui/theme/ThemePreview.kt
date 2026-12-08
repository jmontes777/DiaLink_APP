package com.example.dialinkapp.ui.theme

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview

@Composable
fun ThemePreviewScreen() {

    var peso by remember { mutableStateOf("72,5") }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(Dimensions.screenPadding),
            verticalArrangement = Arrangement.spacedBy(
                Dimensions.spacingMedium
            )
        ) {

            // Identidad de la aplicación
            Text(
                text = "DiaLink",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary
            )

            Text(
                text = "Diálisis peritoneal domiciliaria",
                style = MaterialTheme.typography.bodyMedium
            )

            HorizontalDivider()

            // Tarjeta informativa
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor =
                        MaterialTheme.colorScheme.primaryContainer,
                    contentColor =
                        MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(
                        Dimensions.cardPadding
                    )
                ) {
                    Text(
                        text = "Próxima cita",
                        style = MaterialTheme.typography.titleLarge
                    )

                    Text(
                        text = "10 de diciembre · 10:30 h",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            // Formulario
            Text(
                text = "Registro de constantes",
                style = MaterialTheme.typography.headlineMedium
            )

            OutlinedTextField(
                value = peso,
                onValueChange = { peso = it },
                label = { Text("Peso corporal") },
                suffix = { Text("kg") },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Dimensions.textFieldHeight)
            )

            // Botón principal
            Button(
                onClick = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium
            ) {
                Text("Guardar registro")
            }

            // Botón secundario
            Button(
                onClick = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor =
                        MaterialTheme.colorScheme.secondary,
                    contentColor =
                        MaterialTheme.colorScheme.onSecondary
                )
            ) {
                Text("Consultar historial")
            }

            // Botón terciario
            OutlinedButton(
                onClick = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium
            ) {
                Text("Cancelar")
            }

            HorizontalDivider()

            // Estados
            Text(
                text = "Estados del sistema",
                style = MaterialTheme.typography.titleLarge
            )

            StatusPreviewCard(
                text = "Registro validado",
                background = StatusColors.successContainer,
                foreground = StatusColors.onSuccessContainer
            )

            StatusPreviewCard(
                text = "Pendiente de validación",
                background = StatusColors.pendingContainer,
                foreground = StatusColors.onPendingContainer
            )

            StatusPreviewCard(
                text = "Requiere revisión",
                background = StatusColors.warningContainer,
                foreground = StatusColors.onWarningContainer
            )

            StatusPreviewCard(
                text = "Incidencia clínica",
                background = StatusColors.alertContainer,
                foreground = StatusColors.onAlertContainer
            )

            StatusPreviewCard(
                text = "Información del tratamiento",
                background = StatusColors.infoContainer,
                foreground = StatusColors.onInfoContainer
            )
        }
    }
}

@Composable
private fun StatusPreviewCard(
    text: String,
    background: Color,
    foreground: Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = background,
            contentColor = foreground
        )
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(Dimensions.cardPadding),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Preview(
    name = "DiaLink - Tema claro",
    showBackground = true,
    showSystemUi = true
)
@Composable
fun DiaLinkThemePreview() {
    AppTheme {
        ThemePreviewScreen()
    }
}
