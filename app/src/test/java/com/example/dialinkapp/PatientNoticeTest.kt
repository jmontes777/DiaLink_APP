package com.example.dialinkapp

import com.example.dialinkapp.data.NoticeType
import com.example.dialinkapp.repository.parseNotice
import org.junit.Assert.*
import org.junit.Test

class PatientNoticeTest {
    private val source = "01234567-aaaa-4bbb-8ccc-000000000001"
    private val revision = "01234567-aaaa-4bbb-8ccc-000000000002"
    private val key = "appointment_${source}_$revision"

    @Test
    fun previousPrescriptionKeysRemainValid() {
        for (type in listOf("PRESCRIPTION_CREATED", "PRESCRIPTION_UPDATED")) {
            val notice = parseNotice("prescription_$source", type, source, 100, false)
            assertEquals(type, notice.type.name)
            assertEquals(100L, notice.createdAtMillis)
            assertFalse(notice.unread)
            assertNull(notice.revisionId)
        }
    }

    @Test
    fun appointmentKeysIdentifyEachRevision() {
        for (type in listOf("APPOINTMENT_CREATED", "APPOINTMENT_UPDATED", "APPOINTMENT_CANCELLED")) {
            val notice = parseNotice(key, type, source, 200, true)
            assertEquals(NoticeType.valueOf(type), notice.type)
            assertEquals(source, notice.sourceId)
            assertEquals(revision, notice.revisionId)
            assertTrue(notice.unread)
        }
    }

    @Test
    fun rejectsInvalidTypesKeysAndSources() {
        val prescription = "prescription_$source"
        for ((id, type) in listOf(
            prescription to "UNKNOWN", prescription to "APPOINTMENT_CREATED",
            key to "PRESCRIPTION_CREATED", key to "APPOINTMENT_COMPLETED",
            "prescription_$revision" to "PRESCRIPTION_UPDATED",
            "appointment_${revision}_$source" to "APPOINTMENT_UPDATED",
            "appointment_$source" to "APPOINTMENT_CREATED",
            "appointment_${source}_bad" to "APPOINTMENT_CANCELLED",
            "${key}_$revision" to "APPOINTMENT_UPDATED"
        )) {
            assertThrows(IllegalArgumentException::class.java) { parseNotice(id, type, source, 0, true) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseNotice("prescription_a/b", "PRESCRIPTION_CREATED", "a/b", 0, true)
        }
    }
}
