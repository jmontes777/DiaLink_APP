package com.example.dialinkapp

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import com.example.dialinkapp.data.*
import com.example.dialinkapp.repository.AppointmentResult
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.appointments.*
import com.example.dialinkapp.screens.doctor.DoctorReport
import com.example.dialinkapp.screens.doctor.PatientReport
import com.example.dialinkapp.screens.nurse.NursePatientDetail
import com.example.dialinkapp.screens.nurse.NurseState
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

@OptIn(ExperimentalTestApi::class)
class AppointmentScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private lateinit var editor: AppointmentEditorViewModel
    private val patient = AssignedPatient("a", "1", "María", "Pérez")
    private val record = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "VALIDATED",
        null, NurseReview("n", 1, "Nota de revisión"))
    private val incident = Incident("DAILY_RECORD_r", patient, "DAILY_RECORD", "r", "r", "n", 2, "Consulta", "OPEN")
    private var visit = Appointment("a", "visit", AppointmentDraft(
        (System.currentTimeMillis() / 60000 + 1440) * 60000, "Revisión", "Sala 1"),
        AppointmentStatus.SCHEDULED, "d", 0, "d", 0, "r")
    private val past = visit.copy(appointmentId = "past",
        details = visit.details.copy(scheduledAtMillis = visit.details.scheduledAtMillis - 172_800_000))

    private fun start(scale: Float, source: String) {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                DeviceConfigurationOverride.FontScale(scale)) {
                AppTheme {
                    nav = rememberNavController()
                    NavHost(nav, source) {
                        composable("file") {
                            NursePatientDetail(NurseState.Loaded(null, listOf(patient)), "a", {},
                                onAppointments = { nav.showAppointments(it) }) {}
                        }
                        composable("incident") {
                            PatientReport(DoctorReport(patient, incident, selected = record), {}, {},
                                onSchedule = { nav.scheduleAppointment(it) })
                        }
                        appointmentScreens(nav, "d", createReader = { id ->
                            AppointmentsViewModel("d", id, FirestoreRepo("d"),
                                list = { _, _ -> listOf(visit, past) },
                                read = { _, key, _ -> if (key == "past") past else visit })
                        }, createEditor = { id ->
                            AppointmentEditorViewModel("d", id) { _, request ->
                                visit = visit.copy(appointmentId = request.appointmentId,
                                    details = request.details, revisionId = request.revisionId,
                                    status = if (request.action == AppointmentAction.CANCEL)
                                        AppointmentStatus.CANCELLED else AppointmentStatus.SCHEDULED)
                                AppointmentResult.SAVED
                            }.also { editor = it }
                        }) { id, content -> if (id == patient.id) content(patient) }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun show(label: String): SemanticsNodeInteraction {
        compose.waitForIdle()
        if (compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
        }
        return compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
    }

    private fun tap(label: String) {
        show(label).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        compose.activity.openFileOutput("$name.png", 0).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun nurseReadsBothFiltersAndChangesPatient() {
        val other = AssignedPatient("b", "2", "Ana", "López")
        val patients = listOf(patient, other)
        val panel = NurseState.Loaded(null, patients)
        visit = visit.copy(details = visit.details.copy(notes = "Traer informe"))
        lateinit var first: AppointmentsViewModel
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                DeviceConfigurationOverride.FontScale(2f)) {
                AppTheme {
                    nav = rememberNavController()
                    NavHost(nav, "file/a") {
                        composable("file/{id}") { entry ->
                            NursePatientDetail(panel, entry.arguments?.getString("id"), {},
                                onAppointments = { nav.showAppointments(it) }) {}
                        }
                        appointmentScreens(nav, "n", createReader = { id ->
                            AppointmentsViewModel("n", id, FirestoreRepo(),
                                list = { _, file -> if (file == "a") listOf(visit, past) else emptyList() },
                                read = { _, key, file -> listOf(visit, past).find {
                                    it.patientId == file && it.appointmentId == key
                                } }
                            ).also { if (id == "a") first = it }
                        }) { id, content -> content(patients.single { it.id == id }) }
                    }
                }
            }
        }
        tap("Citas")
        compose.runOnIdle {
            assertNull(nav.graph.findNode("newAppointment/{patientId}"))
            assertNull(nav.graph.findNode("editAppointment/{patientId}/{appointmentId}"))
        }
        show("Programada")
        compose.onNodeWithText("Programar cita").assertDoesNotExist()
        tap("Ver detalle")
        show("Traer informe")
        compose.onNodeWithText("Modificar").assertDoesNotExist()
        compose.onNodeWithText("Cancelar cita").assertDoesNotExist()
        compose.runOnIdle { nav.popBackStack() }
        tap("Historial")
        show("Pendiente de confirmar realización")
        tap("Ver detalle")
        show("Revisión")
        compose.onNodeWithText("Marcar como realizada").assertDoesNotExist()
        compose.onNodeWithText("Cancelar cita").assertDoesNotExist()
        compose.runOnIdle { nav.navigate("file/b") { popUpTo("file/a") { inclusive = true } } }
        tap("Citas")
        show("No hay próximas citas.")
        compose.runOnIdle { assertNull(first.state.value?.detail) }
        tap("Historial")
        show("No hay citas en el historial.")
    }

    @Test fun listEditAndCancel() {
        start(1f, "file")
        tap("Citas")
        capture("list100")
        tap("Historial")
        show("Pendiente de confirmar realización")
        tap("Ver detalle")
        tap("Marcar como realizada")
        tap("Volver sin confirmar")
        compose.runOnIdle { nav.popBackStack() }
        tap("Próximas")
        tap("Ver detalle")
        capture("detail100")
        tap("Modificar")
        show("Motivo")
        compose.onNodeWithContentDescription("Motivo").performTextReplacement("Nuevo motivo")
        tap("Continuar")
        capture("review100")
        compose.onNode(hasText("Confirmar cambios") and hasClickAction()).performScrollTo().performClick()
        show("Nuevo motivo")
        tap("Cancelar cita")
        compose.onNode(hasText("Confirmar cancelación") and hasClickAction()).performScrollTo().performClick()
        show("Cancelada")
        compose.onNodeWithText("Modificar").assertDoesNotExist()
        compose.runOnIdle { nav.popBackStack() }
        show("No hay próximas citas.")
    }

    @Test fun incidentReturnsToSameReport() {
        start(2f, "incident")
        tap("Programar cita")
        capture("form200")
        show("María Pérez · Ficha a")
        tap("Fecha de la cita · Seleccionar fecha")
        compose.onNodeWithText("Hoy").performScrollTo().performClick()
        tap("Hora de la cita · Seleccionar hora")
        compose.onNodeWithText("Aceptar").assertIsDisplayed().performClick()
        tap("Continuar")
        show("Revisa los campos indicados.")
        capture("errors200")
        compose.runOnIdle { nav.popBackStack() }
        show("Incidencia abierta")
        tap("Programar cita")
        // Simular el resultado de los selectores sin depender del idioma del calendario.
        compose.runOnIdle { editor.change(visit.details.toForm()) }
        tap("Continuar")
        compose.onNode(hasText("Confirmar cita") and hasClickAction()).performScrollTo().performClick()
        show("Operación confirmada. Se muestra la cita actual.")
        compose.runOnIdle { nav.popBackStack() }
        show("Incidencia abierta")
    }

    @Test fun largeTextHistoryAndConfirmation() {
        start(2f, "file")
        tap("Citas")
        tap("Historial")
        show("Pendiente de confirmar realización")
        capture("history200")
        tap("Ver detalle")
        tap("Cancelar cita")
        show("La cita quedará cancelada. No podrás reabrirla.")
        capture("cancel200")
        tap("Volver sin confirmar")
        show("Marcar como realizada")
    }
}
