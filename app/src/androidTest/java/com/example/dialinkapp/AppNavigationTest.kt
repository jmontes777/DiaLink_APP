package com.example.dialinkapp

import com.example.dialinkapp.repository.ActivationStatus

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.dialinkapp.navigation.AppNavigation
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun patientStackIsDiscardedOnSignOut() {
        val session = FakeSession(UserRole.PATIENT)
        lateinit var model: AuthViewModel
        var backAtPublicRoot = 0
        compose.runOnUiThread {
            model = AuthViewModel { session }
            compose.activity.onBackPressedDispatcher.addCallback(object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    backAtPublicRoot++
                }
            })
        }
        compose.setContent { AppTheme { AppNavigation(model) } }

        compose.onNodeWithText("Panel de Paciente").assertExists()
        compose.onNodeWithText("Mis pacientes").assertDoesNotExist()
        compose.onNodeWithText("Registrar constantes").performClick()
        compose.onNodeWithText("Registro de constantes").assertExists()

        compose.runOnIdle { model.signOut() }
        compose.onNodeWithText("Iniciar sesión").assertExists()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Registro de constantes").assertDoesNotExist()
        compose.onNodeWithText("Panel de Paciente").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, backAtPublicRoot) }
    }

    @Test
    fun nursePanelHasSignOutAction() =
        assertProfessionalPanel(UserRole.NURSE, "Panel de Enfermería")

    @Test
    fun doctorPanelHasSignOutAction() =
        assertProfessionalPanel(UserRole.NEPHROLOGIST, "Panel de Nefrología")

    private fun assertProfessionalPanel(role: UserRole, title: String) {
        val session = FakeSession(role)
        val model = compose.runOnUiThread { AuthViewModel { session } }
        compose.setContent { AppTheme { AppNavigation(model) } }

        compose.onNodeWithText(title).assertExists()
        compose.onNodeWithText("Panel de Paciente").assertDoesNotExist()
        if (role == UserRole.NURSE) {
            compose.onNodeWithContentDescription("Cerrar sesión").performClick()
        } else {
            compose.onNodeWithText("Cerrar sesión").performClick()
        }
        compose.onNodeWithText("Iniciar sesión").assertExists()
        compose.onNodeWithText(title).assertDoesNotExist()
    }

    private class FakeSession(private val role: UserRole) : AuthSession {
        override var uid: String? = "uid-de-prueba"

        override suspend fun signIn(email: String, password: String): String? {
            error("La prueba empieza con una sesión de prueba restaurada.")
        }

        override suspend fun readVerifiedProfile(uid: String): Map<String, Any> =
            mapOf("role" to role.name, "active" to true)

        override suspend fun activationStatus(uid: String, complete: Boolean): ActivationStatus =
            error("Perfil de prueba ya activo")
        override suspend fun refresh(uid: String) = Unit
        override suspend fun sendVerification(uid: String) = Unit

        override fun signOut() {
            uid = null
        }
    }
}
