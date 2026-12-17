package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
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
    NavigationBar {
        PatientBarItem(
            label = "Inicio",
            // Provisional: falta añadir ic_home.xml (Material Symbols Rounded) en res/drawable
            icon = rememberVectorPainter(Icons.Rounded.Home),
            route = PATIENT_HOME_ROUTE,
            currentRoute = currentRoute,
            onNavigate = onNavigate
        )
        PatientBarItem(
            label = "Historial",
            icon = painterResource(R.drawable.ic_monitoring),
            route = PATIENT_HISTORY_ROUTE,
            currentRoute = currentRoute,
            onNavigate = onNavigate
        )
        PatientBarItem(
            label = "Guías",
            icon = painterResource(R.drawable.ic_menu_book),
            route = PATIENT_GUIDE_ROUTE,
            currentRoute = currentRoute,
            onNavigate = onNavigate
        )
        PatientBarItem(
            label = "Chat",
            icon = painterResource(R.drawable.ic_chat_info),
            route = PATIENT_CHAT_ROUTE,
            currentRoute = currentRoute,
            onNavigate = onNavigate
        )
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
    // Si las cuatro etiquetas no caben, cada icono conserva su nombre para TalkBack.
    val showLabel = LocalWindowInfo.current.containerDpSize.width >= 300.dp * LocalDensity.current.fontScale
    NavigationBarItem(
        selected = route == currentRoute,
        onClick = {
            if (route != currentRoute) {
                onNavigate(route)
            }
        },
        icon = { Icon(painter = icon, contentDescription = if (showLabel) null else label) },
        label = if (showLabel) {
            { Text(text = label, style = MaterialTheme.typography.labelMedium) }
        } else null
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
