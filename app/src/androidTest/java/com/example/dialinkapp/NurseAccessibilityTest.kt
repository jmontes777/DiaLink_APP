package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.screens.nurse.ClinicalState
import com.example.dialinkapp.screens.nurse.NurseRecords
import com.example.dialinkapp.screens.nurse.HomeNurse
import com.example.dialinkapp.screens.nurse.NursePatientDetail
import com.example.dialinkapp.screens.nurse.NursePatientList
import com.example.dialinkapp.screens.nurse.NurseScaffold
import com.example.dialinkapp.screens.nurse.NurseState
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test

class NurseAccessibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun smallScreenKeepsLongNamesAndActionsReachable() {
        val patient = AssignedPatient("DL-001", "sample", "María del Carmen", "Álvarez de la Vega")
        val state = NurseState.Loaded(null, listOf(patient))
        val daily = DailyRecord("r", patient.id, patient.uid, 0, 0, 65.5, 120, 80, "GOOD", "PENDING", "Ejemplo")
        val take = Exchange("e", patient.id, patient.uid, daily.id, 0, 0, 1, 1, 500.0, "CLOUDY")
        val records = ClinicalState(patient, listOf(daily))
        var screen by mutableStateOf("home")
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                    DeviceConfigurationOverride.FontScale(2f)
            ) {
                AppTheme {
                    val back = { screen = "home" }
                    NurseScaffold(onSignOut = {}, onBack = if (screen == "home") null else back) {
                        when (screen) {
                            "home" -> HomeNurse(state, { screen = "list" }, {}, {})
                            "list" -> NursePatientList(state, {}, {}) { screen = it }
                            "records" -> NurseRecords(state, records, { screen = "detail" }, {}, {}, {}, {}, {})
                            "detail" -> NurseRecords(state, records.copy(selected = daily, exchanges = listOf(take)),
                                {}, {}, {}, {}, {}, {})
                            else -> NursePatientDetail(state, screen, {}) { screen = "records" }
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("¡Hola!").assertIsDisplayed()
        compose.onNodeWithText("Chat").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Mis pacientes").performScrollTo().assertHeightIsAtLeast(56.dp).performClick()
        compose.onNodeWithContentDescription("Volver").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Buscar").performScrollTo().assertIsDisplayed()
        val fullName = "${patient.surname}, ${patient.name}"
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(fullName))
        compose.onNodeWithText(fullName).assertIsDisplayed().performClick()
        for (text in listOf(patient.name, patient.surname, patient.id)) {
            compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        }

        compose.onNodeWithText("Ver registros clínicos").performScrollTo().assertHeightIsAtLeast(56.dp).performClick()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("Peso: 65,5 kg"))
        compose.onNodeWithText("Peso: 65,5 kg").assertIsDisplayed().performClick()
        for (text in listOf("Constantes pendientes", "Tensión arterial: 120/80 mmHg", "Orificio: Bien",
            "Ejemplo", "Validar constantes", "Intercambio pendiente", "Volumen drenado: 500 ml",
            "Aspecto: Turbio", "Validar intercambio")) {
            list.performScrollToNode(hasText(text))
            compose.onNodeWithText(text).assertIsDisplayed()
        }

        compose.runOnIdle { screen = "unassigned" }
        compose.onNodeWithText("Esta ficha ya no está disponible.").assertIsDisplayed()
        compose.onNodeWithText(patient.name).assertDoesNotExist()
    }
}
