package com.example.dialinkapp.navigation


import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.dialinkapp.AuthViewModel
import com.example.dialinkapp.screens.autentication.LoginPage
import com.example.dialinkapp.screens.autentication.SignUpPage
import com.example.dialinkapp.screens.nurse.HomeNurse
import com.example.dialinkapp.screens.doctor.HomeDoctor
import com.example.dialinkapp.screens.patient.HomePatient

@Composable
fun AppNavigation(authViewModel: AuthViewModel) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "LoginPage") {
        composable(route = "LoginPage") { LoginPage(navController, authViewModel) }
        composable(route = "SignUpPage") { SignUpPage(navController, authViewModel) }
        composable(route = "HomePatient") { HomePatient(navController, authViewModel) }
        composable(route = "HomeDoctor") { HomeDoctor(navController, authViewModel) }
        composable(route = "HomeNurse") { HomeNurse(navController, authViewModel) }
    }
    }
}