package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.dialinkapp.data.DailyRecordOption
import com.example.dialinkapp.screens.patient.DailyRecordData
import com.example.dialinkapp.screens.patient.ExchangeData
import com.example.dialinkapp.screens.patient.HomePatient
import com.example.dialinkapp.screens.patient.PATIENT_HOME_ROUTE
import com.example.dialinkapp.screens.patient.RecordLiquidScreen
import com.example.dialinkapp.screens.patient.RecordLiquidViewModel
import com.example.dialinkapp.screens.patient.RecordVitalSignsScreen
import com.example.dialinkapp.screens.patient.RecordVitalSignsViewModel
import com.example.dialinkapp.ui.theme.AppTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class PatientFormsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private val daily = mutableListOf<DailyRecordData>()
    private val exchanges = mutableListOf<ExchangeData>()
    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    // Los dobles permiten retrasar la confirmación y provocar errores sin acceder a Firebase.
    private fun start(
        saveDaily: suspend (DailyRecordData) -> Unit = { daily += it },
        saveExchange: suspend (ExchangeData) -> Unit = { exchanges += it }
    ) {
        compose.setContent {
            AppTheme {
                nav = rememberNavController()
                NavHost(nav, startDestination = PATIENT_HOME_ROUTE) {
                    composable(PATIENT_HOME_ROUTE) { HomePatient(nav, {}, it.savedStateHandle) }
                    composable("RecordVitalSigns") {
                        val vitals = remember { RecordVitalSignsViewModel(saveRecord = saveDaily) }
                        RecordVitalSignsScreen(nav, vitals)
                    }
                    composable("RecordLiquid?dailyRecordId={dailyRecordId}") { entry ->
                        val liquid = remember {
                            RecordLiquidViewModel(loadRecords = {
                                daily.map { DailyRecordOption(it.id, it.recordedAtMillis) }
                            }, saveExchange = saveExchange)
                        }
                        RecordLiquidScreen(nav, entry.arguments?.getString("dailyRecordId"), liquid)
                    }
                }
            }
        }
    }

    private fun click(label: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun enterVitals() {
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performScrollTo().performTextInput("72,5")
        fields[1].performScrollTo().performTextInput("120")
        fields[2].performScrollTo().performTextInput("80")
        click("Bien")
        click("Guardar constantes")
    }

    private fun enterExchange() {
        for (label in listOf("inicio", "fin")) {
            click("Hora de $label · Seleccionar hora")
            compose.onNodeWithText("Aceptar").performClick()
        }
        click("Toma")
        compose.onNodeWithText("Toma 1").performClick()
        compose.onNodeWithText("Volumen").performScrollTo().performTextInput("100,5")
        click("Aspecto")
        compose.onNodeWithText("Claro").performClick()
        click("Guardar intercambio")
    }

    @Test
    fun fromEmptyListToLinkedExchangeOnlyAfterConfirmation() {
        val dailyConfirmation = CompletableDeferred<Unit>()
        val exchangeConfirmation = CompletableDeferred<Unit>()
        start(
            saveDaily = { daily += it; dailyConfirmation.await() },
            saveExchange = { exchanges += it; exchangeConfirmation.await() }
        )
        val destinations = mutableListOf<String>()
        compose.runOnIdle {
            nav.addOnDestinationChangedListener { _, destination, _ ->
                destinations += checkNotNull(destination.route).substringBefore('?')
            }
        }
        click("Registrar líquido")
        click("Registrar constantes")
        enterVitals()
        compose.onNodeWithText("Guardando…").assertIsNotEnabled()
        compose.onNodeWithText("Registro de líquido").assertDoesNotExist()
        dailyConfirmation.complete(Unit)
        compose.onNode(polite).assertTextContains("Constantes guardadas.", substring = true)
        compose.runOnIdle {
            assertEquals(daily.single().id, nav.currentBackStackEntry?.arguments?.getString("dailyRecordId"))
            assertEquals(PATIENT_HOME_ROUTE, nav.previousBackStackEntry?.destination?.route)
        }
        enterExchange()
        compose.onNodeWithText("Guardando…").assertIsNotEnabled()
        compose.onNodeWithText("Panel de Paciente").assertDoesNotExist()
        exchangeConfirmation.complete(Unit)
        compose.onNode(polite).assertTextContains("Intercambio guardado.", substring = true)
        compose.runOnIdle {
            assertEquals(daily.single().id, exchanges.single().dailyRecordId)
            assertEquals(100.5, exchanges.single().drainedVolumeMl, 0.0)
            assertEquals(PATIENT_HOME_ROUTE, nav.currentDestination?.route)
            assertNull(nav.previousBackStackEntry)
            assertEquals(
                listOf(PATIENT_HOME_ROUTE, "RecordLiquid", "RecordVitalSigns", "RecordLiquid", PATIENT_HOME_ROUTE),
                destinations
            )
        }
    }

    @Test
    fun backSkipsSubmittedFormAndIndependentEntryRequiresSelection() {
        start()
        click("Registrar constantes")
        enterVitals()
        compose.onNodeWithText("Horario del intercambio").assertExists()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Panel de Paciente").assertExists()
        click("Registrar líquido")
        compose.onNodeWithText("Constantes guardadas.", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Horario del intercambio").assertDoesNotExist()
        click("Fecha y hora")
        compose.onNodeWithText(" · 1", substring = true).performClick()
        compose.onNodeWithText("Horario del intercambio").assertExists()
        compose.onNodeWithContentDescription("Volver").performClick()
        compose.runOnIdle {
            assertEquals(1, daily.size)
            assertEquals(0, exchanges.size)
            assertEquals(PATIENT_HOME_ROUTE, nav.currentDestination?.route)
        }
    }

    @Test
    fun failedSavesKeepValuesAndRetryTheSameSubmission() {
        start(
            saveDaily = { daily += it; if (daily.size == 1) error("Sin conexión") },
            saveExchange = { exchanges += it; if (exchanges.size == 1) error("Sin conexión") }
        )
        click("Registrar constantes")
        enterVitals()
        compose.onNodeWithText("72,5").assertExists()
        compose.onNodeWithText("120").assertExists()
        compose.onNodeWithText("80").assertExists()
        click("Reintentar")
        enterExchange()
        compose.onNodeWithText("100,5").assertExists()
        compose.onNodeWithText("Toma 1").assertExists()
        compose.onNodeWithText("Claro").assertExists()
        click("Reintentar")
        compose.onNodeWithText("Panel de Paciente").assertExists()
        compose.runOnIdle {
            assertEquals(2, daily.size)
            assertEquals(daily.first(), daily.last())
            assertEquals(2, exchanges.size)
            assertEquals(exchanges.first(), exchanges.last())
        }
    }
}
