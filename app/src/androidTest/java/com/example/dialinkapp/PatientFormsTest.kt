package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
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
import com.example.dialinkapp.screens.patient.CurrentPrescriptionState
import com.example.dialinkapp.screens.patient.HomePatient
import com.example.dialinkapp.screens.patient.OrificeStatus
import com.example.dialinkapp.screens.patient.PATIENT_HOME_ROUTE
import com.example.dialinkapp.screens.patient.RecordLiquidScreen
import com.example.dialinkapp.screens.patient.RecordLiquidViewModel
import com.example.dialinkapp.screens.patient.RecordVitalSignsScreen
import com.example.dialinkapp.screens.patient.RecordVitalSignsViewModel
import com.example.dialinkapp.screens.patient.SAVE_ERROR_MESSAGE
import com.example.dialinkapp.screens.patient.recordLabel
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
    private lateinit var focus: FocusManager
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
                focus = LocalFocusManager.current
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
                        RecordLiquidScreen(nav, entry.arguments?.getString("dailyRecordId"), liquid,
                            CurrentPrescriptionState.Loaded(null), {})
                    }
                }
            }
        }
    }

    private fun click(label: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    // El teclado y el diálogo de hora pueden cambiar el área visible tras el primer desplazamiento.
    private fun submit(label: String) {
        val button = compose.onNodeWithText(label)
        compose.waitUntil(5_000) {
            runCatching { button.performScrollTo().assertIsDisplayed().assertIsEnabled() }.isSuccess
        }
        button.assertIsDisplayed().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun awaitText(label: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(label).assertExists()
    }

    private fun checkDateTime(label: String, millis: Long) {
        val (date, time) = recordLabel(millis).split(" · ")
        compose.onNodeWithText("Fecha de $label · $date").assertExists()
        compose.onNodeWithText("Hora de $label · " + time.take(5)).assertExists()
    }

    private fun selectTime(label: String) {
        click("Hora de $label · Seleccionar hora")
        // Los dos diálogos tienen «Aceptar». Esperar al contenido exclusivo del de hora.
        awaitText("Usar teclado")
        compose.onNodeWithText("Aceptar").assertIsDisplayed().assertIsEnabled().performClick()
        awaitText("Hora de $label · 00:00")
    }

    private fun enterVitals() {
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performScrollTo().performTextInput("72,5")
        fields[1].performScrollTo().performTextInput("120")
        fields[2].performScrollTo().performTextInput("80")
        // Evitar que Android restaure el teclado al cerrar los selectores y desplace el formulario.
        compose.runOnIdle { focus.clearFocus() }
        click("Bien")
        click("Fecha de medición · Seleccionar fecha")
        compose.onNodeWithText("Hoy").performClick()
        selectTime("medición")
        submit("Guardar constantes")
    }

    private fun enterExchange() {
        for (label in listOf("inicio", "fin")) {
            click("Fecha de $label · Seleccionar fecha")
            compose.onNodeWithText("Hoy").performClick()
            selectTime(label)
        }
        compose.onNodeWithText("Toma").performScrollTo().performTextInput("1")
        compose.onNodeWithText("Volumen").performScrollTo().performTextInput("100,5")
        click("Aspecto")
        compose.onNodeWithText("Claro").performClick()
        submit("Guardar intercambio")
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
        awaitText("Horario del intercambio")
        compose.runOnIdle {
            assertEquals(daily.single().id, nav.currentBackStackEntry?.arguments?.getString("dailyRecordId"))
        }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Panel de Paciente").assertExists()
        click("Registrar líquido")
        compose.onNodeWithText("Constantes guardadas.", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Horario del intercambio").assertDoesNotExist()
        click("Fecha de constantes · Seleccionar fecha")
        compose.onNodeWithText("Hoy").performClick()
        click("Fecha y hora")
        compose.onNodeWithText(recordLabel(daily.single().recordedAtMillis) + " · 1").performClick()
        compose.onNodeWithText("Horario del intercambio").assertExists()
        compose.onNodeWithContentDescription("Volver").performClick()
        compose.runOnIdle {
            assertEquals(1, daily.size)
            assertEquals(0, exchanges.size)
            assertEquals(PATIENT_HOME_ROUTE, nav.currentDestination?.route)
        }
    }

    @Test
    fun directEntryFiltersByMadridDayAndNeverSelectsASingleMatch() {
        val today = System.currentTimeMillis()
        daily += DailyRecordData(70.0, 120, 80, OrificeStatus.GOOD, null, "older", today - 172800000L)
        daily += DailyRecordData(71.0, 120, 80, OrificeStatus.GOOD, null, "today", today)
        start()
        click("Registrar líquido")
        compose.onNodeWithText("Fecha y hora").assertDoesNotExist()
        click("Fecha de constantes · Seleccionar fecha")
        compose.onNodeWithText("Hoy").performClick()
        compose.onNodeWithText("Horario del intercambio").assertDoesNotExist()
        click("Fecha y hora")
        compose.onNodeWithText(recordLabel(daily.first().recordedAtMillis), substring = true).assertDoesNotExist()
        compose.onNodeWithText(recordLabel(today) + " · 1").performClick()
        enterExchange()
        compose.runOnIdle { assertEquals("today", exchanges.single().dailyRecordId) }
    }

    @Test
    fun failedSavesKeepValuesAndRetryTheSameSubmission() {
        start(
            saveDaily = { daily += it; if (daily.size == 1) error("Sin conexión") },
            saveExchange = { exchanges += it; if (exchanges.size == 1) error("Sin conexión") }
        )
        click("Registrar constantes")
        enterVitals()
        awaitText(SAVE_ERROR_MESSAGE)
        val firstDaily = compose.runOnIdle { daily.single() }
        checkDateTime("medición", firstDaily.recordedAtMillis)
        compose.onNodeWithText("72,5").assertExists()
        compose.onNodeWithText("120").assertExists()
        compose.onNodeWithText("80").assertExists()
        submit("Reintentar")
        awaitText("Horario del intercambio")
        compose.runOnIdle {
            assertEquals(2, daily.size)
            assertEquals(firstDaily.id, daily.last().id)
        }
        enterExchange()
        awaitText(SAVE_ERROR_MESSAGE)
        val firstExchange = compose.runOnIdle { exchanges.single() }
        assertEquals(firstDaily.id, firstExchange.dailyRecordId)
        checkDateTime("inicio", firstExchange.startedAtMillis)
        checkDateTime("fin", firstExchange.endedAtMillis)
        compose.onNodeWithText("100,5").assertExists()
        compose.onNodeWithText("Toma").assertTextContains("1")
        compose.onNodeWithText("Claro").assertExists()
        submit("Reintentar")
        awaitText("Panel de Paciente")
        compose.runOnIdle {
            assertEquals(2, daily.size)
            assertEquals(daily.first(), daily.last())
            assertEquals(2, exchanges.size)
            assertEquals(firstExchange.id, exchanges.last().id)
            assertEquals(exchanges.first(), exchanges.last())
        }
    }
}
