package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.dialinkapp.screens.patient.GuideDetailScreen
import com.example.dialinkapp.screens.patient.GuideScreen
import com.example.dialinkapp.screens.patient.PATIENT_GUIDE_DETAIL_ROUTE
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

// Recorrido listado - detalle - enlace sin Firebase ni conexión a Internet.
class GuideNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun guideOpensItsDetailAndReportsLinksThatFail() {
        val opened = mutableListOf<String>()
        var canOpen = false
        val links = object : UriHandler {
            override fun openUri(uri: String) {
                if (!canOpen) throw IllegalArgumentException("Sin aplicación")
                opened += uri
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides links) {
                AppTheme {
                    val nav = rememberNavController()
                    NavHost(nav, startDestination = "Guide") {
                        composable("Guide") { GuideScreen(nav) }
                        composable(
                            "$PATIENT_GUIDE_DETAIL_ROUTE/{guideId}",
                            arguments = listOf(navArgument("guideId") { type = NavType.StringType })
                        ) { GuideDetailScreen(nav, it.arguments?.getString("guideId")) }
                    }
                }
            }
        }
        fun find(text: String) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text, substring = true))
            compose.onNodeWithText(text, substring = true).assertIsDisplayed()
        }

        find("Diálisis peritoneal en casa")
        compose.onNodeWithText("Diálisis peritoneal en casa").performClick()
        find("Fases de un intercambio")
        find("Ver vídeo (se abre en YouTube)")
        compose.onNodeWithText("Ver vídeo (se abre en YouTube)", substring = true).performClick()
        find("No se ha podido abrir el enlace")

        canOpen = true
        find("Reintentar")
        compose.onNodeWithText("Reintentar").performClick()
        compose.onNodeWithText("No se ha podido abrir el enlace", substring = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("https://www.youtube.com/watch?v=wApGWLJOjbU"), opened) }

        compose.onNodeWithContentDescription("Volver").performClick()
        find("Posibles incidencias")
    }
}
