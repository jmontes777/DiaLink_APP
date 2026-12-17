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
import com.example.dialinkapp.data.DailyRecordOption
import com.example.dialinkapp.screens.patient.HomePatient
import com.example.dialinkapp.screens.patient.RecordLiquidScreen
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
                            })
                        }
                    }
                }
            }
        }

        for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
            compose.runOnIdle { scale = fontScale; screen = "home" }
            compose.onNodeWithContentDescription("Cerrar sesión")
                .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            for (option in listOf("Registrar constantes", "Registrar líquido", "Chat con enfermería")) {
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(option))
                compose.onNodeWithText(option).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            }
            for (form in listOf("vitals", "liquid")) {
                compose.runOnIdle { screen = form }
                compose.onNodeWithContentDescription("Volver")
                    .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                val control = if (form == "vitals") "Medio" else "Hora de fin · Seleccionar hora"
                compose.onNodeWithText(control).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                if (form == "liquid") {
                    compose.onNodeWithText("Fecha y hora").performScrollTo().assertIsDisplayed()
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
}
