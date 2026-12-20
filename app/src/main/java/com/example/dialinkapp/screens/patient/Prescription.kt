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
import androidx.navigation.NavHostController
import com.example.dialinkapp.R
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors

// Contenido de la prescripción activa, agrupado como en los Moqups
data class PrescriptionInfo(
    val dialysis: List<String>,
    val catheterCare: List<String>,
    val dietAndActivity: List<String>
)

@Composable
fun PrescriptionScreen(navController: NavHostController) {
    Scaffold(
        topBar = {
            PatientSubScreenTopBar(
                title = "Ver prescripción",
                onBack = { navController.popBackStack() }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        // La prescripción se cargará desde Firestore cuando exista su colección y sus reglas
        PrescriptionContent(
            prescription = null,
            onAskNurse = { navController.navigate(PATIENT_CHAT_ROUTE) },
            modifier = Modifier.padding(paddingValues)
        )
    }
}

@Composable
fun PrescriptionContent(
    prescription: PrescriptionInfo?,
    onAskNurse: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        if (prescription == null) {
            NoPrescriptionMessage()
        } else {
            // Cabeceras en contenedores del tema con texto blanco: contraste aproximado de 5,2:1
            PrescriptionSection(
                title = "Pauta de diálisis",
                lines = prescription.dialysis,
                headerColor = MaterialTheme.colorScheme.tertiaryContainer,
                headerContentColor = MaterialTheme.colorScheme.onTertiaryContainer
            )
            PrescriptionSection(
                title = "Cuidado del catéter",
                lines = prescription.catheterCare,
                headerColor = MaterialTheme.colorScheme.primaryContainer,
                headerContentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
            PrescriptionSection(
                title = "Dieta y actividad",
                lines = prescription.dietAndActivity,
                headerColor = MaterialTheme.colorScheme.secondaryContainer,
                headerContentColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }

        Button(
            onClick = onAskNurse,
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
            Text(text = "Preguntar a enfermería", style = MaterialTheme.typography.labelLarge)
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
                dialysis = listOf("3 intercambios diarios", "Volumen de infusión: 2000 mL", "Permanencia: 4 horas"),
                catheterCare = listOf("Lavar con agua y jabón neutro", "Proteger el orificio con apósito seco"),
                dietAndActivity = listOf("Paseo diario de 30–45 minutos")
            ),
            onAskNurse = {}
        )
    }
}

@Preview(name = "Prescripción sin datos", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun PrescriptionEmptyPreview() {
    AppTheme {
        PrescriptionContent(prescription = null, onAskNurse = {})
    }
}
