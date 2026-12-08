package com.example.dialinkapp.screens.nurse

import androidx.compose.runtime.Composable
import com.example.dialinkapp.screens.ProfessionalHome

@Composable
fun HomeNurse(onSignOut: () -> Unit) {
    ProfessionalHome(title = "Panel de Enfermería", onSignOut = onSignOut)
}

