package com.example.dialinkapp

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.dialinkapp.data.*
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.appointments.*
import com.example.dialinkapp.screens.patient.*
import com.example.dialinkapp.ui.theme.AppTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

// Recorridos del paciente con datos ficticios en memoria, sin Firebase.
@OptIn(ExperimentalTestApi::class)
class PatientAppointmentScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private val day = 86_400_000L
    private val now = System.currentTimeMillis()

    private fun visit(id: String, days: Int, reason: String, status: AppointmentStatus = AppointmentStatus.SCHEDULED) =
        Appointment("file", id, AppointmentDraft(now + days * day, reason, "Hospital ficticio, consulta 3",
            "Trae tus registros"), status, "doctor", 0, "doctor", 0, "r2")

    private val upcoming = visit("next", 5, "Revisión del catéter")
    private val cancelled = visit("cancelled", 9, "Consulta anulada", AppointmentStatus.CANCELLED)
    private val pending = visit("pending", -2, "Consulta sin confirmar")
    private val completed = visit("completed", -9, "Consulta realizada", AppointmentStatus.COMPLETED)
    private var visits = listOf(upcoming, cancelled, pending, completed)
    private var offline = false

    private val marked = mutableListOf<String>()
    private var markFails = false
    private val notices = listOf(
        PatientNotice("appointment_cancelled_r2", NoticeType.APPOINTMENT_CANCELLED, "cancelled", now - 1, true),
        PatientNotice("appointment_cancelled_r1", NoticeType.APPOINTMENT_CREATED, "cancelled", now - 2, true),
        PatientNotice("prescription_v1", NoticeType.PRESCRIPTION_CREATED, "v1", now - 3, true)
    )

    private fun reader() = AppointmentsViewModel("patient", null, FirestoreRepo(),
        list = { uid, file -> answer(uid, file) { visits } },
        read = { uid, id, file -> answer(uid, file) { visits.find { it.appointmentId == id } } },
        next = { uid, file -> answer(uid, file) { visits.find { it.appointmentId == "next" } } })

    private fun <T> answer(uid: String, file: String?, value: () -> T): T {
        assertEquals("patient", uid)
        assertNull(file)
        check(!offline) { "Sin conexión" }
        return value()
    }

    private fun start(scale: Float) {
        val inbox = compose.runOnUiThread {
            NotificationsViewModel("patient", repo = FirestoreRepo(),
                listen = { _, _, _, update -> update(notices.map { it.copy(unread = it.noticeId !in marked) }) },
                mark = { _, notice ->
                    check(!markFails) { "Sin conexión" }
                    marked += notice.noticeId
                }).also { it.start() }
        }
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                DeviceConfigurationOverride.FontScale(scale)) {
                AppTheme {
                    nav = rememberNavController()
                    NavHost(nav, PATIENT_HOME_ROUTE) {
                        composable(PATIENT_HOME_ROUTE) { entry ->
                            val model = androidx.lifecycle.viewmodel.compose.viewModel<AppointmentsViewModel> { reader() }
                            val next by model.state.observeAsState(AppointmentsState())
                            LifecycleResumeEffect(model) {
                                model.loadNext()
                                onPauseOrDispose { model.clear() }
                            }
                            HomePatient(nav, {}, entry.savedStateHandle, Bell.PENDING, next, model::loadNext)
                        }
                        composable(NOTIFICATIONS_ROUTE) {
                            LifecycleResumeEffect(inbox) {
                                inbox.showInbox()
                                onPauseOrDispose { inbox.hideInbox() }
                            }
                            NotificationsScreen(inbox, { nav.popBackStack() }, { nav.navigate(it) }) {
                                if (inbox.select(it)) nav.navigate("Prescription")
                            }
                        }
                        composable(PATIENT_CHAT_ROUTE) { ChatScreen(nav) }
                        composable("Prescription") { androidx.compose.material3.Text("Pauta ficticia") }
                        patientAppointmentScreens(nav, "patient", inbox) { reader() }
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
        return compose.onAllNodesWithText(label).onFirst().performScrollTo().assertIsDisplayed()
    }

    private fun tap(label: String) {
        show(label).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Volver").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
    }

    private fun openNotice(index: Int) {
        compose.waitForIdle()
        val id = notices[index].noticeId
        compose.onNode(hasScrollToIndexAction()).performScrollToKey(id)
        // Las tarjetas comparten el texto del botón: se pulsa la primera visible tras desplazar.
        compose.onAllNodesWithText("Ver cita").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun readOnly() {
        for (label in listOf("Programar cita", "Modificar", "Cancelar cita", "Marcar como realizada")) {
            compose.onNodeWithText(label).assertDoesNotExist()
        }
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        compose.activity.openFileOutput("$name.png", 0).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun readJourney(scale: Float, suffix: String) {
        start(scale)
        show("Faltan 5 días")
        show("Motivo: Revisión del catéter")
        capture("home$suffix")
        tap("Ver mis citas")
        show("Programada")
        readOnly()
        capture("upcoming$suffix")
        tap("Historial")
        for (label in listOf("Cancelada", "Pendiente de confirmar realización", "Realizada")) show(label)
        readOnly()
        capture("history$suffix")
        tap("Próximas")
        tap("Ver detalle")
        for (label in listOf("Revisión del catéter", "Hospital ficticio, consulta 3", "Trae tus registros",
            "Hora de Madrid")) show(label)
        readOnly()
        capture("detail$suffix")
        for (visit in listOf(cancelled to "Cancelada", completed to "Realizada",
            pending to "Pendiente de confirmar realización")) {
            compose.runOnIdle { nav.navigate("appointment/${visit.first.appointmentId}") }
            show(visit.second)
            show(visit.first.details.reason)
            readOnly()
            back()
        }
        back()
        show("Programada")
        back()
        show("Faltan 5 días")
        // La consulta ordinaria nunca marca avisos, aunque sean de la misma cita.
        assertTrue(marked.isEmpty())
    }

    @Test fun patientReadsAppointments() = readJourney(1f, "100")

    @Test fun patientReadsAppointmentsWithLargeText() = readJourney(2f, "200")

    @Test fun absenceErrorsAndReturnReload() {
        visits = emptyList()
        start(2f)
        show("No tienes próximas citas.")
        capture("empty200")
        tap("Ver mis citas")
        show("No hay próximas citas.")
        offline = true
        tap("Actualizar")
        show("No se pudieron consultar las citas.")
        back()
        show("No se ha podido consultar tu próxima cita.")
        capture("error200")
        offline = false
        visits = listOf(upcoming)
        tap("Reintentar")
        show("Faltan 5 días")
        offline = true
        tap("Actualizar cita")
        show("No se ha podido consultar tu próxima cita.")
        compose.onNodeWithText("Faltan 5 días").assertDoesNotExist()
        // El listado sigue accesible aunque falle la tarjeta.
        tap("Ver mis citas")
        show("Reintentar")
    }

    @Test fun noticeOpensSharedDetailAndMarksOnlyItself() {
        start(2f)
        compose.onNodeWithContentDescription("Avisos sin leer").performClick()

        // Si falla la consulta o falta la cita, el aviso sigue pendiente.
        offline = true
        openNotice(0)
        show("No se pudieron consultar las citas.")
        assertTrue(marked.isEmpty())
        offline = false
        visits = emptyList()
        tap("Reintentar")
        show("No se encontró la cita.")
        assertTrue(marked.isEmpty())

        // Si falla el marcado, el detalle sigue visible.
        visits = listOf(cancelled)
        markFails = true
        tap("Reintentar")
        show("Cancelada")
        show("No se ha podido marcar el aviso como leído.")
        capture("markFailed200")
        assertTrue(marked.isEmpty())
        markFails = false
        tap("Reintentar marcado")
        show("Consulta anulada")
        compose.onNodeWithText("La cita ha cambiado desde este aviso").assertDoesNotExist()
        assertEquals(listOf(notices[0].noticeId), marked)
        back()

        // El segundo aviso es de una revisión anterior de la misma cita.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        tap("Solo pendientes")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        compose.onAllNodesWithText("Ver cita").onLast().performScrollTo().performClick()
        show("La cita ha cambiado desde este aviso")
        show("Cancelada")
        capture("changed200")
        assertEquals(listOf(notices[0].noticeId, notices[1].noticeId), marked)
        back()

        // Los avisos de pauta siguen abriendo la pauta vigente.
        tap("Ver pauta vigente")
        compose.onNodeWithText("Pauta ficticia").assertIsDisplayed()
        assertEquals(2, marked.size)
    }

    @Test fun assistantOpensAppointmentsWithoutMarkingNotices() {
        start(2f)
        compose.onNodeWithContentDescription("Abrir asistente automático").performClick()
        val entry = assistantQuestions.single { it.id == "appointmentDetails" }
        for (label in listOf(entry.category.title, entry.question, "Ver mis citas")) {
            if (label == "Ver mis citas") compose.onNodeWithText(entry.answer).assertIsDisplayed()
            val button = hasText(label) and hasClickAction()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(button)
            compose.onNode(button).performClick()
            compose.waitForIdle()
        }
        show("Programada")
        readOnly()
        back()
        compose.runOnIdle { assertEquals(PATIENT_CHAT_ROUTE, nav.currentDestination?.route) }
        // El asistente no conserva la conversación al salir de la pantalla.
        compose.onNodeWithText(ASSISTANT_NOTICE).assertIsDisplayed()
        assertTrue(marked.isEmpty())
    }
}
