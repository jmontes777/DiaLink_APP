package com.example.dialinkapp.screens.nurse

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.example.dialinkapp.R
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
internal fun HomeNurse(
    state: NurseState, onPatients: () -> Unit, onRetry: () -> Unit,
    onIncidents: () -> Unit, onReview: () -> Unit
) {
    val name = (state as? NurseState.Loaded)?.name
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.sectionSpacing)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingExtraSmall)) {
            Text(
                if (name.isNullOrBlank()) "¡Hola!" else "¡Hola, $name!",
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                "Panel de Enfermería",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state is NurseState.Loaded) {
            PatientSummary(state.patients.size, onPatients)
            Button(
                onClick = onReview,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium
            ) {
                Icon(painterResource(R.drawable.ic_edit_note), contentDescription = null)
                Text("Revisar registros", modifier = Modifier.padding(start = Dimensions.spacingSmall))
            }
            Button(
                onClick = onIncidents,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium
            ) {
                Icon(painterResource(R.drawable.ic_medical_services), contentDescription = null)
                Text("Incidencias", modifier = Modifier.padding(start = Dimensions.spacingSmall))
            }
        } else {
            PatientLoadStatus(state, onRetry)
        }

        Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
            Text(
                "Próximamente",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(modifier = Modifier.padding(horizontal = Dimensions.cardPadding)) {
                    PendingOption(R.drawable.ic_chat_info, "Chat")
                }
            }
        }
    }
}

@Composable
private fun PatientSummary(count: Int, onPatients: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium),
                modifier = Modifier.semantics(mergeDescendants = true) {}
            ) {
                Icon(
                    painterResource(R.drawable.ic_person), contentDescription = null,
                    modifier = Modifier.size(Dimensions.iconExtraLarge)
                )
                Column {
                    Text(count.toString(), style = MaterialTheme.typography.headlineLarge)
                    Text(
                        if (count == 1) "Paciente asignado" else "Pacientes asignados",
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
            Button(
                onClick = onPatients,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onPrimary,
                    contentColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("Mis pacientes", modifier = Modifier.weight(1f, fill = false))
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null,
                    modifier = Modifier.padding(start = Dimensions.spacingSmall)
                )
            }
        }
    }
}

@Composable
private fun PendingOption(@DrawableRes icon: Int, label: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Dimensions.spacingMedium),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun HomeNursePreview() {
    AppTheme {
        NurseScaffold(onSignOut = {}) {
            HomeNurse(NurseState.Loaded("Marta", emptyList()), {}, {}, {}, {})
        }
    }
}

