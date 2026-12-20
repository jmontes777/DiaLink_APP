package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import com.example.dialinkapp.R

@Composable
fun ChatScreen(navController: NavHostController) {
    Scaffold(
        topBar = {
            PatientSubScreenTopBar(title = "Chat con enfermería", onBack = { navController.popBackStack() })
        },
        bottomBar = {
            PatientBottomBar(navController = navController, currentRoute = PATIENT_CHAT_ROUTE)
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        // El chat necesita su modelo en Firestore, que se coordinará con Javier.
        PatientPlaceholderContent(
            icon = R.drawable.ic_chat_info,
            title = "Habla con tu equipo de enfermería",
            message = "El chat todavía no está disponible en la aplicación. Si tienes dudas, " +
                "contacta con tu equipo sanitario por los medios habituales.",
            modifier = Modifier.padding(paddingValues)
        )
    }
}
