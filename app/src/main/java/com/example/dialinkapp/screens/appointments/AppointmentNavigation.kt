package com.example.dialinkapp.screens.appointments

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.example.dialinkapp.data.*
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.patient.FormAction

private const val LIST = "appointments"
private const val DETAIL = "appointment"
private const val NEW = "newAppointment"
private const val EDIT = "editAppointment"
private val readRoutes = listOf(LIST, DETAIL)
internal val appointmentRoutes = readRoutes + listOf(NEW, EDIT)

internal fun NavHostController.showAppointments(id: String) {
    navigate("$LIST/${Uri.encode(id)}") { launchSingleTop = true }
}

internal fun NavHostController.scheduleAppointment(id: String) {
    navigate("$NEW/${Uri.encode(id)}") { launchSingleTop = true }
}

internal fun NavGraphBuilder.appointmentScreens(
    nav: NavHostController,
    uid: String,
    createEditor: ((String) -> AppointmentEditorViewModel)? = null,
    createReader: (String) -> AppointmentsViewModel = {
        AppointmentsViewModel(uid, it, if (createEditor == null) FirestoreRepo() else FirestoreRepo(uid))
    },
    withPatient: @Composable (String, @Composable (AssignedPatient) -> Unit) -> Unit
) {
    val routes = if (createEditor == null) readRoutes else appointmentRoutes
    for (route in routes) {
        val path = "$route/{patientId}" + if (route == LIST || route == NEW) "" else "/{appointmentId}"
        composable(path) { entry ->
            val id = checkNotNull(entry.arguments?.getString("patientId"))
            withPatient(id) screen@{ patient ->
                val name = "${patient.name} ${patient.surname}"
                val label = if (createEditor == null) name else "$name · Ficha $id"
                val encoded = Uri.encode(id)
                val appointmentId = entry.arguments?.getString("appointmentId")
                val reader = viewModel<AppointmentsViewModel>(key = "read:$uid:$id") {
                    createReader(id)
                }
                val data by reader.state.observeAsState(AppointmentsState())
                fun load() {
                    if (route == LIST) reader.refresh()
                    if (appointmentId != null) reader.openAppointment(appointmentId)
                }
                if (createEditor == null) {
                    LifecycleResumeEffect(reader) {
                        load()
                        onPauseOrDispose { reader.clear() }
                    }
                } else {
                    DisposableEffect(reader) {
                        load()
                        onDispose { reader.clear() }
                    }
                }
                if (route == LIST) {
                    AppointmentList(label, data, reader::selectFilter, reader::refresh,
                        { nav.navigate("$DETAIL/$encoded/$it") { launchSingleTop = true } },
                        onCreate = if (createEditor == null) null else ({ nav.scheduleAppointment(id) }))
                    return@screen
                }
                if (createEditor == null) {
                    val retry = { reader.openAppointment(checkNotNull(appointmentId)) }
                    val appointment = data.detail
                    if (appointment == null) AppointmentPage { AppointmentProgress(data.load, retry) }
                    else AppointmentDetail(label, appointment, retry)
                    return@screen
                }
                val editor = viewModel<AppointmentEditorViewModel>(key = "edit:$uid:$id") {
                    createEditor(id)
                }
                val saved by entry.savedStateHandle.getLiveData("saved", false).observeAsState(false)
                DoctorAppointment(label, route == DETAIL, appointmentId, saved, reader, editor,
                    onModify = { nav.navigate("$EDIT/$encoded/$appointmentId") { launchSingleTop = true } },
                    onDetail = { target, success ->
                        if (nav.currentBackStackEntry == entry) {
                            nav.navigate("$DETAIL/$encoded/$target") {
                                // Sustituir formulario y detalle previo para volver al listado o a la incidencia.
                                popUpTo(if (route == EDIT) "$DETAIL/{patientId}/{appointmentId}" else path) {
                                    inclusive = true
                                }
                            }
                            nav.currentBackStackEntry?.savedStateHandle?.set("saved", success)
                        }
                    })
            }
        }
    }
}

