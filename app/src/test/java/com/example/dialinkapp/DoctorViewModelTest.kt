package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.data.*
import com.example.dialinkapp.screens.doctor.DoctorViewModel
import com.example.dialinkapp.screens.nurse.NurseState
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DoctorViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val patient = AssignedPatient("a", "1", "María", "Pérez")
    private val daily = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "VALIDATED",
        null, NurseReview("n", 1, "Revisado"))
    private val take = Exchange("r", "a", "1", "r", 0, 0, 1, 1, 500.0, "CLEAR")
    private val incident = Incident("EXCHANGE_r", patient, "EXCHANGE", "r", "r", "n", 2, "Consulta", "OPEN")

    @Before
    fun setup() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread() = true
        })
    }

    @After
    fun finish() {
        scope.cancel()
        ArchTaskExecutor.getInstance().setDelegate(null)
    }

    @Test
    fun searchAndClinicalSelectionStayWithinAssignment() {
        var reads = 0
        val model = DoctorViewModel("doctor", scope, readPanel = { "Luz" to listOf(patient) },
            readRecords = { reads++; listOf(daily) }, readExchanges = { listOf(take) })
        model.loadPanel()
        model.search("perez MARIA")
        assertEquals(listOf(patient), (model.panel.value as NurseState.Loaded).matches)
        model.openPatient("foreign")
        assertNull(model.report.value)
        assertEquals(0, reads)
        model.openPatient("a")
        model.selectRecord("foreign")
        assertNull(model.report.value?.selected)
        model.selectRecord("r")
        assertEquals("Revisado", model.report.value?.selected?.review?.nurseNotes)
        assertEquals("PENDING", model.report.value?.exchanges?.single()?.status)
        model.backToRecords()
        assertEquals(listOf(daily), model.report.value?.records)
        assertNull(model.report.value?.selected)
    }

    @Test
    fun sameIdInTwoCollectionsSelectsOnlyTheReferredSource() {
        val other = incident.copy(id = "DAILY_RECORD_r", sourceType = "DAILY_RECORD")
        var reads = 0
        val model = DoctorViewModel("doctor", scope, readIncidents = { listOf(incident, other) },
            readRecords = { listOf(daily) }, readExchanges = { reads++; listOf(take.copy(id = "x"), take) })
        model.loadIncidents()
        model.openIncident("missing")
        assertNull(model.report.value)
        model.openIncident(other.id)
        assertEquals(daily, model.report.value?.selected)
        assertEquals(0, reads)
        model.openIncident(incident.id)
        assertEquals(listOf(take), model.report.value?.exchanges)
        assertEquals(1, reads)
    }

    @Test
    fun invalidLinksAndMissingSourcesFailClosedAndCanRetry() {
        var items = listOf(take.copy(patientUid = "foreign"))
        val model = DoctorViewModel("doctor", scope, readIncidents = { listOf(incident) },
            readRecords = { listOf(daily) }, readExchanges = { items })
        model.loadIncidents()
        model.openIncident(incident.id)
        for (invalid in listOf(items, listOf(take.copy(dailyRecordId = "other")), emptyList())) {
            items = invalid
            model.retry()
            assertTrue(model.report.value!!.error)
            assertNull(model.report.value?.selected)
        }
        items = listOf(take)
        model.retry()
        assertEquals(listOf(take), model.report.value?.exchanges)
    }

    @Test
    fun logoutDiscardsSearchAndLateResults() {
        val result = CompletableDeferred<List<DailyRecord>>()
        val model = DoctorViewModel("doctor", scope, readPanel = { "Luz" to listOf(patient) },
            readIncidents = { listOf(incident) }, readRecords = { result.await() })
        model.loadPanel()
        model.search("María")
        model.loadIncidents()
        model.openIncident(incident.id)
        assertTrue(model.report.value!!.loading)
        model.clearSession()
        result.complete(listOf(daily))
        assertNull(model.report.value)
        assertTrue(model.incidents.value!!.incidents.isEmpty())
        assertEquals(NurseState.Loading, model.panel.value)
    }
}
