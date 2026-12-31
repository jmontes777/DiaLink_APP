package com.example.dialinkapp

import com.example.dialinkapp.data.PrescriptionForm
import org.junit.Assert.*
import org.junit.Test

class PrescriptionFormTest {
    private val form = PrescriptionForm("5", "123,5", "Solución ficticia", "1.25")

    @Test
    fun blankFormRequiresExactlyFourFields() {
        assertEquals(setOf("exchangesPerDay", "infusionVolumeMl", "solutionType", "dwellHours"),
            PrescriptionForm().errors().keys)
        assertTrue(form.copy(solutionType = "\t\u00a0\u200b\n").errors().containsKey("solutionType"))
        assertTrue(form.copy(solutionType = "Texto\nvisible").errors().isEmpty())
    }

    @Test
    fun rejectNonPositiveNonFiniteAndMalformedValues() {
        for (text in listOf("-1", "0", "NaN", "Infinity", "0,0", "3,2.1", "1f", "9".repeat(400))) {
            val errors = form.copy(infusionVolumeMl = text, dwellHours = text).errors()
            assertEquals(setOf("infusionVolumeMl", "dwellHours"), errors.keys)
        }
        for (text in listOf("0", "-1", "1,5", "1.0", "9223372036854775808")) {
            assertTrue("exchangesPerDay" in form.copy(exchangesPerDay = text).errors())
        }
    }

    @Test
    fun acceptMoreThanThreeAndPreserveUnitsAndOptionalText() {
        val fields = form.copy(diet = " ", physicalActivity = "Actividad ficticia").fields()
        assertEquals(mapOf("exchangesPerDay" to 5L, "infusionVolumeMl" to 123.5,
            "dwellHours" to 1.25, "solutionType" to form.solutionType,
            "physicalActivity" to "Actividad ficticia"), fields)
        assertEquals(form.copy(dwellHours = "1,25", physicalActivity = "Actividad ficticia"),
            PrescriptionForm.fromFields(fields))
    }

    @Test
    fun readIntegerVolumesAndSmallDecimalsWithoutLosingPrecision() {
        val fields = form.fields() + mapOf("infusionVolumeMl" to Long.MAX_VALUE, "dwellHours" to 0.00001)
        val loaded = PrescriptionForm.fromFields(fields)
        assertEquals(Long.MAX_VALUE.toString(), loaded.infusionVolumeMl)
        assertEquals("0,00001", loaded.dwellHours)
        assertEquals(fields, loaded.fields())
        assertThrows(IllegalStateException::class.java) {
            PrescriptionForm.fromFields(fields + ("dwellHours" to -1L))
        }
    }
}
