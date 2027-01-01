package com.example.dialinkapp.screens.patient

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavHostController
import com.example.dialinkapp.R
import com.example.dialinkapp.data.Appointment
import com.example.dialinkapp.data.AppointmentDraft
import com.example.dialinkapp.data.AppointmentStatus
import com.example.dialinkapp.screens.appointments.AppointmentLoad
import com.example.dialinkapp.screens.appointments.AppointmentsState
import com.example.dialinkapp.screens.appointments.appointmentTime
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
    bell: Bell = Bell.LOADING, nextAppointment: AppointmentsState = AppointmentsState(),
    onReloadAppointment: () -> Unit = {}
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
        HomePatientContent(
            nextAppointment = nextAppointment,
            onReloadAppointment = onReloadAppointment,
            onOptionClick = ::openOption,
            exchangeSaved = exchangeSaved,
            modifier = Modifier.padding(paddingValues)
        )
    }
}

// Contenido sin navegación ni Firebase, para poder usarlo en previews
@Composable
internal fun HomePatientContent(
    nextAppointment: AppointmentsState,
    onReloadAppointment: () -> Unit,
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
            NextAppointmentCard(nextAppointment, onReloadAppointment) {
                onOptionClick(PATIENT_APPOINTMENTS_ROUTE)
            }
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
private fun NextAppointmentCard(state: AppointmentsState, onReload: () -> Unit, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val failed = state.load == AppointmentLoad.ERROR || state.load == AppointmentLoad.DENIED
    // Blanco sobre primary (#003D3B): contraste superior a 12:1
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.primary,
        contentColor = colors.onPrimary
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_calendar_month),
                    contentDescription = null,
                    modifier = Modifier.size(Dimensions.iconLarge)
                )
                Spacer(modifier = Modifier.width(Dimensions.spacingMedium))
                Text(
                    text = "Próxima cita",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
            }
            // TalkBack lee los datos juntos. Solo se anuncia el error, para no tapar la confirmación de guardado.
            Column(Modifier.semantics(mergeDescendants = true) {
                if (failed) liveRegion = LiveRegionMode.Polite
            }) {
                val appointment = state.detail
                when {
                    state.load == AppointmentLoad.LOADING -> Text("Consultando tu próxima cita…")
                    failed -> Text("No se ha podido consultar tu próxima cita.")
                    appointment == null -> Text("No tienes próximas citas.")
                    else -> {
                        val scheduledAt = appointment.details.scheduledAtMillis
                        val (date, time) = appointmentTime(scheduledAt).split(' ')
                        Text(timeLeft(scheduledAt, System.currentTimeMillis()),
                            style = MaterialTheme.typography.titleLarge)
                        Text("Fecha: $date")
                        Text("Hora: $time (Madrid)")
                        // El motivo completo se lee en el detalle
                        Text("Motivo: ${appointment.details.reason}", maxLines = 3,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Button(
                onClick = onOpen,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.onPrimary, contentColor = colors.primary
                )
            ) { Text("Ver mis citas") }
            OutlinedButton(
                onClick = onReload,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, colors.onPrimary),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onPrimary)
            ) { Text(if (failed) "Reintentar" else "Actualizar cita") }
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
            nextAppointment = AppointmentsState(AppointmentLoad.READY, detail = Appointment(
                "ficha", "cita", AppointmentDraft(1_893_492_000_000, "Revisión (dato ficticio)", "Sala 1"),
                AppointmentStatus.SCHEDULED, "", 0, "", 0, ""
            )),
            onReloadAppointment = {},
            onOptionClick = {}
        )
    }
}
