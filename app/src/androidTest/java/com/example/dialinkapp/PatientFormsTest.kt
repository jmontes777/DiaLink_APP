package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.dialinkapp.data.DailyRecordOption
import com.example.dialinkapp.screens.patient.DailyRecordData
import com.example.dialinkapp.screens.patient.ExchangeData
import com.example.dialinkapp.screens.patient.PATIENT_HOME_ROUTE
import com.example.dialinkapp.screens.patient.RecordLiquidScreen
import com.example.dialinkapp.screens.patient.RecordLiquidViewModel
import com.example.dialinkapp.screens.patient.RecordVitalSignsScreen
import com.example.dialinkapp.screens.patient.RecordVitalSignsViewModel
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PatientFormsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // Mismas pantallas y ViewModels, con funciones de prueba sin acceso a Firebase.
    @Test
    fun fromEmptyListToLinkedExchange() {
        val daily = mutableListOf<DailyRecordData>()
        val exchanges = mutableListOf<ExchangeData>()
        val vitals = compose.runOnUiThread { RecordVitalSignsViewModel { daily += it } }
        fun liquidModel() = RecordLiquidViewModel(loadRecords = {
            daily.map { DailyRecordOption(it.id, it.recordedAtMillis) }
        }) { exchanges += it }
        val empty = compose.runOnUiThread { liquidModel() }

        compose.setContent {
            AppTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = PATIENT_HOME_ROUTE) {
                    composable(PATIENT_HOME_ROUTE) { RecordLiquidScreen(nav, viewModel = empty) }
                    composable("RecordVitalSigns") { RecordVitalSignsScreen(nav, vitals) }
                    composable("RecordLiquid?dailyRecordId={dailyRecordId}") { entry ->
                        val liquid = androidx.compose.runtime.remember { liquidModel() }
                        RecordLiquidScreen(nav, entry.arguments?.getString("dailyRecordId"), liquid)
                    }
                }
            }
        }
        fun click(label: String) {
            compose.onNodeWithText(label).performScrollTo().performClick()
        }
        click("Registrar constantes")
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performScrollTo().performTextInput("72,5")
        fields[1].performScrollTo().performTextInput("120")
        fields[2].performScrollTo().performTextInput("80")
        click("Bien")
        click("Guardar registro diario")
        click("Registrar líquido con estas constantes")
        for (label in listOf("inicio", "fin")) {
            click("Hora de $label · Seleccionar hora")
            compose.onNodeWithText("Aceptar").performClick()
        }
        click("Toma")
        compose.onNodeWithText("Toma 1").performClick()
        compose.onNodeWithText("Volumen").performScrollTo().performTextInput("100,5")
        click("Aspecto")
        compose.onNodeWithText("Claro").performClick()
        click("Guardar registro diario")
        compose.onNodeWithText("Registro guardado.", substring = true).assertExists()
        compose.runOnIdle {
            assertEquals(daily.single().id, exchanges.single().dailyRecordId)
            assertEquals(100.5, exchanges.single().drainedVolumeMl, 0.0)
        }
    }
}
