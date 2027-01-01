package com.example.dialinkapp

import com.example.dialinkapp.data.Appointment
import com.example.dialinkapp.data.AppointmentAction
import com.example.dialinkapp.data.AppointmentDraft
import com.example.dialinkapp.data.AppointmentStatus
import com.example.dialinkapp.repository.AppointmentResult
import com.example.dialinkapp.repository.checkCurrent
import com.example.dialinkapp.repository.orderedAppointments
import com.example.dialinkapp.repository.prepareAppointment
import com.example.dialinkapp.repository.validate
import org.junit.Assert.*
import org.junit.Test

class AppointmentPersistenceTest {
    private val draft = AppointmentDraft(100, "Consulta", "Sala")
    private val create = prepareAppointment("p", AppointmentAction.CREATE, draft)
    private val visit = Appointment("p", create.appointmentId, draft, AppointmentStatus.SCHEDULED,
        "doctor", 1, "doctor", 1, create.revisionId)

    @Test fun upcomingThenHistory() {
        fun item(id: String, time: Long) = visit.copy(appointmentId = id, details = draft.copy(scheduledAtMillis = time))
        val list = listOf(item("b", 101), item("c", 99), item("a", 101), item("d", 100),
            item("e", 110).copy(status = AppointmentStatus.CANCELLED))
        assertEquals(listOf("d", "a", "b", "e", "c"), list.orderedAppointments(100).map { it.appointmentId })
        assertEquals(listOf("e", "a", "b", "d", "c"), list.orderedAppointments(102).map { it.appointmentId })
    }

    @Test fun validatesFrozenRequest() {
        create.validate()
        val trimmed = prepareAppointment("p", AppointmentAction.CREATE, draft.copy(reason = " Consulta "))
        assertEquals(draft, trimmed.details)
        assertNotEquals(create.appointmentId, trimmed.appointmentId)
        for (invalid in listOf(create.copy(patientId = "p/q"), create.copy(revisionId = "x"),
            create.copy(details = draft.copy(reason = "\u200B")), create.copy(details = draft.copy(location = "x".repeat(201))),
            create.copy(details = draft.copy(notes = "x".repeat(1001))), create.copy(action = AppointmentAction.UPDATE))) {
            assertThrows(IllegalArgumentException::class.java) { invalid.validate() }
        }
    }

    @Test fun scheduledTimeBoundary() {
        val edit = prepareAppointment("p", AppointmentAction.UPDATE, draft.copy(scheduledAtMillis = 200), visit)
        val complete = prepareAppointment("p", AppointmentAction.COMPLETE, draft, visit)
        val cancel = prepareAppointment("p", AppointmentAction.CANCEL, draft, visit)
        assertNull(create.checkCurrent(null, "doctor", 99))
        assertNull(edit.checkCurrent(visit, "doctor", 99))
        assertNull(complete.checkCurrent(visit, "doctor", 100))
        assertNull(cancel.checkCurrent(visit, "doctor", 101))
        assertThrows(IllegalArgumentException::class.java) { create.checkCurrent(null, "doctor", 100) }
        assertThrows(IllegalArgumentException::class.java) { edit.checkCurrent(visit, "doctor", 100) }
        assertThrows(IllegalArgumentException::class.java) { complete.checkCurrent(visit, "doctor", 99) }
        assertThrows(IllegalArgumentException::class.java) { edit.copy(details = draft).checkCurrent(visit, "doctor", 90) }
        assertThrows(IllegalArgumentException::class.java) {
            edit.copy(details = draft.copy(scheduledAtMillis = 80)).checkCurrent(visit, "doctor", 90)
        }
        assertThrows(IllegalArgumentException::class.java) { cancel.copy(details = edit.details).checkCurrent(visit, "doctor", 90) }
    }

    @Test fun retryBeforeTimeChecksAndNoOverwrite() {
        val cancel = prepareAppointment("p", AppointmentAction.CANCEL, draft, visit)
        val closed = visit.copy(status = AppointmentStatus.CANCELLED, revisionId = cancel.revisionId)
        assertEquals(AppointmentResult.ALREADY_APPLIED, create.checkCurrent(visit, "doctor", 101))
        assertEquals(AppointmentResult.ALREADY_APPLIED, cancel.checkCurrent(closed, "doctor", 101))
        assertEquals(AppointmentResult.CONFLICT, cancel.checkCurrent(null, "doctor", 99))
        assertEquals(AppointmentResult.CONFLICT, create.checkCurrent(closed, "doctor", 99))
        assertEquals(AppointmentResult.CONFLICT, create.checkCurrent(visit, "other", 99))
        assertEquals(AppointmentResult.CONFLICT, create.checkCurrent(visit.copy(details = draft.copy(notes = "x")), "doctor", 99))
        val reopen = prepareAppointment("p", AppointmentAction.UPDATE, draft.copy(notes = "x"), closed)
        assertEquals(AppointmentResult.CONFLICT, reopen.checkCurrent(closed, "doctor", 99))
    }
}
