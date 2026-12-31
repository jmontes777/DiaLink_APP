package com.example.dialinkapp

import com.example.dialinkapp.data.PrescriptionForm
import com.example.dialinkapp.data.Publication
import org.junit.Assert.assertEquals
import org.junit.Test

class PrescriptionNoticeTest {
    @Test
    fun noticeContainsOnlyEventMetadataAndKeepsItsIdOnRetry() {
        val id = java.util.UUID.randomUUID().toString()
        val request = Publication(id, null, PrescriptionForm(diet = "Texto privado"))
        val time = Any()
        assertEquals("prescription_$id", request.copy().noticeId)
        assertEquals(mapOf(
            "type" to "PRESCRIPTION_CREATED", "patientId" to "patient001",
            "sourceId" to id, "createdAt" to time, "readAt" to null
        ), request.noticeFields("patient001", time))
        val edit = request.copy(previousVersionId = "previous")
        assertEquals("PRESCRIPTION_UPDATED", edit.noticeFields("patient001", time)["type"])
    }
}
