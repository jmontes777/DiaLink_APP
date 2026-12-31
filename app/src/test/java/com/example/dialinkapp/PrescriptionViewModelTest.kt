package com.example.dialinkapp

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.example.dialinkapp.data.*
import com.example.dialinkapp.screens.doctor.*
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PrescriptionViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val form = PrescriptionForm("6", "123,4", "A", "1", diet = "Texto de prueba")
    private val first = Prescription("v1", null, "doctor", 100, form)
    private val second = Prescription("v2", "v1", "doctor", 200, form.copy(solutionType = "B"))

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

    private val PrescriptionViewModel.screen get() = checkNotNull(state.value)

    @Test
    fun failedReadIsNotAnEmptyPrescription() {
        var attempts = 0
        val model = PrescriptionViewModel("doctor", "a", scope, readCurrent = {
            if (++attempts == 1) error("Sin conexión")
            null
        })
        model.startForm()
        assertNotNull(model.screen.error)
        assertEquals(PrescriptionPage.CURRENT, model.screen.page)
        model.refresh()
        model.startForm()
        assertEquals(PrescriptionForm(), model.screen.form)
        model.review()
        assertEquals(4, model.screen.errors.size)
        assertNull(model.screen.request)
    }

    @Test
    fun doubleTapAndLostResponseUseOneIdAndKeepDraft() {
        val pending = CompletableDeferred<Unit>()
        val sent = mutableListOf<Publication>()
        val model = PrescriptionViewModel("doctor", "a", scope, readCurrent = { null }, publish = { id, request ->
            assertEquals("a", id)
            sent.add(request)
            if (sent.size == 1) {
                pending.await()
                error("Respuesta perdida")
            }
            PublicationResult(first.copy(versionId = request.versionId), false)
        })
        model.startForm()
        model.edit(form)
        model.review()
        model.confirm()
        model.confirm()
        model.back()
        assertTrue(model.screen.loading)
        assertNull(sent.single().previousVersionId)
        pending.complete(Unit)
        assertNotNull(model.screen.error)
        assertEquals(form, model.screen.form)
        model.confirm()
        assertEquals(2, sent.size)
        assertEquals(sent.first(), sent.last())
        assertEquals(sent.first().versionId, model.screen.current?.versionId)
        assertNull(model.screen.request)
    }

    @Test
    fun conflictRequiresASecondReviewAgainstLatestVersion() {
        val sent = mutableListOf<Publication>()
        val model = PrescriptionViewModel("doctor", "a", scope, readCurrent = { first }, publish = { _, request ->
            sent.add(request)
            PublicationResult(second, true)
        })
        model.startForm()
        assertEquals(first.treatment, model.screen.form)
        model.review()
        assertNotNull(model.screen.error)
        val draft = form.copy(diet = "")
        model.edit(draft)
        model.review()
        model.confirm()
        model.confirm()
        assertEquals(first.versionId, sent.single().previousVersionId)
        assertEquals(PrescriptionPage.CONFLICT, model.screen.page)
        assertEquals(second, model.screen.current)
        assertEquals(draft, model.screen.form)
        assertNull(model.screen.request)
        model.back()
        model.review()
        assertEquals(second.versionId, model.screen.request?.previousVersionId)
        assertNotEquals(sent.single().versionId, model.screen.request?.versionId)
    }

    @Test
    fun retryHistoryAndReturnToRefreshedCurrent() {
        var calls = 0
        val model = PrescriptionViewModel("doctor", "a", scope, readCurrent = { second }, readHistory = {
            if (++calls == 1) error("Sin conexión")
            listOf(second, first)
        })
        model.history()
        assertNotNull(model.screen.error)
        model.history()
        model.detail(first)
        assertEquals(first, model.screen.selected)
        model.back()
        assertEquals(PrescriptionPage.HISTORY, model.screen.page)
        model.back()
        assertEquals(second, model.screen.current)
        assertTrue(model.screen.history.isEmpty())
    }

    @Test
    fun changingPatientAndSigningOutDiscardEvenLateResults() {
        val pending = CompletableDeferred<PublicationResult>()
        val model = PrescriptionViewModel("doctor", "a", scope, readCurrent = { first },
            publish = { _, _ -> pending.await() })
        model.startForm()
        model.edit(second.treatment)
        model.review()
        model.confirm()
        model.clearSession()
        pending.complete(PublicationResult(second, false))
        assertEquals(PrescriptionState(), model.screen)
        val next = PrescriptionViewModel("doctor", "b", readCurrent = { id ->
            assertEquals("b", id)
            null
        }, scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        next.startForm()
        assertEquals(PrescriptionForm(), next.screen.form)
        next.clearSession()
    }
}
