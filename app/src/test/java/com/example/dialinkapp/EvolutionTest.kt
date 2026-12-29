package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.screens.patient.EvolutionPeriod
import com.example.dialinkapp.screens.patient.HistoryViewModel
import com.example.dialinkapp.screens.patient.chartRange
import com.example.dialinkapp.screens.patient.chartX
import com.example.dialinkapp.screens.patient.historyShortDate
import com.example.dialinkapp.screens.patient.recordsInPeriod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Pruebas de los datos de las gráficas de evolución (sin dibujar)
class EvolutionTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_797_760_000_000L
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

    private fun record(id: String, daysAgo: Long, weight: Double = 70.0) =
        DailyRecord(id, "DL-TEST", "uid-ficticio", 0L, now - daysAgo * day, weight, 120, 80,
            "GOOD", "PENDING", null)

    // El listado llega del más reciente al más antiguo, como en el historial.
    private val records = listOf(record("hoy", 0), record("semana", 6), record("mes", 20), record("antiguo", 90))

    @Test
    fun periodFiltersAndSortsOldestFirst() {
        assertEquals(listOf("semana", "hoy"), recordsInPeriod(records, EvolutionPeriod.WEEK, now).map { it.id })
        assertEquals(listOf("mes", "semana", "hoy"), recordsInPeriod(records, EvolutionPeriod.MONTH, now).map { it.id })
        assertEquals(listOf("antiguo", "mes", "semana", "hoy"), recordsInPeriod(records, EvolutionPeriod.ALL, now).map { it.id })
    }

    @Test
    fun weekAndMonthIncludeBothBoundsButExcludeFutureMeasurements() {
        val current = record("current", 0)
        val future = current.copy(id = "future", recordedAtMillis = now + 1)
        for (period in listOf(EvolutionPeriod.WEEK, EvolutionPeriod.MONTH)) {
            val first = record("first", checkNotNull(period.days).toLong())
            val readings = listOf(future, current, first)
            assertEquals(listOf(first, current), recordsInPeriod(readings, period, now))
        }
    }

    @Test
    fun emptyPeriodHasNoRecords() {
        assertEquals(emptyList<DailyRecord>(), recordsInPeriod(listOf(record("antiguo", 90)), EvolutionPeriod.WEEK, now))
    }

    @Test
    fun axisBoundsKeepCloseReadingsDistinctAndPressureLabelsWhole() {
        val (low, high) = chartRange(listOf(70.011, 70.012))
        assertTrue(low < 70.011 && high > 70.012)
        assertEquals(75.0 to 126.0, chartRange(listOf(80.0, 121.0)))
    }

    @Test
    fun rangeAddsMarginAndHandlesEqualValues() {
        val (min, max) = chartRange(listOf(60.0, 70.0))
        assertEquals(59.0, min, 0.0001)
        assertEquals(71.0, max, 0.0001)
        assertEquals(69.0 to 71.0, chartRange(listOf(70.0, 70.0)))
        assertEquals(0.0 to 1.0, chartRange(emptyList()))
    }

    @Test
    fun horizontalPositionFollowsDates() {
        assertEquals(0f, chartX(100, 100, 300), 0.0001f)
        assertEquals(0.5f, chartX(200, 100, 300), 0.0001f)
        assertEquals(1f, chartX(300, 100, 300), 0.0001f)
        // Con una sola fecha el punto queda centrado
        assertEquals(0.5f, chartX(100, 100, 100), 0.0001f)
    }

    @Test
    fun shortDateUsesMadridTime() {
        // 31/12/2026 23:30 UTC es 01/01 en Madrid
        assertEquals("01/01", historyShortDate(1_798_759_800_000L))
    }

    @Test
    fun periodStartsAtThirtyDaysAndCanChange() {
        val model = HistoryViewModel(testScope, { emptyList() }, { emptyList() })
        assertEquals(EvolutionPeriod.MONTH, model.period.value)
        model.selectPeriod(EvolutionPeriod.WEEK)
        assertEquals(EvolutionPeriod.WEEK, model.period.value)
    }
}
