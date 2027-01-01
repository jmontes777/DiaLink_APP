package com.example.dialinkapp.screens.patient

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavHostController
import com.example.dialinkapp.R
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions

// Acceso rápido del panel del paciente
data class PatientOption(
    val title: String,
    @DrawableRes val iconRes: Int,
    val route: String
)

// Accesos del panel principal según los Moqups (figura 4.3 de la memoria)
private val patientOptions = listOf(
    PatientOption("Registrar constantes", R.drawable.ic_monitor_heart, "RecordVitalSigns"),
    PatientOption("Registrar líquido", R.drawable.ic_water_drop, "RecordLiquid"),
    PatientOption("Ver prescripción", R.drawable.ic_prescriptions, "Prescription"),
    PatientOption("Ver historial", R.drawable.ic_history, PATIENT_HISTORY_ROUTE),
    PatientOption("Guías y formación", R.drawable.ic_menu_book, PATIENT_GUIDE_ROUTE),
    PatientOption("Asistente automático", R.drawable.ic_chat_info, PATIENT_CHAT_ROUTE)
)

// Altura mínima de los botones de la cuadrícula; crecen si el texto lo necesita
private val optionMinHeight = 120.dp
internal const val EXCHANGE_SAVED = "exchangeSaved"

@Composable
private fun useSingleColumn(): Boolean =
    LocalWindowInfo.current.containerDpSize.width < 360.dp * LocalDensity.current.fontScale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomePatient(
    navController: NavHostController, onSignOut: () -> Unit, savedState: SavedStateHandle,
    bell: Bell = Bell.LOADING
) {
    val exchangeSaved by savedState.getLiveData(EXCHANGE_SAVED, false).observeAsState(false)
    fun openOption(route: String) {
        if (navController.currentDestination?.route != PATIENT_HOME_ROUTE) return
        savedState[EXCHANGE_SAVED] = false
        navController.navigate(route) { launchSingleTop = true }
    }

    Scaffold(
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets)
                        .padding(start = Dimensions.screenPadding, end = Dimensions.spacingExtraSmall)
                        .heightIn(min = Dimensions.textFieldHeight),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(vertical = Dimensions.spacingSmall)) {
                        if (!useSingleColumn()) {
                            Text(
                                text = "¡Hola!",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Panel de Paciente",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    NotificationBell(bell) { openOption(NOTIFICATIONS_ROUTE) }
                    IconButton(
                        onClick = { openOption(PATIENT_CHAT_ROUTE) },
                        modifier = Modifier.size(Dimensions.minTouchTarget)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_chat_info),
                            contentDescription = "Abrir asistente automático"
                        )
                    }
                    IconButton(onClick = onSignOut, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_logout),
                            contentDescription = "Cerrar sesión"
                        )
                    }
                }
            }
        },
        bottomBar = {
            PatientBottomBar(navController, PATIENT_HOME_ROUTE, onNavigate = ::openOption)
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        // La próxima cita queda pendiente hasta que exista su modelo en Firestore
        HomePatientContent(
            nextAppointment = null,
            onOptionClick = ::openOption,
            exchangeSaved = exchangeSaved,
            modifier = Modifier.padding(paddingValues)
        )
    }
}

// Contenido sin navegación ni Firebase, para poder usarlo en previews
@Composable
fun HomePatientContent(
    nextAppointment: String?,
    onOptionClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    exchangeSaved: Boolean = false
) {
    val columns = if (useSingleColumn()) 1 else 2
    val grid = rememberLazyGridState()
    // El paciente puede haber abierto el formulario desde una posición desplazada.
    LaunchedEffect(exchangeSaved) {
        if (exchangeSaved) grid.scrollToItem(0)
    }

    LazyVerticalGrid(
        state = grid,
        columns = GridCells.Fixed(columns),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        if (exchangeSaved) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SaveConfirmation("Intercambio guardado. Queda pendiente de revisión por enfermería.")
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            NextAppointmentCard(nextAppointment = nextAppointment)
        }
        items(patientOptions) { option ->
            PatientOptionButton(option = option, onClick = { onOptionClick(option.route) })
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            IncidentButton()
        }
    }
}

@Composable
private fun NextAppointmentCard(nextAppointment: String?) {
    // Blanco sobre primary (#003D3B): contraste superior a 12:1
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Row(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_calendar_month),
                contentDescription = null,
                modifier = Modifier.size(Dimensions.iconLarge)
            )
            Spacer(modifier = Modifier.width(Dimensions.spacingMedium))
            Column {
                Text(
                    text = "Próxima cita",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = nextAppointment ?: "Aún no disponible en la app",
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
    }
}

@Composable
private fun PatientOptionButton(option: PatientOption, onClick: () -> Unit) {
    // Blanco sobre primaryContainer (#187976): contraste aproximado de 5,2:1
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = optionMinHeight),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = Dimensions.cardElevation)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = optionMinHeight)
                .padding(Dimensions.spacingMedium),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(option.iconRes),
                // Decorativo: el texto ya describe la opción
                contentDescription = null,
                modifier = Modifier.size(Dimensions.iconLarge)
            )
            Spacer(modifier = Modifier.size(Dimensions.spacingSmall))
            Text(
                text = option.title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun IncidentButton() {
    // Las incidencias aún no tienen pantalla ni datos: el botón se muestra desactivado
    // TalkBack lee el botón y el aviso juntos: «Notificar incidencia, disponible próximamente, desactivado».
    Column(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Button(
            onClick = {},
            enabled = false,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Dimensions.buttonHeight),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            )
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_warning),
                contentDescription = null,
                modifier = Modifier.size(Dimensions.iconMedium)
            )
            Spacer(modifier = Modifier.width(Dimensions.spacingSmall))
            Text(text = "Notificar incidencia", style = MaterialTheme.typography.titleMedium)
        }
        Text(
            text = "Disponible próximamente",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Dimensions.spacingExtraSmall)
        )
    }
}

@Preview(name = "Panel del paciente", showBackground = true, widthDp = 360, heightDp = 800)
@Preview(name = "Panel del paciente - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun HomePatientContentPreview() {
    AppTheme {
        // Dato ficticio solo para la vista previa
        HomePatientContent(
            nextAppointment = "Faltan 12 días (dato ficticio)",
            onOptionClick = {}
        )
    }
}
