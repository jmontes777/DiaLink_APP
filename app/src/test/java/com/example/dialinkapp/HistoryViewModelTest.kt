package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.data.NurseReview
import com.example.dialinkapp.screens.patient.HistoryDetailState
import com.example.dialinkapp.screens.patient.HistoryState
import com.example.dialinkapp.screens.patient.HistoryViewModel
import com.example.dialinkapp.screens.patient.appearanceLabel
import com.example.dialinkapp.screens.patient.historyDateTime
import com.example.dialinkapp.screens.patient.historyDecimal
import com.example.dialinkapp.screens.patient.orificeLabel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Pruebas del historial del paciente con dobles en lugar de Firestore (solo lectura)
class HistoryViewModelTest {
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

    private fun record(id: String, recordedAt: Long, status: String = "PENDING", review: NurseReview? = null) =
        DailyRecord(id, "DL-TEST", "uid-ficticio", recordedAt, recordedAt, 70.5, 120, 80,
            "GOOD", status, null, review)

    private fun exchange(id: String, dailyRecordId: String, number: Long, start: Long) =
        Exchange(id, "DL-TEST", "uid-ficticio", dailyRecordId, start, start, start + 1000,
            number, 2000.0, "CLEAR")

    @Test
    fun historyStartsLoadingAndShowsRecords() {
        val records = listOf(record("b", 2000), record("a", 1000))
        val model = HistoryViewModel(testScope, { records }, { emptyList() })
        assertEquals(HistoryState.Loading, model.history.value)

        model.loadHistory()

        assertEquals(HistoryState.Loaded(records), model.history.value)
    }

    @Test
    fun emptyHistoryIsLoadedWithoutRecords() {
        val model = HistoryViewModel(testScope, { emptyList() }, { emptyList() })
        model.loadHistory()
        assertEquals(HistoryState.Loaded(emptyList()), model.history.value)
    }

    @Test
    fun errorThenRetryLoadsHistory() {
        var fail = true
        val model = HistoryViewModel(testScope, { if (fail) error("sin conexión") else listOf(record("a", 1)) }, { emptyList() })

        model.loadHistory()
        assertEquals(HistoryState.Error, model.history.value)

        fail = false
        model.loadHistory()
        assertTrue(model.history.value is HistoryState.Loaded)
    }

    @Test
    fun refreshShowsNewRecordsAndReviews() {
        var records = listOf(record("a", 1000))
        val model = HistoryViewModel(testScope, { records }, { emptyList() })
        model.loadHistory()

        records = listOf(record("b", 2000), record("a", 1000, "VALIDATED", NurseReview("uid-enf", 3000, "")))
        model.loadHistory()

        assertEquals(HistoryState.Loaded(records), model.history.value)
    }

    @Test
    fun olderResponseDoesNotReplaceNewerRefresh() {
        val slow = CompletableDeferred<List<DailyRecord>>()
        var calls = 0
        val newest = listOf(record("nuevo", 5))
        val model = HistoryViewModel(testScope, {
            calls++
            if (calls == 1) slow.await() else newest
        }, { emptyList() })

        model.loadHistory()
        model.loadHistory()
        slow.complete(listOf(record("antiguo", 1)))

        assertEquals(HistoryState.Loaded(newest), model.history.value)
    }

    @Test
    fun detailShowsRecordAndOnlyItsExchanges() {
        val requested = mutableListOf<String>()
        val model = HistoryViewModel(
            testScope,
            { listOf(record("b", 2000), record("a", 1000)) },
            { id -> requested += id; listOf(exchange("x1", id, 1, 10), exchange("x2", id, 2, 20)) }
        )

        model.loadDetail("a")

        val state = model.detail.value as HistoryDetailState.Loaded
        assertEquals("a", state.record.id)
        assertEquals(listOf("a"), requested)
        assertTrue(state.exchanges.all { it.dailyRecordId == "a" })
    }

    @Test
    fun exchangeWithoutStatusIsPending() {
        // Los intercambios anteriores sin campos de revisión se leen como pendientes
        assertEquals("PENDING", exchange("x", "a", 1, 0).status)
    }

    @Test
    fun unknownOrMissingRecordIsNotFound() {
        val model = HistoryViewModel(testScope, { listOf(record("a", 1)) }, { error("no debe consultarse") })

        model.loadDetail("otro")
        assertEquals(HistoryDetailState.NotFound, model.detail.value)

        model.loadDetail(null)
        assertEquals(HistoryDetailState.NotFound, model.detail.value)
    }

    @Test
    fun detailErrorCanBeRetried() {
        var fail = true
        val model = HistoryViewModel(testScope, { listOf(record("a", 1)) }, { if (fail) error("sin conexión") else emptyList() })

        model.loadDetail("a")
        assertEquals(HistoryDetailState.Error, model.detail.value)

        fail = false
        model.loadDetail("a")
        assertTrue(model.detail.value is HistoryDetailState.Loaded)
    }

    @Test
    fun labelsUseSpanishFormatAndMadridTime() {
        assertEquals("70,5", historyDecimal(70.5))
        assertEquals("2000", historyDecimal(2000.0))
        assertEquals("Regular", orificeLabel("MEDIUM"))
        assertEquals("Sin dato reconocido", orificeLabel("OTRO"))
        assertEquals("Hemático", appearanceLabel("HEMATIC"))
        // 31/12/2026 23:30 UTC es 01/01/2027 00:30 en Madrid (atraviesa medianoche)
        assertEquals("01/01/2027 · 00:30", historyDateTime(1_798_759_800_000L))
    }
}
