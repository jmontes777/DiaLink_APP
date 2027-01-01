package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.dialinkapp.data.ASSISTANT_NOTICE
import com.example.dialinkapp.data.assistantQuestions
import com.example.dialinkapp.screens.patient.ChatScreen
import com.example.dialinkapp.screens.patient.GuideDetailScreen
import com.example.dialinkapp.screens.patient.HomePatient
import com.example.dialinkapp.screens.patient.PATIENT_CHAT_ROUTE
import com.example.dialinkapp.screens.patient.PATIENT_HOME_ROUTE
import com.example.dialinkapp.screens.patient.PrescriptionContent
import com.example.dialinkapp.screens.patient.PrescriptionScreen
import com.example.dialinkapp.screens.patient.openAssistantDestination
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class AssistantScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val list get() = compose.onNode(hasScrollToIndexAction())

    private fun click(label: String) {
        val button = hasText(label) and hasClickAction()
        list.performScrollToNode(button)
        compose.onNode(button).assertIsDisplayed().performClick()
    }

    private fun ask(id: String) {
        val entry = assistantQuestions.single { it.id == id }
        click(entry.category.title)
        click(entry.question)
        compose.onNodeWithText(entry.answer).assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun repeatedQuestionsRemainUntilResetAtDoubleFontSize() {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                    DeviceConfigurationOverride.FontScale(2f)
            ) {
                AppTheme { ChatScreen(rememberNavController()) }
            }
        }
        compose.onNode(hasText("Asistente automático") and hasClickAction()).assertIsSelected()
        ask("findGuides")
        click("Otra consulta")
        ask("appointmentDetails")
        click("Otra consulta")
        ask("findGuides")

        // Las tres respuestas ocupan filas distintas, incluso al repetir la misma pregunta.
        listOf("findGuides", "appointmentDetails", "findGuides").forEachIndexed { index, id ->
            list.performScrollToIndex(5 + index * 2)
            compose.onNodeWithText(assistantQuestions.single { it.id == id }.answer).assertIsDisplayed()
        }
        click("Reiniciar conversación")
        compose.onNodeWithText(ASSISTANT_NOTICE).assertIsDisplayed()
        list.performScrollToIndex(4)
        compose.onNodeWithText("Elige una categoría").assertIsDisplayed()
        compose.onNodeWithText("Tu pregunta").assertDoesNotExist()
    }

    @Test
    fun highlightedQuestionLeadsToTheIncidentGuide() {
        compose.setContent {
            AppTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = PATIENT_CHAT_ROUTE) {
                    composable(PATIENT_CHAT_ROUTE) { ChatScreen(nav) }
                    composable("GuideDetail/{guideId}") {
                        GuideDetailScreen(nav, it.arguments?.getString("guideId"))
                    }
                }
            }
        }
        val cloudy = assistantQuestions.single { it.id == "cloudyFluid" }
        click(cloudy.question)
        compose.onNodeWithText(cloudy.answer).assertIsDisplayed()
        click("Abrir guía de incidencias")
        list.performScrollToNode(hasText("Acude al hospital sin demora"))
        compose.onNodeWithText("Acude al hospital sin demora").assertIsDisplayed()
        compose.onNodeWithContentDescription("Volver").performClick()
        compose.onNodeWithText(ASSISTANT_NOTICE).assertIsDisplayed()
    }

    @Test
    fun liquidFormKeepsHomeAsItsParentAndReusesAnExistingDraft() {
        lateinit var nav: NavHostController
        compose.setContent {
            AppTheme {
                nav = rememberNavController()
                NavHost(nav, startDestination = PATIENT_HOME_ROUTE) {
                    composable(PATIENT_HOME_ROUTE) { HomePatient(nav, {}, it.savedStateHandle) }
                    composable(PATIENT_CHAT_ROUTE) { ChatScreen(nav) }
                    composable("Prescription") {}
                    composable(
                        "RecordLiquid?dailyRecordId={dailyRecordId}",
                        arguments = listOf(navArgument("dailyRecordId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        })
                    ) {}
                }
            }
        }
        compose.onNodeWithContentDescription("Abrir asistente automático").performClick()
        ask("recordExchange")
        click("Registrar líquido")
        compose.runOnIdle {
            assertEquals(PATIENT_HOME_ROUTE, nav.previousBackStackEntry?.destination?.route)
            assertNull(nav.currentBackStackEntry?.arguments?.getString("dailyRecordId"))
            nav.currentBackStackEntry!!.savedStateHandle["draft"] = "sample"
            nav.navigate("Prescription")
            nav.openAssistantDestination(PATIENT_CHAT_ROUTE)
        }
        ask("recordExchange")
        click("Registrar líquido")
        compose.runOnIdle {
            assertEquals("sample", nav.currentBackStackEntry?.savedStateHandle?.get<String>("draft"))
            assertEquals(PATIENT_HOME_ROUTE, nav.previousBackStackEntry?.destination?.route)
        }
    }

    @Test
    fun returningFromPrescriptionDoesNotStackAnotherAssistant() {
        lateinit var nav: NavHostController
        compose.setContent {
            AppTheme {
                nav = rememberNavController()
                NavHost(nav, startDestination = PATIENT_CHAT_ROUTE) {
                    composable(PATIENT_CHAT_ROUTE) { ChatScreen(nav) }
                    composable("Prescription") {
                        PrescriptionScreen(onBack = { nav.popBackStack() }) { modifier ->
                            PrescriptionContent(null, { nav.openAssistantDestination(PATIENT_CHAT_ROUTE) },
                                modifier, onReload = {})
                        }
                    }
                }
            }
        }
        ask("viewPrescription")
        click("Ver prescripción")
        compose.onNodeWithText("Abrir asistente automático").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(PATIENT_CHAT_ROUTE, nav.currentDestination?.route)
            assertNull(nav.previousBackStackEntry)
        }
    }
}
