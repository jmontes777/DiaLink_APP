package com.example.dialinkapp.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.NavType
import com.example.dialinkapp.AuthState
import com.example.dialinkapp.AuthViewModel
import com.example.dialinkapp.UserRole
import com.example.dialinkapp.screens.authentication.LoginPage
import com.example.dialinkapp.screens.authentication.SignUpPage
import com.example.dialinkapp.screens.doctor.HomeDoctor
import com.example.dialinkapp.screens.nurse.HomeNurse
import com.example.dialinkapp.screens.patient.ChatScreen
import com.example.dialinkapp.screens.patient.GuideScreen
import com.example.dialinkapp.screens.patient.HistoryScreen
import com.example.dialinkapp.screens.patient.HomePatient
import com.example.dialinkapp.screens.patient.PATIENT_HOME_ROUTE
import com.example.dialinkapp.screens.patient.PrescriptionScreen
import com.example.dialinkapp.screens.patient.RecordLiquidScreen
import com.example.dialinkapp.screens.patient.RecordVitalSignsScreen

private const val LOGIN = "Login"
private const val ACTIVATION = "SignUpPage"
private const val HOME_NURSE = "HomeNurse"
private const val HOME_DOCTOR = "HomeDoctor"

@Composable
fun AppNavigation(authViewModel: AuthViewModel = viewModel()) {
    val state = authViewModel.authState.observeAsState(AuthState.Loading)
    val session = state.value as? AuthState.Authenticated
    val role = session?.role
    val startDestination = when (role) {
        null -> LOGIN
        UserRole.PATIENT -> PATIENT_HOME_ROUTE
        UserRole.NURSE -> HOME_NURSE
        UserRole.NEPHROLOGIST -> HOME_DOCTOR
    }

    // Al cambiar de sesión o rol se crea otro controlador y se descarta la pila anterior.
    key(session?.uid, role) {
        val navController = rememberNavController()
        NavHost(navController = navController, startDestination = startDestination) {
            when (role) {
                null -> {
                    composable(LOGIN) {
                        LoginPage(
                            authState = state.value,
                            onLogin = authViewModel::login,
                            onActivateAccount = {
                                navController.navigate(ACTIVATION) { launchSingleTop = true }
                            }
                        )
                    }
                    composable(ACTIVATION) {
                        SignUpPage(onBack = { navController.popBackStack() })
                    }
                }
                UserRole.PATIENT -> {
                    composable(PATIENT_HOME_ROUTE) { entry ->
                        HomePatient(navController, authViewModel::signOut, entry.savedStateHandle)
                    }
                    composable("RecordVitalSigns") { RecordVitalSignsScreen(navController) }
                    composable(
                        "RecordLiquid?dailyRecordId={dailyRecordId}",
                        arguments = listOf(navArgument("dailyRecordId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        })
                    ) { entry ->
                        RecordLiquidScreen(navController, entry.arguments?.getString("dailyRecordId"))
                    }
                    composable("Prescription") { PrescriptionScreen(navController) }
                    composable("History") { HistoryScreen(navController) }
                    composable("Guide") { GuideScreen(navController) }
                    composable("Chat") { ChatScreen(navController) }
                }
                UserRole.NURSE -> composable(HOME_NURSE) { HomeNurse(authViewModel::signOut) }
                UserRole.NEPHROLOGIST -> composable(HOME_DOCTOR) { HomeDoctor(authViewModel::signOut) }
            }
        }
    }
}
