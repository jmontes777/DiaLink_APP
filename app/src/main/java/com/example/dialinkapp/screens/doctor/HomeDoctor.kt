package com.example.dialinkapp.screens.doctor

import androidx.compose.runtime.Composable
import com.example.dialinkapp.screens.ProfessionalHome

@Composable
fun HomeDoctor(onSignOut: () -> Unit) {
    ProfessionalHome(title = "Panel de Nefrología", onSignOut = onSignOut)
}

