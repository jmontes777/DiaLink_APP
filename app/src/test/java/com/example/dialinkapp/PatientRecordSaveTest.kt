package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.screens.patient.DailyRecordData
import com.example.dialinkapp.screens.patient.ExchangeData
import com.example.dialinkapp.screens.patient.LiquidAppearance
import com.example.dialinkapp.screens.patient.OrificeStatus
import com.example.dialinkapp.screens.patient.RecordLiquidViewModel
import com.example.dialinkapp.screens.patient.RecordVitalSignsViewModel
import com.example.dialinkapp.screens.patient.SaveState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Pruebas del estado de guardado con un doble en lugar de Firestore
class PatientRecordSaveTest {
    private val testScope = CoroutineScope(Dispatchers.Unconfined)

    @Before
    fun executeLiveDataSynchronously() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread() = true
        })
    }

    @After
    fun resetLiveDataExecutor() {
        testScope.cancel()
        ArchTaskExecutor.getInstance().setDelegate(null)
    }

    @Test
    fun validDailyRecordIsSavedWithParsedValues() {
        val saved = mutableListOf<DailyRecordData>()
        val model = RecordVitalSignsViewModel(testScope) { saved += it }

        model.save("72,5", "120", "80", OrificeStatus.MEDIUM, "  ")

        assertEquals(SaveState.Saved, model.saveState.value)
        assertEquals(listOf(DailyRecordData(72.5, 120, 80, OrificeStatus.MEDIUM, null)), saved)
    }

    @Test
    fun invalidDailyRecordIsNotSent() {
        var calls = 0
        val model = RecordVitalSignsViewModel(testScope) { calls++ }

        model.save("", "120", "80", null, "")

        assertEquals(0, calls)
        assertEquals(SaveState.Idle, model.saveState.value)
        assertTrue(model.errors.value?.isValid == false)
    }

    @Test
    fun duplicateTapsWhileSavingSendOnlyOnce() {
        val pending = CompletableDeferred<Unit>()
        var calls = 0
        val model = RecordVitalSignsViewModel(testScope) { calls++; pending.await() }

        model.save("72", "120", "80", OrificeStatus.GOOD, "")
        assertEquals(SaveState.Saving, model.saveState.value)
        model.save("72", "120", "80", OrificeStatus.GOOD, "")
        model.onFormEdited()
        assertEquals(SaveState.Saving, model.saveState.value)

        pending.complete(Unit)
        assertEquals(SaveState.Saved, model.saveState.value)
        model.save("72", "120", "80", OrificeStatus.GOOD, "")
        assertEquals(1, calls)
    }

    @Test
    fun failedSaveShowsErrorAndRetryCanSucceed() {
        var fail = true
        var calls = 0
        val model = RecordVitalSignsViewModel(testScope) {
            calls++
            if (fail) error("sin conexión")
        }

        model.save("72", "120", "80", OrificeStatus.BAD, "")
        assertTrue(model.saveState.value is SaveState.Error)

        fail = false
        model.save("72", "120", "80", OrificeStatus.BAD, "")
        assertEquals(SaveState.Saved, model.saveState.value)
        assertEquals(2, calls)
    }

    @Test
    fun editingAfterSavingAllowsANewRecord() {
        var calls = 0
        val model = RecordVitalSignsViewModel(testScope) { calls++ }

        model.save("72", "120", "80", OrificeStatus.GOOD, "")
        model.onFormEdited()
        assertEquals(SaveState.Idle, model.saveState.value)
        model.save("73", "120", "80", OrificeStatus.GOOD, "")
        assertEquals(2, calls)
    }

    @Test
    fun validExchangeIsSavedAndInvalidIsNot() {
        val saved = mutableListOf<ExchangeData>()
        val model = RecordLiquidViewModel(testScope) { saved += it }

        model.save(null, "2000", LiquidAppearance.CLEAR)
        assertTrue(saved.isEmpty())

        model.save(2, "2000,5", LiquidAppearance.CLOUDY)
        assertEquals(SaveState.Saved, model.saveState.value)
        assertEquals(listOf(ExchangeData(2, 2000.5, LiquidAppearance.CLOUDY)), saved)
    }

    @Test
    fun failedExchangeShowsError() {
        val model = RecordLiquidViewModel(testScope) { error("sin conexión") }

        model.save(1, "1800", LiquidAppearance.HEMATIC)

        assertTrue(model.saveState.value is SaveState.Error)
    }
}
