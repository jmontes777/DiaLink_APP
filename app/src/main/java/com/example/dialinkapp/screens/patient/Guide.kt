package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import com.example.dialinkapp.R
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
fun GuideScreen(navController: NavHostController) {
    Scaffold(
        topBar = {
            PatientSubScreenTopBar(title = "Guías y formación", onBack = { navController.popBackStack() })
        },
        bottomBar = {
            PatientBottomBar(navController = navController, currentRoute = PATIENT_GUIDE_ROUTE)
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        PatientPlaceholderContent(
            icon = R.drawable.ic_menu_book,
            title = "Materiales para cuidarte en casa",
            message = "Aquí encontrarás guías, vídeos y documentos sobre la diálisis peritoneal. " +
                "Todavía no están disponibles en la aplicación. Sigue las indicaciones de tu equipo sanitario.",
            modifier = Modifier.padding(paddingValues)
        )
    }
}

// Pantalla común para las secciones que todavía no están disponibles (Guías y Chat).
@Composable
internal fun PatientPlaceholderContent(icon: Int, title: String, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(Dimensions.iconExtraLarge)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { heading() }
        )
        InfoMessage(message)
    }
}

@Preview(name = "Guías", showBackground = true, widthDp = 360, heightDp = 640)
@Preview(name = "Guías - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun GuidePreview() {
    AppTheme {
        PatientPlaceholderContent(
            icon = R.drawable.ic_menu_book,
            title = "Materiales para cuidarte en casa",
            message = "Todavía no están disponibles en la aplicación."
        )
    }
}