@Composable
internal fun DoctorAppointment(
    patient: String,
    detail: Boolean,
    appointmentId: String?,
    saved: Boolean,
    reader: AppointmentsViewModel,
    editor: AppointmentEditorViewModel,
    onModify: () -> Unit,
    onDetail: (String, Boolean) -> Unit
) {
    val data by reader.state.observeAsState(AppointmentsState())
    val state by editor.state.observeAsState(AppointmentEditorState())
    val appointment = data.detail
    BackHandler(state.step == AppointmentStep.REVIEW) { editor.dismissReview() }
    BackHandler(state.step == AppointmentStep.SAVING) { }
    if (data.load == AppointmentLoad.DENIED || state.step == AppointmentStep.DENIED) {
        LaunchedEffect(Unit) {
            editor.denied()
            reader.clear()
        }
        AppointmentPage { AppointmentProgress(AppointmentLoad.DENIED) {} }
        return
    }
    when (state.step) {
        AppointmentStep.DENIED -> return
        AppointmentStep.SAVED -> LaunchedEffect(Unit) { onDetail(checkNotNull(state.request).appointmentId, true) }
        AppointmentStep.SAVING -> AppointmentPage { Text("Guardando cita…") }
        AppointmentStep.RETRY -> AppointmentPage {
            AppointmentHeading("Guardado sin confirmar", patient)
            Text("No se pudo confirmar el resultado. Reintenta la misma operación antes de hacer otro cambio.")
            AppointmentSummary(checkNotNull(state.request).details)
            AppointmentButton("Reintentar", editor::retry)
        }
        AppointmentStep.REVIEW -> AppointmentReview(patient, state, { editor.confirm() }, editor::dismissReview)
        AppointmentStep.CONFLICT -> {
            val id = checkNotNull(state.request).appointmentId
            LaunchedEffect(id) { reader.openAppointment(id) }
            AppointmentPage {
                AppointmentHeading("La cita ha cambiado", patient)
                Text("Comprueba la versión actual. No sabemos si tu operación llegó a guardarse.")
                if (appointment == null) {
                    AppointmentProgress(data.load) { reader.openAppointment(id) }
                } else {
                    AppointmentSummary(appointment.details, appointment.status)
                    if (state.action == AppointmentAction.UPDATE || state.action == AppointmentAction.CREATE) {
                        Text("Tu borrador")
                        AppointmentSummary(checkNotNull(state.request).details)
                    }
                    if (state.action == AppointmentAction.UPDATE && appointment.canEdit()) {
                        FormAction("Revisar mi borrador") { editor.resumeDraft(appointment) }
                    }
                    FormAction("Ver detalle actual") { onDetail(id, false) }
                }
            }
        }
        AppointmentStep.EDIT -> when {
            appointmentId == null -> AppointmentFields(patient, state, editor::change) { editor.review() }
            appointment == null -> AppointmentPage {
                AppointmentProgress(data.load) { reader.openAppointment(appointmentId) }
            }
            detail -> AppointmentDetail(patient, appointment, { reader.openAppointment(appointmentId) },
                if (saved) "Operación confirmada. Se muestra la cita actual." else null) {
                if (appointment.status == AppointmentStatus.SCHEDULED) {
                    if (appointment.canEdit()) AppointmentButton("Modificar", onModify)
                    else AppointmentButton("Marcar como realizada") {
                        editor.closeAppointment(appointment, AppointmentAction.COMPLETE)
                    }
                    FormAction("Cancelar cita") { editor.closeAppointment(appointment, AppointmentAction.CANCEL) }
                }
            }
            !appointment.canEdit() -> AppointmentPage { Text("Esta cita ya no se puede modificar.") }
            state.original == null -> LaunchedEffect(appointment) { editor.edit(appointment) }
            else -> AppointmentFields(patient, state, editor::change) { editor.review() }
        }
    }
}

private fun Appointment.canEdit() =
    status == AppointmentStatus.SCHEDULED && details.scheduledAtMillis > System.currentTimeMillis()
