package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.data.Appointment
import com.example.dialinkapp.data.AppointmentDraft
import com.example.dialinkapp.data.AppointmentStatus
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.appointments.AppointmentLoad
import com.example.dialinkapp.screens.appointments.AppointmentsState
import com.example.dialinkapp.screens.appointments.AppointmentsViewModel
import com.example.dialinkapp.screens.patient.timeLeft
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PatientAppointmentsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private fun madrid(text: String) =
        LocalDateTime.parse(text).atZone(ZoneId.of("Europe/Madrid")).toInstant().toEpochMilli()

    private fun visit(id: String, at: Long, status: AppointmentStatus = AppointmentStatus.SCHEDULED) =
        Appointment("p", id, AppointmentDraft(at, "Revisión", "Sala 1"), status, "d", 0, "d", 0, "r")

    private fun reader(next: suspend (String, String?) -> Appointment?) =
        AppointmentsViewModel("patient", null, FirestoreRepo(), scope,
            list = { _, _ -> error("Inicio no consulta el listado") },
            read = { _, _, _ -> error("Inicio no consulta el detalle") }, next = next)

    @Before
    fun setup() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread() = true
        })
    }

    @After
    fun finish() {
        scope.cancel()
        ArchTaskExecutor.getInstance().setDelegate(null)
    }

    @Test
    fun timeLeftCountsCalendarDaysInMadrid() {
        val now = madrid("2027-01-10T23:30")
        assertEquals("Hoy", timeLeft(madrid("2027-01-10T23:45"), now))
        assertEquals("Mañana", timeLeft(madrid("2027-01-11T00:15"), now))
        assertEquals("Faltan 2 días", timeLeft(madrid("2027-01-12T00:15"), now))
        assertEquals("La hora prevista ya ha pasado", timeLeft(now - 1, now))
        // Los cambios de hora no alteran el número de días.
        assertEquals("Mañana", timeLeft(madrid("2027-03-28T23:30"), madrid("2027-03-27T00:30")))
        assertEquals("Faltan 2 días", timeLeft(madrid("2027-11-01T00:30"), madrid("2027-10-30T23:30")))
    }

    @Test
    fun nextAppointmentUsesSessionWithoutPatientFile() {
        val next = visit("a", 500)
        val model = reader { uid, file ->
            assertEquals("patient", uid)
            assertNull(file)
            next
        }
        model.loadNext()
        assertEquals(AppointmentsState(AppointmentLoad.READY, detail = next), model.state.value)
        model.clear()
        assertEquals(AppointmentsState(), model.state.value)
    }

    @Test
    fun failureHidesPreviousAppointmentAndRetryCanConfirmAbsence() {
        var answer: () -> Appointment? = { visit("a", 500) }
        val model = reader { _, _ -> answer() }
        model.loadNext()
        answer = { error("Sin conexión") }
        model.loadNext()
        assertEquals(AppointmentsState(AppointmentLoad.ERROR), model.state.value)
        answer = { throw SecurityException() }
        model.loadNext()
        assertEquals(AppointmentsState(AppointmentLoad.DENIED), model.state.value)
        answer = { null }
        model.loadNext()
        assertEquals(AppointmentsState(AppointmentLoad.READY), model.state.value)
    }

    @Test
    fun lateAnswerAfterLeavingIsDiscarded() {
        val late = CompletableDeferred<Appointment>()
        // Simular una respuesta que llega aunque se haya cancelado la consulta.
        val model = reader { _, _ -> withContext(NonCancellable) { late.await() } }
        model.loadNext()
        model.clear()
        late.complete(visit("a", 500))
        assertEquals(AppointmentsState(), model.state.value)
    }

    @Test
    fun historyKeepsEveryClosedOrPastAppointment() {
        val now = 1_000L
        val soon = visit("soon", now)
        val later = visit("later", now + 50)
        val cancelled = visit("cancelled", now + 100, AppointmentStatus.CANCELLED)
        val pending = visit("pending", now - 1)
        val completed = visit("completed", now - 50, AppointmentStatus.COMPLETED)
        val state = AppointmentsState(AppointmentLoad.READY,
            appointments = listOf(completed, later, pending, cancelled, soon))
        assertEquals(listOf(soon, later), state.visible(now))
        assertEquals(listOf(cancelled, pending, completed), state.copy(history = true).visible(now))
        // El paso del tiempo no modifica el estado guardado.
        assertEquals(AppointmentStatus.SCHEDULED, pending.status)
    }
}
