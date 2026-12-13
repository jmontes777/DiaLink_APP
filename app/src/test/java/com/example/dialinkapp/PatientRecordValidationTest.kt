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
}
