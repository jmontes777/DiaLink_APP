package com.example.dialinkapp.screens.authentication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
fun SignUpPage(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Activar mi cuenta", style = MaterialTheme.typography.headlineMedium)
        Text("La activación de cuentas todavía no está disponible.")
        Button(
            onClick = onBack,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.heightIn(min = Dimensions.buttonHeight)
        ) {
            Text("Volver al inicio de sesión")
        }
    }
}
