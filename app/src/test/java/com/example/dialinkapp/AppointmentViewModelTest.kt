package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.data.*
import com.example.dialinkapp.repository.AppointmentResult
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.appointments.*
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class AppointmentViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private fun day(date: String) = LocalDate.parse(date).toEpochDay() * 86_400_000
    private val form = AppointmentForm(day("2030-01-02"), 30, reason = " Consulta ", location = "Sala 1")
    private val visit = Appointment("p", "a", form.draft()!!, AppointmentStatus.SCHEDULED, "d", 0, "d", 0, "r")
    private val now = visit.details.scheduledAtMillis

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
    fun madridGapOverlapAndMidnight() {
        val gap = form.copy(day = day("2030-03-31"), minutes = 150)
        assertNull(gap.draft())
        val overlap = gap.copy(day = day("2030-10-27"))
        assertNull(overlap.draft())
        val times = overlap.times()
        assertEquals(2, times.size)
        assertEquals(3_600_000L, times.last() - times.first())
        for (time in times) {
            val value = overlap.copy(occurrence = time).draft()!!
            assertEquals(value, value.toForm().draft())
        }
        assertEquals(day("2030-01-02") - 1_800_000L, now)
        assertEquals(visit.details, visit.details.toForm().draft())
    }

    @Test
    fun requiredTextLengthsAndDates() {
        assertNotNull(AppointmentForm().errors(0, null).time)
        val invalid = form.copy(reason = " \u200b ", location = "x".repeat(201), notes = "a".repeat(1001))
            .errors(now, null)
        assertNotNull(invalid.reason)
        assertNotNull(invalid.location)
        assertNotNull(invalid.notes)
        assertNotNull(invalid.time)
        assertEquals(AppointmentErrors(), form.copy(reason = "a".repeat(200), location = "b".repeat(200),
            notes = "a".repeat(1000)).errors(now - 1, null))
        assertNotNull(form.errors(0, visit.details).general)
        assertNotNull(form.copy(day = day("2031-01-01")).errors(now, visit.details).general)
    }

    @Test
    fun uncertainCreateRetriesExactlyOnceWithoutEditing() {
        val sent = mutableListOf<AppointmentRequest>()
        val editor = AppointmentEditorViewModel("d", "p", scope) { uid, request ->
            assertEquals("d", uid)
            sent.add(request)
            if (sent.size == 1) error("Sin respuesta")
            AppointmentResult.ALREADY_APPLIED
        }
        assertEquals(AppointmentForm(), editor.state.value!!.form)
        editor.change(form)
        editor.review(0)
        editor.confirm(0)
        editor.confirm(0)
        editor.change(AppointmentForm())
        assertEquals(form, editor.state.value!!.form)
        assertEquals(AppointmentStep.RETRY, editor.state.value!!.step)
        assertEquals("Consulta", sent.single().details.reason)
        editor.retry()
        editor.retry()
        assertSame(sent.first(), sent[1])
        assertEquals(2, sent.size)
        assertEquals(AppointmentStep.SAVED, editor.state.value!!.step)
    }

    @Test
    fun conflictRequiresExplicitReviewAgainstNewRevision() {
        val sent = mutableListOf<AppointmentRequest>()
        val editor = AppointmentEditorViewModel("d", "p", scope) { _, request ->
            sent.add(request)
            if (sent.size == 1) AppointmentResult.CONFLICT else AppointmentResult.SAVED
        }
        editor.edit(visit)
        assertEquals(visit.details, editor.state.value!!.form.draft())
        val draft = form.copy(notes = "Cambio")
        editor.change(draft)
        editor.review(0)
        editor.confirm(0)
        assertEquals(AppointmentStep.CONFLICT, editor.state.value!!.step)
        editor.resumeDraft(visit.copy(status = AppointmentStatus.CANCELLED), 0)
        assertEquals(AppointmentStep.CONFLICT, editor.state.value!!.step)
        editor.resumeDraft(visit.copy(revisionId = "r2"), 0)
        editor.confirm(0)
        assertEquals(1, sent.size)
        assertEquals(draft, editor.state.value!!.form)
        editor.review(0)
        editor.confirm(0)
        assertEquals("r2", sent.last().expectedRevisionId)
        assertNotEquals(sent.first().revisionId, sent.last().revisionId)
        assertEquals(AppointmentStep.SAVED, editor.state.value!!.step)
    }

    @Test
    fun explicitClosuresKeepDetailsAndRespectTime() {
        for (action in listOf(AppointmentAction.CANCEL, AppointmentAction.COMPLETE)) {
            val editor = AppointmentEditorViewModel("d", "p", scope) { _, request ->
                assertEquals(visit.details, request.details)
                assertEquals(action, request.action)
                AppointmentResult.SAVED
            }
            editor.closeAppointment(visit, AppointmentAction.COMPLETE, now - 1)
            assertEquals(AppointmentStep.EDIT, editor.state.value!!.step)
            editor.closeAppointment(visit, action, now)
            editor.dismissReview()
            editor.confirm(now)
            assertEquals(AppointmentStep.EDIT, editor.state.value!!.step)
            editor.closeAppointment(visit, action, if (action == AppointmentAction.CANCEL) now + 1 else now)
            editor.confirm(now)
            assertEquals(AppointmentStep.SAVED, editor.state.value!!.step)
        }
    }

    @Test
    fun denialErasesDraft() {
        val editor = AppointmentEditorViewModel("d", "p", scope) { _, _ -> throw SecurityException() }
        editor.change(form)
        editor.review(0)
        editor.confirm(0)
        assertEquals(AppointmentEditorState(AppointmentStep.DENIED), editor.state.value)
    }

    @Test
    fun filtersAbsenceErrorsAndLateResponse() {
        val cancelled = visit.copy(appointmentId = "b", status = AppointmentStatus.CANCELLED)
        val late = CompletableDeferred<Appointment>()
        val reader = AppointmentsViewModel("d", "p", FirestoreRepo("d"), scope,
            list = { _, _ -> listOf(cancelled, visit) },
            read = { _, id, _ -> when (id) {
                "a" -> late.await()
                "error" -> error("Sin conexión")
                "denied" -> throw SecurityException()
                else -> null
            } })
        reader.refresh()
        assertEquals(listOf(visit), reader.state.value!!.visible(now))
        reader.selectFilter(true)
        assertEquals(listOf(cancelled), reader.state.value!!.visible(now))
        assertEquals(2, reader.state.value!!.visible(now + 1).size)
        reader.openAppointment("error")
        assertEquals(AppointmentLoad.ERROR, reader.state.value!!.load)
        reader.openAppointment("missing")
        assertEquals(AppointmentLoad.READY, reader.state.value!!.load)
        assertNull(reader.state.value!!.detail)
        reader.openAppointment("a")
        reader.openAppointment("denied")
        late.complete(visit)
        assertEquals(AppointmentsState(AppointmentLoad.DENIED, history = true), reader.state.value)
    }
}
