package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.appointments.AppointmentDetail
import com.example.dialinkapp.screens.appointments.AppointmentList
import com.example.dialinkapp.screens.appointments.AppointmentLoad
import com.example.dialinkapp.screens.appointments.AppointmentPage
import com.example.dialinkapp.screens.appointments.AppointmentProgress
import com.example.dialinkapp.screens.appointments.AppointmentsState
import com.example.dialinkapp.screens.appointments.AppointmentsViewModel

internal const val PATIENT_APPOINTMENTS_ROUTE = "appointments"
private const val DAY_MILLIS = 86_400_000L

// El paciente no indica ninguna ficha: el repositorio la obtiene de su perfil.
internal fun patientReader(uid: String) = AppointmentsViewModel(uid, null, FirestoreRepo())

// Días de calendario en Madrid, aunque falten menos de 24 horas.
internal fun timeLeft(scheduledAt: Long, now: Long): String {
    if (scheduledAt < now) return "La hora prevista ya ha pasado"
    return when (val days = (pickerDay(scheduledAt) - pickerDay(now)) / DAY_MILLIS) {
        0L -> "Hoy"
        1L -> "Mañana"
        else -> "Faltan $days días"
    }
}

// Listado y detalle de solo lectura. El detalle es el mismo desde el listado y desde los avisos.
internal fun NavGraphBuilder.patientAppointmentScreens(
    nav: NavHostController,
    uid: String,
    notices: NotificationsViewModel,
    createReader: () -> AppointmentsViewModel = { patientReader(uid) }
) {
    composable(PATIENT_APPOINTMENTS_ROUTE) { entry ->
        val reader = viewModel<AppointmentsViewModel>(key = "appointments/$uid") { createReader() }
        val state by reader.state.observeAsState(AppointmentsState())
        LifecycleResumeEffect(reader) {
            reader.refresh()
            onPauseOrDispose { reader.clear() }
        }
        PatientAppointmentPage("Mis citas", state, { nav.popBackStack() }, reader::refresh) {
            AppointmentList(null, state, reader::selectFilter, reader::refresh, onOpen = { id ->
                if (nav.currentBackStackEntry == entry) {
                    nav.navigate(PATIENT_APPOINTMENT_ROUTE.replace("{appointmentId}", id))
                }
            })
        }
    }
    composable(
        PATIENT_APPOINTMENT_ROUTE,
        arguments = listOf(navArgument("appointmentId") { type = NavType.StringType })
    ) { entry ->
        val id = checkNotNull(entry.arguments?.getString("appointmentId"))
        // Solo se marca un aviso si el detalle se ha abierto desde la bandeja.
        val fromInbox = remember(entry) {
            nav.previousBackStackEntry?.destination?.route == NOTIFICATIONS_ROUTE
        }
        val reader = viewModel<AppointmentsViewModel>(key = "appointment/$uid") { createReader() }
        val state by reader.state.observeAsState(AppointmentsState())
        val load = { reader.openAppointment(id) }
        LifecycleResumeEffect(reader, id) {
            load()
            onPauseOrDispose { reader.clear() }
        }
        PatientAppointmentPage("Detalle de la cita", state, { nav.popBackStack() }, load) {
            val appointment = state.detail
            if (appointment == null) {
                AppointmentPage {
                    AppointmentProgress(state.load, load)
                    // Sin cita el aviso sigue pendiente y se puede repetir la consulta.
                    if (state.load == AppointmentLoad.READY) FormAction("Reintentar", onClick = load)
                }
            } else {
                AppointmentDetail(null, appointment, load) {
                    if (fromInbox) AppointmentNoticeFeedback(notices, state)
                }
            }
        }
    }
}

@Composable
private fun PatientAppointmentPage(
    title: String, state: AppointmentsState, onBack: () -> Unit, onRetry: () -> Unit,
    content: @Composable () -> Unit
) {
    Scaffold(topBar = { PatientSubScreenTopBar(title, onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (state.load == AppointmentLoad.DENIED) {
                AppointmentPage {
                    FormErrorText("No se ha podido comprobar tu acceso a las citas.")
                    FormAction("Reintentar", onClick = onRetry)
                }
            } else content()
        }
    }
}
