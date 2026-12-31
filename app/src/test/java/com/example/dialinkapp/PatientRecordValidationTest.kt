package com.example.dialinkapp

import com.example.dialinkapp.screens.patient.LiquidAppearance
import com.example.dialinkapp.screens.patient.OrificeStatus
import com.example.dialinkapp.screens.patient.parseDecimal
import com.example.dialinkapp.screens.patient.validateLiquid
import com.example.dialinkapp.screens.patient.validateVitalSigns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.example.dialinkapp.screens.patient.madridTime
import com.example.dialinkapp.screens.patient.pickerDay
import java.time.Instant

// Pruebas de la validación técnica de los formularios del paciente (sin límites clínicos)
class PatientRecordValidationTest {

    @Test
    fun parseDecimalAcceptsSpanishComma() {
        assertEquals(72.5, parseDecimal("72,5")!!, 0.0001)
        assertEquals(72.5, parseDecimal(" 72.5 ")!!, 0.0001)
        assertNull(parseDecimal("setenta"))
    }

    @Test
    fun completeVitalSignsAreValid() {
        val errors = validateVitalSigns("72,5", "120", "80", OrificeStatus.GOOD)
        assertTrue(errors.isValid)
    }

    @Test
    fun emptyVitalSignsReportEveryRequiredField() {
        val errors = validateVitalSigns("", " ", "", null)
        assertFalse(errors.isValid)
        assertNotNull(errors.weight)
        assertNotNull(errors.systolic)
        assertNotNull(errors.diastolic)
        assertNotNull(errors.orifice)
    }

    @Test
    fun invalidNumbersAreRejected() {
        val errors = validateVitalSigns("abc", "120,5", "0", OrificeStatus.BAD)
        assertNotNull(errors.weight)
        assertNotNull(errors.systolic)
        assertNotNull(errors.diastolic)
        assertNull(errors.orifice)
    }

    @Test
    fun completeExchangeIsValid() {
        assertTrue(validateLiquid(1, "2000", LiquidAppearance.CLEAR).isValid)
        assertTrue(validateLiquid(3, "1850,5", LiquidAppearance.HEMATIC).isValid)
    }

    @Test
    fun exchangeRequiresNumberVolumeAndAppearance() {
        val errors = validateLiquid(null, "-5", null)
        assertFalse(errors.isValid)
        assertNotNull(errors.exchangeNumber)
        assertNotNull(errors.amount)
        assertNotNull(errors.appearance)
    }

    @Test
    fun decimalsMustBeFinite() {
        for (text in listOf("1e309", "NaN", "Infinity", "-Infinity")) {
            assertNull(parseDecimal(text))
            assertFalse(validateVitalSigns(text, "1", "1", OrificeStatus.GOOD).isValid)
            assertFalse(validateLiquid(1, text, LiquidAppearance.CLEAR).isValid)
        }
    }

    @Test
    fun exchangeOptionsMatchSelector() {
        for (number in listOf(-1L, 0L)) {
            assertFalse(validateLiquid(number, "1", LiquidAppearance.CLEAR).isValid)
        }
        for (number in listOf(1L, 4L, 8L, Long.MAX_VALUE)) {
            assertTrue(validateLiquid(number, "1", LiquidAppearance.CLEAR).isValid)
        }
        assertTrue(validateLiquid(5, "1", LiquidAppearance.CLEAR, 5).isValid)
        assertFalse(validateLiquid(5, "1", LiquidAppearance.CLEAR, 2).isValid)
    }

    @Test
    fun madridMidnightUsesTheNextCalendarDay() {
        val start = Instant.parse("2026-12-12T22:50:00Z").toEpochMilli()
        val end = Instant.parse("2026-12-12T23:10:00Z").toEpochMilli()
        assertEquals(start, madridTime(pickerDay(start), 23 * 60 + 50))
        assertEquals(end, madridTime(pickerDay(end), 10))
        assertNull(madridTime(pickerDay(start), null))
    }

    @Test
    fun daylightSavingGapIsNotSilentlyShifted() {
        val day = Instant.parse("2026-03-29T00:00:00Z").toEpochMilli()
        assertNull(madridTime(day, 150))
        assertEquals(day + 90 * 60_000, madridTime(day, 210))
    }
}
