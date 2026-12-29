package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.example.dialinkapp.data.*
import com.example.dialinkapp.screens.doctor.DoctorReport
import com.example.dialinkapp.screens.doctor.PatientReport
import com.example.dialinkapp.screens.nurse.IncidentList
import com.example.dialinkapp.screens.nurse.IncidentState
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test

class DoctorPanelTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun incidentShowsOnlyReadActionsWithLargeText() {
        val patient = AssignedPatient("a", "1", "María", "Pérez")
        val record = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "VALIDATED",
            null, NurseReview("n", 1, "Nota de revisión"))
        val exchange = Exchange("e", "a", "1", "r", 0, 0, 1, 1, 500.0, "CLEAR")
        val incident = Incident("EXCHANGE_e", patient, "EXCHANGE", "e", "r", "n", 2, "Consulta", "OPEN")
        var detail by mutableStateOf(false)
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                    DeviceConfigurationOverride.FontScale(2f)
            ) {
                AppTheme {
                    if (detail) {
                        PatientReport(DoctorReport(patient, incident, selected = record, exchanges = listOf(exchange)),
                            {}, {})
                    } else {
                        IncidentList(IncidentState(listOf(incident)), {}) { detail = it == incident.id }
                    }
                }
            }
        }
        fun show(label: String) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
        show("Ver incidencia y registro")
        compose.onNodeWithText("Ver incidencia y registro").assertHeightIsAtLeast(56.dp).performClick()
        show("Intercambio pendiente")
        show("Aspecto: Claro")
        compose.onNodeWithText("Validar intercambio").assertDoesNotExist()
        show("Constantes validadas")
        show("Nota de revisión")
        compose.onNodeWithText("Derivar al nefrólogo").assertDoesNotExist()
    }
}
