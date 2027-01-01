package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.dialinkapp.R

// Rutas del paciente; deben coincidir con las registradas en AppNavigation.kt
const val PATIENT_HOME_ROUTE = "HomePatient"
const val PATIENT_HISTORY_ROUTE = "History"
const val PATIENT_GUIDE_ROUTE = "Guide"
const val PATIENT_CHAT_ROUTE = "Chat"

// Barra de navegación inferior común a las pantallas principales del paciente
@Composable
fun PatientBottomBar(
    navController: NavHostController,
    currentRoute: String,
    onNavigate: (String) -> Unit = { navigateFromBar(navController, it) }
) {
    val items = listOf(
        Triple("Inicio", rememberVectorPainter(Icons.Rounded.Home), PATIENT_HOME_ROUTE),
        Triple("Historial", painterResource(R.drawable.ic_history), PATIENT_HISTORY_ROUTE),
        Triple("Guías", painterResource(R.drawable.ic_menu_book), PATIENT_GUIDE_ROUTE),
        Triple("Asistente automático", painterResource(R.drawable.ic_chat_info), PATIENT_CHAT_ROUTE)
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 440.dp * LocalDensity.current.fontScale) 2 else 4
        NavigationBar {
            Column {
                items.chunked(columns).forEach { group ->
                    Row(Modifier.fillMaxWidth()) {
                        group.forEach { (label, icon, route) ->
                            PatientBarItem(label, icon, route, currentRoute, onNavigate)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.PatientBarItem(
    label: String,
    icon: Painter,
    route: String,
    currentRoute: String,
    onNavigate: (String) -> Unit
) {
    NavigationBarItem(
        selected = route == currentRoute,
        onClick = {
            if (route != currentRoute) {
                onNavigate(route)
            }
        },
        icon = { Icon(painter = icon, contentDescription = null) },
        label = { Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center) }
    )
}

// Vuelve a Inicio o abre el destino sin acumular pantallas en la pila
private fun navigateFromBar(navController: NavHostController, route: String) {
    if (route == PATIENT_HOME_ROUTE) {
        navController.popBackStack(PATIENT_HOME_ROUTE, inclusive = false)
    } else {
        navController.navigate(route) {
            popUpTo(PATIENT_HOME_ROUTE)
            launchSingleTop = true
        }
    }
}
