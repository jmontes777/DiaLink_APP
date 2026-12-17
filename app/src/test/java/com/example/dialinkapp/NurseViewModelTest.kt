package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.data.AssignedPatient
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.data.Incident
import com.example.dialinkapp.data.IncidentSource
import com.example.dialinkapp.data.NurseReview
import com.example.dialinkapp.data.ReferralTarget
import com.example.dialinkapp.data.ReviewResult
import com.example.dialinkapp.data.validIncidentReason
import com.example.dialinkapp.screens.nurse.NurseState
import com.example.dialinkapp.screens.nurse.NurseViewModel
import com.example.dialinkapp.screens.nurse.ReferralStep
import com.example.dialinkapp.screens.nurse.ReviewStep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NurseViewModelTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val patients = listOf(
        AssignedPatient("a", "1", "Óscar", "Núñez Díaz"),
        AssignedPatient("b", "2", "María", "Álvarez"),
        AssignedPatient("c", "3", "Ana", "Álvarez"),
        AssignedPatient("d", "4", "José", "Benítez")
    )

    private val daily = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "PENDING", null)
    private val exchange = Exchange("r", "a", "1", "r", 0, 0, 1, 1, 500.0, "CLEAR")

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
        scope.cancel()
        ArchTaskExecutor.getInstance().setDelegate(null)
    }

    @Test
    fun recordsRequireAssignmentAndExchangesRequireARecordFromThatList() {
        val patient = patients.first()
        val daily = DailyRecord("r", patient.id, patient.uid, 0, 0, 65.5, 120, 80, "GOOD", "PENDING", null)
        val take = Exchange("e", patient.id, patient.uid, daily.id, 0, 0, 1, 1, 500.0, "CLEAR")
        var reads = 0
        val model = NurseViewModel(scope, readRecords = {
            reads++
            check(it == patient)
            listOf(daily)
        }, readExchanges = {
            check(it == daily)
            listOf(take)
        }) { "Marta" to listOf(patient) }
        model.loadPatients("nurse")
        model.loadRecords("foreign")
        assertNull(model.clinical.value)
        assertEquals(0, reads)
        model.loadRecords(patient.id)
        model.selectRecord("foreign")
        assertNull(model.clinical.value?.selected)
        model.selectRecord(daily.id)
        assertEquals(listOf(take), model.clinical.value?.exchanges)
        model.backToRecords()
        assertTrue(model.clinical.value!!.exchanges.isEmpty())
        assertEquals(listOf(daily), model.clinical.value?.records)
        assertEquals(1, reads)
        model.clearSession()
        assertNull(model.clinical.value)
    }

    @Test
    fun reviewRequiresConfirmationAndPreservesNotesUntilTheServerResponds() {
        val daily = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "PENDING", "Original")
        val server = CompletableDeferred<ReviewResult>()
        var calls = 0
        val model = NurseViewModel(scope, { listOf(daily) }, { emptyList() }, { record, exchange, notes ->
            assertEquals(daily, record)
            assertNull(exchange)
            assertEquals("Ejemplo", notes)
            if (++calls == 1) error("sin conexión")
            server.await()
        }) { "Marta" to patients }
        fun state() = model.clinical.value!!
        model.loadPatients("nurse")
        model.loadRecords("a")
        model.selectRecord("r")
        model.openReview("unknown")
        assertNull(state().dialog)
        model.openReview(null)
        model.editNotes("a".repeat(1001))
        model.confirmReview()
        model.dismissReview()
        model.confirmReview()
        assertEquals(0, calls)
        model.openReview(null)
        model.editNotes("Ejemplo")
        assertEquals(0, calls)
        model.confirmReview()
        assertEquals(ReviewStep.ERROR, state().dialog?.step)
        assertEquals("Ejemplo", state().dialog?.notes)
        model.confirmReview()
        model.confirmReview()
        model.dismissReview()
        assertEquals(2, calls)
        assertEquals(ReviewStep.SAVING, state().dialog?.step)
        assertEquals(daily, state().selected)
        val saved = NurseReview("nurse", 123, "Ejemplo")
        server.complete(ReviewResult(saved, true))
        assertEquals(ReviewStep.SAVED, state().dialog?.step)
        assertEquals(saved, state().selected?.review)
        assertEquals("Original", state().selected?.notes)
        assertEquals(state().selected, state().records.single())
        model.dismissReview()
        model.openReview(null)
        model.confirmReview()
        assertNull(state().dialog)
        assertEquals(2, calls)
    }

    @Test
    fun pendingFilterIncludesLaterExchangesAndKeepsEachReviewSeparate() {
        val saved = NurseReview("nurse", 100, "Constantes")
        val daily = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "VALIDATED", null, saved)
        val take = Exchange("e", "a", "1", daily.id, 0, 0, 1, 1, 500.0, "CLEAR")
        val prior = NurseReview("nurse", 200, "Ya guardada")
        val model = NurseViewModel(scope, { listOf(daily, daily.copy(id = "done")) }, {
            if (it.id == daily.id) listOf(take, take.copy(id = "other", status = "VALIDATED", review = prior))
            else emptyList()
        }, { _, exchange, _ ->
            assertEquals(take, exchange)
            ReviewResult(prior, false)
        }) { "Marta" to patients }
        fun state() = model.clinical.value!!
        model.loadPatients("nurse")
        model.loadRecords("a", pendingOnly = true)
        assertEquals(listOf(daily), state().visibleRecords)
        assertEquals(1, state().pendingExchanges?.get("r"))
        model.selectRecord("r")
        model.openReview(null)
        model.openReview("other")
        assertNull(state().dialog)
        model.openReview("e")
        model.editNotes("Segundo intento")
        model.confirmReview()
        assertEquals(ReviewStep.ALREADY_REVIEWED, state().dialog?.step)
        assertEquals(prior, state().exchanges.first().review)
        assertEquals(daily, state().selected)
        model.dismissReview()
        model.backToRecords()
        assertTrue(state().visibleRecords.isEmpty())
    }

    @Test
    fun reviewCannotRestoreNotesAfterSignOut() {
        val daily = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "PENDING", null)
        val server = CompletableDeferred<ReviewResult>()
        val model = NurseViewModel(scope, { listOf(daily) }, { emptyList() }, { _, _, _ ->
            server.await()
        }) { "Marta" to patients }
        model.loadPatients("nurse")
        model.loadRecords("a")
        model.selectRecord("r")
        model.openReview(null)
        model.editNotes("Ejemplo")
        model.confirmReview()
        model.clearSession()
        server.complete(ReviewResult(NurseReview("nurse", 100, "Ejemplo"), true))
        assertNull(model.clinical.value)
    }

    @Test
    fun referralRequiresVisibleReasonAndOnlySavesOnceAfterConfirmation() {
        val response = CompletableDeferred<Boolean>()
        val target = CompletableDeferred<ReferralTarget>()
        var sends = 0
        val model = NurseViewModel(scope, { listOf(daily) }, { listOf(exchange) },
            readTarget = { target.await() },
            sendIncident = { source, doctor, reason ->
                assertEquals("EXCHANGE_r", source.incidentId)
                assertEquals("doctor", doctor)
                assertEquals("Consulta", reason)
                sends++
                response.await()
            }) { "Marta" to patients }
        fun state() = model.clinical.value!!
        model.loadPatients("nurse")
        model.loadRecords("a")
        model.selectRecord("r")
        model.openReferral("foreign")
        assertNull(state().referral)
        model.openReferral("r")
        assertEquals(ReferralStep.LOADING, state().referral?.step)
        model.confirmReferral()
        target.complete(ReferralTarget("doctor", false))
        for (invalid in listOf("", " \t\n", "\u00a0\u200b", "x".repeat(1001))) {
            model.editReason(invalid)
            model.confirmReferral()
        }
        assertTrue(validIncidentReason("á".repeat(1000)))
        model.editReason("Consulta")
        assertEquals(0, sends)
        model.confirmReferral()
        model.confirmReferral()
        model.dismissReferral()
        assertEquals(1, sends)
        assertEquals(ReferralStep.SAVING, state().referral?.step)
        response.complete(true)
        assertEquals(ReferralStep.SENT, state().referral?.step)
        assertEquals(daily, state().selected)
        assertEquals(listOf(exchange), state().exchanges)
        model.dismissReferral()
        model.openReferral("r")
        assertNull(state().referral)
        model.openReferral(null)
        assertEquals("DAILY_RECORD_r", state().referral?.source?.incidentId)
    }

    @Test
    fun failedReferralKeepsReasonAndRefreshesTheRecipientBeforeRetry() {
        var reads = 0
        var sends = 0
        val validated = daily.copy(status = "VALIDATED", review = NurseReview("nurse", 1, "Original"))
        val model = NurseViewModel(scope, { listOf(validated) }, { emptyList() },
            readTarget = { ReferralTarget("doctor${++reads}", false) },
            sendIncident = { source, doctor, reason ->
                assertEquals(IncidentSource(validated, null), source)
                assertEquals("Consulta", reason)
                assertEquals("doctor${++sends}", doctor)
                if (sends == 1) error("sin conexión")
                false
            }) { "Marta" to patients }
        fun draft() = model.clinical.value!!.referral!!
        model.loadPatients("nurse")
        model.loadRecords("a")
        model.selectRecord("r")
        model.openReferral(null)
        model.editReason("Consulta")
        model.confirmReferral()
        assertEquals(ReferralStep.ERROR, draft().step)
        assertEquals("Consulta", draft().reason)
        model.confirmReferral()
        assertEquals("doctor2", draft().nephrologistId)
        assertEquals("Consulta", draft().reason)
        assertEquals(1, sends)
        model.confirmReferral()
        assertEquals(ReferralStep.ALREADY_SENT, draft().step)
        assertEquals(validated, model.clinical.value?.selected)
    }

    @Test
    fun missingRecipientAndExistingIncidentPreventSubmission() {
        var existing = false
        val model = NurseViewModel(scope, { listOf(daily) }, { emptyList() },
            readTarget = { ReferralTarget(null, existing) },
            sendIncident = { _, _, _ -> throw AssertionError("Envío inesperado") }) { "Marta" to patients }
        model.loadPatients("nurse")
        model.loadRecords("a")
        model.selectRecord("r")
        model.openReferral(null)
        model.editReason("Ejemplo")
        existing = true
        model.confirmReferral()
        assertEquals(ReferralStep.ALREADY_SENT, model.clinical.value?.referral?.step)
        model.confirmReferral()
        model.clearSession()
        assertNull(model.clinical.value)
    }

    @Test
    fun incidentListClearsOnErrorAndCannotReturnAfterLogout() {
        val pending = CompletableDeferred<List<Incident>>()
        val entry = Incident("DAILY_RECORD_r", patients.first(), "DAILY_RECORD", "r", "r", "nurse", 1, "Ejemplo", "OPEN")
        var reads = 0
        val model = NurseViewModel(scope, readIncidents = {
            when (++reads) {
                1 -> listOf(entry)
                2 -> error("sin conexión")
                else -> pending.await()
            }
        })
        model.loadIncidents()
        assertEquals(listOf(entry), model.incidents.value?.incidents)
        model.loadIncidents()
        assertTrue(model.incidents.value!!.error && model.incidents.value!!.incidents.isEmpty())
        model.loadIncidents()
        model.loadIncidents()
        assertEquals(3, reads)
        assertTrue(model.incidents.value!!.loading)
        model.clearSession()
        pending.complete(listOf(entry))
        assertTrue(model.incidents.value!!.incidents.isEmpty())
    }

    @Test
    fun pendingExchangeCannotRestoreClinicalDataAfterSignOut() {
        val pending = CompletableDeferred<Unit>()
        val daily = DailyRecord("r", "a", "1", 0, 0, 65.5, 120, 80, "GOOD", "PENDING", null)
        val model = NurseViewModel(scope, { listOf(daily) }, {
            pending.await()
            emptyList()
        }) { "Marta" to patients }
        model.loadPatients("nurse")
        model.loadRecords("a")
        model.selectRecord("r")
        assertTrue(model.clinical.value!!.loading)
        model.clearSession()
        model.loadPatients("other")
        pending.complete(Unit)
        assertNull(model.clinical.value)
    }

    @Test
    fun searchUsesOnlyTheSortedListAndKeepsTotal() {
        var calls = 0
        val model = NurseViewModel(scope) {
            calls++
            "Marta" to patients
        }
        fun loaded() = model.state.value as NurseState.Loaded

        model.loadPatients("nurse")
        assertEquals(listOf("c", "b", "d", "a"), loaded().matches.map { it.id })
        model.search("ALVAREZ")
        assertEquals(listOf("c", "b"), loaded().matches.map { it.id })
        model.search("   diaz  OSCar ")
        assertEquals(listOf(patients.first()), loaded().matches)
        model.search("mar")
        assertEquals(listOf(patients[1]), loaded().matches)
        model.search("otra persona")
        assertTrue(loaded().matches.isEmpty())
        assertEquals(4, loaded().patients.size)
        model.search(" ")
        assertEquals(loaded().patients, loaded().matches)
        assertEquals(1, calls)
    }

    @Test
    fun retryDistinguishesFailedRequestFromEmptyList() {
        var calls = 0
        val model = NurseViewModel(scope) {
            if (++calls == 1) error("sin conexión")
            null to emptyList()
        }
        model.loadPatients("nurse")
        assertEquals(NurseState.Error, model.state.value)
        model.loadPatients("nurse")
        assertEquals(NurseState.Loaded(null, emptyList()), model.state.value)
    }

    @Test
    fun clearSessionDropsNamesAndSearchBeforeAnotherLogin() {
        val model = NurseViewModel(scope) { uid ->
            if (uid == "first") "Marta" to patients else "Sara" to emptyList()
        }
        model.loadPatients("first")
        model.search("Ana")
        model.clearSession()
        assertEquals(NurseState.Loading, model.state.value)
        model.loadPatients("second")
        assertEquals(NurseState.Loaded("Sara", emptyList()), model.state.value)
    }

    @Test
    fun pendingLoadIsNotDuplicatedAndCannotReplaceNextSession() {
        val pending = CompletableDeferred<Unit>()
        var calls = 0
        val model = NurseViewModel(scope) { uid ->
            calls++
            if (uid == "first") {
                pending.await()
                "Marta" to patients
            } else "Sara" to emptyList()
        }
        model.loadPatients("first")
        model.loadPatients("first")
        assertEquals(1, calls)
        assertEquals(NurseState.Loading, model.state.value)
        model.clearSession()
        model.loadPatients("second")
        pending.complete(Unit)
        assertEquals(NurseState.Loaded("Sara", emptyList()), model.state.value)
    }
}
