package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.example.dialinkapp.data.*
import com.example.dialinkapp.screens.doctor.DoctorBottomBar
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
    fun navigationLabelsFitOnSmallScreenWithLargeText() {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                    DeviceConfigurationOverride.FontScale(2f)
            ) {
                AppTheme { DoctorBottomBar("DoctorIncidents") {} }
            }
        }
        for (label in listOf("Inicio", "Pacientes", "Incidencias")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
            val text = layouts.single()
            // Comprobar la línea dibujada completa, incluida la última letra.
            check(text.lineCount == 1 && !text.isLineEllipsized(0) && text.getLineEnd(0) == label.length &&
                text.getLineLeft(0) >= 0 && text.getLineRight(0) <= text.size.width &&
                text.getLineBottom(0) <= text.size.height) {
                "$label, líneas ${text.lineCount}, tamaño ${text.size}, ancho ${text.getLineRight(0)}, alto ${text.getLineBottom(0)}"
            }
            compose.onNodeWithText(label).assertHeightIsAtLeast(48.dp)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun onlyOpenIncidentsOfferActionsWithLargeText() {
        val patient = AssignedPatient("a", "1", "María", "Pérez")
        val record = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "VALIDATED",
            null, NurseReview("n", 1, "Nota de revisión"))
        val exchange = Exchange("e", "a", "1", "r", 0, 0, 1, 1, 500.0, "CLEAR")
        var incident by mutableStateOf(Incident("EXCHANGE_e", patient, "EXCHANGE", "e", "r", "n", 2, "Consulta", "OPEN",
            sourceAtMillis = 0, exchangeNumber = 1))
        var detail by mutableStateOf(false)
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                    DeviceConfigurationOverride.FontScale(2f)
            ) {
                AppTheme {
                    if (detail) {
                        PatientReport(DoctorReport(patient, incident, selected = record, exchanges = listOf(exchange)),
                            {}, {}, onResolve = {
                                incident = incident.copy(status = "RESOLVED",
                                    resolution = IncidentResolution("doctor", 3, "Observación ficticia"))
                            }, onPrescription = { check(it == patient.id) })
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
        show("Resueltas")
        compose.onNodeWithText("Resueltas").performClick()
        show("No hay incidencias con este estado.")
        show("Todas")
        compose.onNodeWithText("Todas").performClick()
        show("Ver incidencia y registro")
        compose.onNodeWithText("Ver incidencia y registro").assertHeightIsAtLeast(56.dp).performClick()
        show("Intercambio pendiente")
        show("Aspecto: Claro")
        compose.onNodeWithText("Validar intercambio").assertDoesNotExist()
        show("Constantes validadas")
        show("Nota de revisión")
        compose.onNodeWithText("Derivar al nefrólogo").assertDoesNotExist()
        val adjust = "Ajustar pauta de diálisis"
        show(adjust)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(adjust, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        check(!layouts.single().hasVisualOverflow)
        compose.onNodeWithText(adjust).assertHeightIsAtLeast(56.dp).assertIsEnabled().performClick()
        show("Resolver incidencia")
        compose.onNodeWithText("Resolver incidencia").assertHeightIsAtLeast(56.dp).performClick()
        compose.onNodeWithText("Resolver incidencia").assertDoesNotExist()
        compose.onNodeWithText(adjust).assertDoesNotExist()
        show("Incidencia resuelta")
        show("Observación ficticia")
    }
}
