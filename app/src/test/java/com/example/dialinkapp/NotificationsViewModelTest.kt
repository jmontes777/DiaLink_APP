package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.data.PrescriptionForm
import com.example.dialinkapp.data.PatientNotice
import com.example.dialinkapp.data.NoticeType.*
import com.example.dialinkapp.data.Appointment
import com.example.dialinkapp.data.AppointmentStatus
import com.example.dialinkapp.data.AppointmentDraft
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.appointments.AppointmentsViewModel
import com.example.dialinkapp.screens.appointments.AppointmentLoad
import com.example.dialinkapp.screens.appointments.AppointmentsState
import com.example.dialinkapp.screens.patient.*
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class NotificationsViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val requests = mutableListOf<Pair<Boolean, Int>>()
    private val results = mutableListOf<(List<PatientNotice>?) -> Unit>()
    private val marked = mutableListOf<String>()
    private var removed = 0
    private val old = PatientNotice("prescription_old", PRESCRIPTION_CREATED, "old", 100, true)
    private val latest = PatientNotice("prescription_latest", PRESCRIPTION_UPDATED, "latest", 200, true)
    private val loaded = CurrentPrescriptionState.Loaded(
        Prescription("latest", "old", "doctor", 200, PrescriptionForm())
    )
    private lateinit var model: NotificationsViewModel
    private val inbox get() = checkNotNull(model.inbox.value)
    private var fail = false

    @Before
    fun setup() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread() = true
        })
        model = NotificationsViewModel("patient", scope, listen = { uid, pending, limit, receive ->
            assertEquals("patient", uid)
            requests.add(pending to limit)
            results.add(receive)
            try { awaitCancellation() } finally { removed++ }
        }, mark = { uid, source ->
            assertEquals("patient", uid)
            if (fail) error("Sin conexión")
            marked.add(source.noticeId)
        })
        model.start()
        model.showInbox()
    }

    @After
    fun finish() {
        scope.cancel()
        ArchTaskExecutor.getInstance().setDelegate(null)
    }

    @Test
    fun pendingOutsidePageAndLiveReplacement() {
        assertEquals(listOf(true to 1, false to 20), requests)
        results[0](listOf(old))
        val page = List(20) { latest.copy(noticeId = "prescription_$it", sourceId = it.toString(), unread = false) }
        results[1](page)
        assertEquals(Bell.PENDING, model.bell.value)
        assertTrue(inbox.hasMore)
        model.more()
        model.more()
        assertEquals(false to 40, requests.last())
        results[2](page + old)
        results[1](emptyList())
        assertEquals(21, inbox.notices.size)
        model.filter(true)
        assertEquals(true to 20, requests.last())
        results.last()(listOf(old))
        results.last()(emptyList())
        assertTrue(inbox.notices.isEmpty())
        assertFalse(inbox.loading || inbox.error)
        assertTrue(marked.isEmpty())
    }

    @Test
    fun errorHidesPreviousResultsAndRetryWaitsForServer() {
        results[1](listOf(old))
        results[1](null)
        results[0](null)
        assertTrue(inbox.error && inbox.notices.isEmpty())
        assertEquals(Bell.ERROR, model.bell.value)
        model.showInbox()
        assertTrue(inbox.loading)
        results[2](emptyList())
        results[3](emptyList())
        assertEquals(Bell.EMPTY, model.bell.value)
        assertFalse(inbox.error || inbox.loading)
    }

    @Test
    fun onlySelectedNoticeAfterSuccessfulRead() {
        results[1](listOf(latest, old))
        model.prescriptionLoaded(loaded)
        assertTrue(model.select(old))
        model.hideInbox()
        model.prescriptionLoaded(CurrentPrescriptionState.Loading)
        model.prescriptionLoaded(CurrentPrescriptionState.Error)
        model.prescriptionLoaded(CurrentPrescriptionState.Loaded(null))
        assertTrue(marked.isEmpty())
        model.prescriptionLoaded(loaded)
        model.prescriptionLoaded(loaded)
        assertEquals(listOf(old.noticeId), marked)
    }

    @Test
    fun failedMarkCanBeRetried() {
        results[1](listOf(old))
        model.select(old)
        fail = true
        model.prescriptionLoaded(loaded)
        assertTrue(checkNotNull(model.opened.value).failed)
        fail = false
        model.prescriptionLoaded(loaded)
        assertFalse(checkNotNull(model.opened.value).notice.unread)
        assertEquals(listOf(old.noticeId), marked)
    }

    @Test
    fun alreadyReadIsNeverWrittenAgain() {
        val read = old.copy(unread = false)
        results[1](listOf(read))
        assertTrue(model.select(read))
        model.prescriptionLoaded(loaded)
        assertTrue(marked.isEmpty())
    }

    @Test
    fun stopClearsSelectionAndIgnoresLateCallbacksEvenAfterRestart() {
        results[1](listOf(old))
        model.select(old)
        model.stop()
        assertEquals(2, removed)
        assertNull(model.opened.value)
        model.start()
        model.showInbox()
        results[0](listOf(old))
        results[1](listOf(old))
        model.prescriptionLoaded(loaded)
        assertEquals(Bell.LOADING, model.bell.value)
        assertEquals(Inbox(), inbox)
        assertFalse(model.select(old))
        assertTrue(marked.isEmpty())
    }

    private val first = PatientNotice("appointment_a_r1", APPOINTMENT_CREATED, "a", 150, true)
    private val update = PatientNotice("appointment_a_r2", APPOINTMENT_UPDATED, "a", 300, true)
    private val appointment = Appointment("patient001", "a", AppointmentDraft(500, "Consulta", "Sala"),
        AppointmentStatus.CANCELLED, "doctor", 150, "doctor", 400, "r3")
    private val ready = AppointmentsState(AppointmentLoad.READY, detail = appointment)

    @Test
    fun mixedInboxKeepsServerOrderAndFiltersByReadState() {
        val mixed = listOf(update, latest.copy(unread = false), first, old)
        results[1](mixed)
        assertEquals(mixed, inbox.notices)
        model.filter(true)
        assertEquals(true to 20, requests.last())
        results.last()(mixed.filter { it.unread })
        assertEquals(listOf(update, first, old), inbox.notices)
        assertFalse(model.select(first))
        assertNull(model.selectAppointment(old))
        assertNull(model.opened.value)
    }

    @Test
    fun onlyChosenRevisionAfterSuccessfulAppointmentRead() {
        results[1](listOf(update, first))
        model.appointmentLoaded(ready)
        assertEquals("appointment/a", model.selectAppointment(first))
        model.hideInbox()
        model.prescriptionLoaded(loaded)
        model.appointmentLoaded(AppointmentsState(AppointmentLoad.ERROR))
        model.appointmentLoaded(AppointmentsState(AppointmentLoad.DENIED))
        model.appointmentLoaded(AppointmentsState(AppointmentLoad.READY))
        model.appointmentLoaded(ready.copy(detail = appointment.copy(appointmentId = "b")))
        assertTrue(marked.isEmpty())
        assertTrue(model.opened.value!!.notice.unread)
        model.appointmentLoaded(ready)
        model.appointmentLoaded(ready)
        assertEquals(listOf(first.noticeId), marked)
    }

    @Test
    fun detailUsesSessionAndOnlyMarksWhenOpenedFromInbox() {
        val reader = AppointmentsViewModel("patient", null, FirestoreRepo(), scope,
            read = { uid, id, patientId ->
                assertEquals("patient", uid)
                assertEquals(first.sourceId, id)
                assertNull(patientId)
                appointment
            })
        reader.openAppointment(first.sourceId)
        model.appointmentLoaded(reader.state.value!!)
        assertTrue(marked.isEmpty())
        reader.clear()

        results[1](listOf(update, first))
        val route = checkNotNull(model.selectAppointment(first))
        reader.openAppointment(route.substringAfter('/'))
        val state = reader.state.value!!
        assertNotEquals(first.revisionId, state.detail!!.revisionId)
        model.appointmentLoaded(state)
        assertEquals(listOf(first.noticeId), marked)
    }

    @Test
    fun completedAppointmentAllowsRetryUntilSessionEnds() {
        results[1](listOf(update))
        model.selectAppointment(update)
        val completed = ready.copy(detail = appointment.copy(status = AppointmentStatus.COMPLETED))
        fail = true
        model.appointmentLoaded(completed)
        assertTrue(model.opened.value!!.failed && model.opened.value!!.notice.unread)
        fail = false
        model.appointmentLoaded(completed)
        assertEquals(listOf(update.noticeId), marked)
        model.selectAppointment(update)
        model.stop()
        model.appointmentLoaded(completed)
        assertNull(model.opened.value)
        assertEquals(Inbox(), inbox)
        assertEquals(listOf(update.noticeId), marked)
    }
}
