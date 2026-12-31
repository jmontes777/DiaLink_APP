package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import com.example.dialinkapp.data.DailyRecordOption
import com.example.dialinkapp.data.Prescription
import com.example.dialinkapp.data.PrescriptionForm
import com.example.dialinkapp.repository.ExchangePrescriptionChanged
import com.example.dialinkapp.screens.patient.RecordListState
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

        model.save("72,5", "120", "80", OrificeStatus.MEDIUM, "  ", 1234L)

        assertTrue(model.saveState.value is SaveState.Saved)
        val record = saved.single()
        assertEquals(DailyRecordData(72.5, 120, 80, OrificeStatus.MEDIUM, null,
            record.id, 1234L), record)
        assertEquals(SaveState.Saved(record.id), model.saveState.value)
    }

    @Test
    fun missingAndFutureMeasurementsAreNotSent() {
        val saved = mutableListOf<DailyRecordData>()
        val model = RecordVitalSignsViewModel(testScope) { saved += it }
        for (time in listOf(null, System.currentTimeMillis() + 60_000L, System.currentTimeMillis() + 86_400_000L)) {
            model.save("70", "120", "80", OrificeStatus.GOOD, "", time)
            assertTrue(model.errors.value?.measurement != null)
            assertTrue(saved.isEmpty())
        }
    }

    @Test
    fun invalidDailyRecordIsNotSent() {
        var calls = 0
        val model = RecordVitalSignsViewModel(testScope) { calls++ }

        model.save("", "120", "80", null, "", 1234L)

        assertEquals(0, calls)
        assertEquals(SaveState.Idle, model.saveState.value)
        assertTrue(model.errors.value?.isValid == false)
    }

    @Test
    fun duplicateTapsWhileSavingSendOnlyOnce() {
        val pending = CompletableDeferred<Unit>()
        var calls = 0
        val model = RecordVitalSignsViewModel(testScope) { calls++; pending.await() }

        model.save("72", "120", "80", OrificeStatus.GOOD, "", 1234L)
        assertEquals(SaveState.Saving, model.saveState.value)
        model.save("72", "120", "80", OrificeStatus.GOOD, "", 1234L)
        model.onFormEdited()
        assertEquals(SaveState.Saving, model.saveState.value)

        pending.complete(Unit)
        assertTrue(model.saveState.value is SaveState.Saved)
        model.save("72", "120", "80", OrificeStatus.GOOD, "", 1234L)
        assertEquals(1, calls)
    }

    @Test
    fun failedSaveShowsErrorAndRetryCanSucceed() {
        val attempts = mutableListOf<DailyRecordData>()
        var fail = true
        var calls = 0
        val model = RecordVitalSignsViewModel(testScope) {
            calls++
            attempts += it
            if (fail) error("sin conexión")
        }

        model.save("72", "120", "80", OrificeStatus.BAD, "", 1234L)
        assertTrue(model.saveState.value is SaveState.Error)

        fail = false
        model.save("72", "120", "80", OrificeStatus.BAD, "", 1234L)
        assertTrue(model.saveState.value is SaveState.Saved)
        assertEquals(2, calls)
        assertEquals(attempts.first(), attempts.last())
    }

    @Test
    fun lateEditCannotResubmitConfirmedRecord() {
        val ids = mutableListOf<String>()
        val model = RecordVitalSignsViewModel(testScope) { ids += it.id }

        model.save("72", "120", "80", OrificeStatus.GOOD, "", 1234L)
        model.onFormEdited()
        assertEquals(SaveState.Saved(ids.single()), model.saveState.value)
        model.save("73", "120", "80", OrificeStatus.GOOD, "", 1234L)
        assertEquals(1, ids.size)
    }

    private val options = listOf(DailyRecordOption("first", 1L), DailyRecordOption("second", 2L))

    @Test
    fun validExchangeIsSavedAndInvalidIsNot() {
        val saved = mutableListOf<ExchangeData>()
        val model = RecordLiquidViewModel(testScope, { options }) { saved += it }

        model.save(null, "2000", LiquidAppearance.CLEAR, "first", 1L, 2L)
        assertTrue(saved.isEmpty())

        model.save(2, "2000,5", LiquidAppearance.CLOUDY, "second", 1L, 2L)
        assertTrue(model.saveState.value is SaveState.Saved)
        val id = saved.single().id
        assertEquals(ExchangeData(2, 2000.5, LiquidAppearance.CLOUDY, "second", 1L, 2L, id), saved.single())
    }

    @Test
    fun failedExchangeShowsError() {
        val model = RecordLiquidViewModel(testScope, { options }) { error("sin conexión") }

        model.save(1, "1800", LiquidAppearance.HEMATIC, "first", 1L, 2L)

        assertTrue(model.saveState.value is SaveState.Error)
    }

    @Test
    fun exchangeRequiresSelectableRecordAndOrderedTimes() {
        var calls = 0
        val model = RecordLiquidViewModel(testScope, { options }) { calls++ }
        model.save(1, "1", LiquidAppearance.CLEAR, "unknown", 1L, 2L)
        assertTrue(model.errors.value?.dailyRecord != null)
        model.save(1, "1", LiquidAppearance.CLEAR, "first", null, 2L)
        assertTrue(model.errors.value?.interval != null)
        model.save(1, "1", LiquidAppearance.CLEAR, "first", 3L, 2L)
        assertTrue(model.errors.value?.interval != null)
        model.save(0, "1", LiquidAppearance.CLEAR, "first", 1L, 2L)
        assertEquals(0, calls)
    }

    private val current = Prescription("v2", "v1", "doctor", 120_000L,
        PrescriptionForm("5", "1500", "Ejemplo", "2"))

    @Test
    fun applicablePrescriptionUsesStartAndNeverFillsDrainedVolume() {
        val saved = mutableListOf<ExchangeData>()
        val model = RecordLiquidViewModel(testScope, { options }) { saved += it }
        fun submit(number: Long?, amount: String) =
            model.save(number, amount, LiquidAppearance.CLEAR, "first", 120_000L, 180_000L, current)
        submit(null, "123")
        submit(6, "123")
        submit(5, "")
        assertTrue(saved.isEmpty())
        submit(5, "123,5")
        assertEquals("v2", saved.single().prescriptionVersionId)
        assertEquals(123.5, saved.single().drainedVolumeMl, 0.0)
    }

    @Test
    fun unknownPrescriptionDoesNotLimitOrLinkEarlierStartEvenIfEndIsLater() {
        for (version in listOf(null, current, current.copy(hasSubMillisecondPrecision = true))) {
            val saved = mutableListOf<ExchangeData>()
            val model = RecordLiquidViewModel(testScope, { options }) { saved += it }
            val start = if (version?.hasSubMillisecondPrecision == true) 120_000L else 60_000L
            model.save(7, "12", LiquidAppearance.CLEAR, "first", start, 180_000L, version)
            assertEquals(null, saved.single().prescriptionVersionId)
            assertEquals(7L, saved.single().exchangeNumber)
        }
        assertEquals(null, current.applicableAt(180_000L, now = 150_000L))
    }

    @Test
    fun changedPrescriptionRequiresReviewBeforeRetry() {
        val attempts = mutableListOf<ExchangeData>()
        val model = RecordLiquidViewModel(testScope, { options }) {
            attempts += it
            if (attempts.size == 1) throw ExchangePrescriptionChanged()
        }
        fun submit(version: Prescription) =
            model.save(5, "321", LiquidAppearance.CLEAR, "first", 120_000L, 180_000L, version)
        submit(current)
        assertTrue(model.saveState.value is SaveState.Error)
        submit(current.copy(versionId = "v3", effectiveAtMillis = 130_000L))
        assertEquals(listOf("v2", null), attempts.map { it.prescriptionVersionId })
        assertTrue(model.saveState.value is SaveState.Saved)
    }

    @Test
    fun retryLoadingDistinguishesErrorFromEmptyList() {
        var attempts = 0
        val model = RecordLiquidViewModel(testScope, {
            if (++attempts == 1) error("sin conexión")
            emptyList()
        }) { error("sin registro") }
        assertEquals(RecordListState.Error, model.records.value)
        model.reload()
        assertEquals(RecordListState.Loaded(emptyList()), model.records.value)
    }

    @Test
    fun exchangeRetryReusesIdUntilConfirmed() {
        val attempts = mutableListOf<ExchangeData>()
        val confirmation = CompletableDeferred<Unit>()
        val model = RecordLiquidViewModel(testScope, { options }) {
            attempts += it
            if (attempts.size == 1) error("respuesta perdida")
            confirmation.await()
        }
        fun submit() = model.save(1, "10", LiquidAppearance.CLEAR, "first", 1L, 2L)
        submit()
        assertTrue(model.saveState.value is SaveState.Error)
        submit()
        submit()
        assertEquals(SaveState.Saving, model.saveState.value)
        confirmation.complete(Unit)
        model.onFormEdited()
        submit()
        assertEquals(2, attempts.size)
        assertEquals(attempts.first(), attempts.last())
        assertEquals(SaveState.Saved(attempts.first().id), model.saveState.value)
    }
}
