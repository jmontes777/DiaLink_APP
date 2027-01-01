package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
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
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.compose.rememberNavController
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.DailyRecordOption
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.screens.patient.ChatScreen
import com.example.dialinkapp.screens.patient.GuideDetailScreen
import com.example.dialinkapp.screens.patient.GuideScreen
import com.example.dialinkapp.screens.patient.HistoryDetailScreen
import com.example.dialinkapp.screens.patient.HistoryContent
import com.example.dialinkapp.screens.patient.HistoryState
import com.example.dialinkapp.screens.patient.HistoryScreen
import com.example.dialinkapp.screens.patient.HistoryViewModel
import com.example.dialinkapp.screens.patient.HomePatient
import com.example.dialinkapp.screens.patient.PrescriptionScreen
import com.example.dialinkapp.screens.patient.PrescriptionContent
import com.example.dialinkapp.screens.patient.RecordLiquidScreen
import com.example.dialinkapp.screens.patient.CurrentPrescriptionState
import com.example.dialinkapp.screens.patient.RecordLiquidViewModel
import com.example.dialinkapp.screens.patient.RecordVitalSignsScreen
import com.example.dialinkapp.screens.patient.RecordVitalSignsViewModel
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test

class PatientAccessibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun smallScreenKeepsControlsReachableAtAllFontScales() {
        var scale by mutableFloatStateOf(1f)
        var screen by mutableStateOf("home")
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                    DeviceConfigurationOverride.FontScale(scale)
            ) {
                AppTheme {
                    key(screen, scale) {
                        val nav = rememberNavController()
                        when (screen) {
                            "home" -> HomePatient(nav, {}, remember { SavedStateHandle() })
                            "vitals" -> RecordVitalSignsScreen(nav, remember { RecordVitalSignsViewModel {} })
                            "liquid" -> RecordLiquidScreen(nav, "sample", remember {
                                RecordLiquidViewModel(loadRecords = {
                                    listOf(DailyRecordOption("sample", 1797498000000L))
                                }) {}
                            }, CurrentPrescriptionState.Loaded(null), {})
                        }
                    }
                }
            }
        }

        for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
            compose.runOnIdle { scale = fontScale; screen = "home" }
            compose.onNodeWithContentDescription("Cerrar sesión")
                .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            for (label in listOf("Inicio", "Historial", "Guías", "Asistente automático")) {
                compose.onNode(hasText(label) and !hasAnyAncestor(hasScrollToIndexAction()))
                    .assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            }
            for (option in listOf("Registrar constantes", "Registrar líquido", "Asistente automático")) {
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(option))
                compose.onNode(hasText(option) and hasAnyAncestor(hasScrollToIndexAction()))
                    .assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            }
            for (form in listOf("vitals", "liquid")) {
                compose.runOnIdle { screen = form }
                compose.onNodeWithContentDescription("Volver")
                    .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                val date = if (form == "vitals") "medición" else "inicio"
                compose.onNodeWithText("Fecha de $date · Seleccionar fecha")
                    .performScrollTo().assertIsDisplayed().performClick()
                compose.onNodeWithText("Hoy").assertIsDisplayed().performClick()
                val control = if (form == "vitals") "Regular" else "Hora de fin · Seleccionar hora"
                compose.onNodeWithText(control).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                if (form == "liquid") {
                    compose.onNodeWithText("Consultar pauta vigente").performScrollTo()
                        .assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                    compose.onNodeWithText("Fecha y hora:", substring = true).performScrollTo().assertIsDisplayed()
                    compose.onNodeWithText(control).performScrollTo().performClick()
                    compose.onNodeWithText("Aceptar").assertIsDisplayed().performClick()
                } else {
                    compose.onNodeWithText(control).performClick().assertIsSelected()
                }
                val save = if (form == "vitals") "Guardar constantes" else "Guardar intercambio"
                compose.onNodeWithText(save).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(56.dp)
                compose.onNodeWithText(save).performClick()
                val error = if (form == "vitals") "Introduce tu peso" else "Introduce el volumen drenado"
                compose.onNodeWithText(error).performScrollTo().assertIsDisplayed()
            }
        }
    }

    @Test
    fun historyErrorHasOnlyOneRetryAction() {
        compose.setContent { AppTheme { HistoryContent(HistoryState.Error, {}, {}) } }
        compose.onNodeWithText("Actualizar historial").assertDoesNotExist()
        compose.onNodeWithText("Reintentar").assertIsDisplayed()
    }

    // Historial, evolución, detalle, prescripción, asistente y guías con datos ficticios en memoria (sin Firebase).
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun otherPatientScreensStayReadableAtAllFontScales() {
        val day = 24L * 60 * 60 * 1000
        val now = System.currentTimeMillis()
        val records = listOf(70.5 to 1L, 69.5 to 3L).map { (weight, daysAgo) ->
            DailyRecord("r$daysAgo", "DL-TEST", "ficticio", now - daysAgo * day, now - daysAgo * day,
                weight, 120, 80, "GOOD", "PENDING", null)
        }
        val exchanges = listOf(Exchange("x1", "DL-TEST", "ficticio", "r1", now - day, now - day,
            now - day + 600_000, 1, 2000.0, "CLEAR"))
        var scale by mutableFloatStateOf(1f)
        var screen by mutableStateOf("history")
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                    DeviceConfigurationOverride.FontScale(scale)
            ) {
                AppTheme {
                    key(screen, scale) {
                        val nav = rememberNavController()
                        val history = remember {
                            HistoryViewModel(loadRecords = { records }, loadExchanges = { exchanges })
                        }
                        when (screen) {
                            "history" -> HistoryScreen(nav, history)
                            "detail" -> HistoryDetailScreen(nav, "r1", history)
                            "prescription" -> PrescriptionScreen(onBack = { nav.popBackStack() }) { modifier ->
                                PrescriptionContent(null, {}, modifier, onReload = {})
                            }
                            "chat" -> ChatScreen(nav)
                            "guide" -> GuideScreen(nav)
                            "guideDetail" -> GuideDetailScreen(nav, "incidents")
                            "guideMissing" -> GuideDetailScreen(nav, "unknown")
                        }
                    }
                }
            }
        }
        fun findInList(text: String) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text, substring = true))
            compose.onNodeWithText(text, substring = true).assertIsDisplayed()
        }
        fun backIsReachable() = compose.onNodeWithContentDescription("Volver")
            .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

        for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
            compose.runOnIdle { scale = fontScale; screen = "history" }
            backIsReachable()
            findInList("Actualizar historial")
            compose.onNodeWithText("Actualizar historial").assertHeightIsAtLeast(56.dp)
            findInList("Peso: 70,5 kg")
            compose.onNodeWithText("Evolución").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
            compose.onNodeWithText("Periodo").assertIsDisplayed()
            findInList("Tensión arterial (mmHg)")
            findInList("Diastólica")
            findInList("No indican si los valores son normales")

            compose.runOnIdle { screen = "detail" }
            backIsReachable()
            findInList("Toma 1")
            findInList("No significa que los valores sean normales")

            compose.runOnIdle { screen = "prescription" }
            backIsReachable()
            compose.onNodeWithText("Abrir asistente automático").performScrollTo()
                .assertIsDisplayed().assertHeightIsAtLeast(56.dp)

            compose.runOnIdle { screen = "chat" }
            backIsReachable()
            findInList("Ningún profesional atiende esta conversación")
            findInList("Registrar un dato no es pedir ayuda")

            compose.runOnIdle { screen = "guide" }
            backIsReachable()
            for (title in listOf("Diálisis peritoneal en casa", "Higiene y cuidado del catéter",
                "Alimentación y hábitos saludables", "Posibles incidencias", "Vídeos y recursos")) {
                findInList(title)
            }

            compose.runOnIdle { screen = "guideDetail" }
            backIsReachable()
            findInList("DiaLinkApp no avisa a tu equipo")
            findInList("Registrar un dato no es pedir ayuda")
            findInList("Acude al hospital sin demora")
            findInList("El líquido drenado está turbio")
            findInList("Contacta de inmediato con tu unidad")
            findInList("No sustituye las indicaciones")
            findInList("No los apliques sin consultarlo")
            findInList("Posibles incidencias durante la diálisis peritoneal")
            compose.onNodeWithText("Posibles incidencias durante la diálisis peritoneal", substring = true)
                .assertHeightIsAtLeast(56.dp)
            findInList("Teléfono único de emergencias 112")

            compose.runOnIdle { screen = "guideMissing" }
            backIsReachable()
            findInList("No se ha encontrado esta guía")
        }
    }
}
