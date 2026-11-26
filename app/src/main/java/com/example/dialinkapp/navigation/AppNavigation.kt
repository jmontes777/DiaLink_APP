package com.example.dialinkapp.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.dialinkapp.AuthViewModel
import com.example.dialinkapp.screens.autentication.LoginPage
import com.example.dialinkapp.screens.autentication.SingUpPage
import com.example.dialinkapp.screens.patient.ChatScreen
import com.example.dialinkapp.screens.patient.GuideScreen
import com.example.dialinkapp.screens.patient.HistoryScreen
import com.example.dialinkapp.screens.patient.HomePatient
import com.example.dialinkapp.screens.patient.PrescriptionScreen
import com.example.dialinkapp.screens.patient.RecordLiquidScreen
import com.example.dialinkapp.screens.patient.RecordVitalSignsScreen

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val authViewModel: AuthViewModel = viewModel()

    NavHost(navController = navController, startDestination = "HomePaciente") {
        composable(route = "Login") { LoginPage(navController, authViewModel) }
        composable(route = "SingUp") { SingUpPage() }
        composable(route = "SignUpPage") { SingUpPage() }
        composable(route = "HomePaciente") { HomePatient(navController, authViewModel) }
        composable(route = "HomePatient") { HomePatient(navController, authViewModel) }
        composable(route = "RecordVitalSigns") { RecordVitalSignsScreen(navController) }
        composable(route = "RecordLiquid") { RecordLiquidScreen(navController) }
        composable(route = "Prescription") { PrescriptionScreen(navController) }
        composable(route = "History") { HistoryScreen(navController) }
        composable(route = "Guide") { GuideScreen(navController) }
        composable(route = "Chat") { ChatScreen(navController) }
    }
}
