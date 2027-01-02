package com.example.dialinkapp

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.performScrollToIndex
import com.example.dialinkapp.data.assistantQuestions
import com.example.dialinkapp.data.ASSISTANT_NOTICE
import com.example.dialinkapp.data.EMERGENCY_NOTICE
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.then
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click as touchClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.dialinkapp.data.IncidentSource
import com.example.dialinkapp.data.Publication
import com.example.dialinkapp.data.AppointmentAction
import com.example.dialinkapp.data.AppointmentDraft
import com.example.dialinkapp.data.AppointmentStatus
import com.example.dialinkapp.data.PrescriptionForm
import com.example.dialinkapp.repository.AppointmentResult
import com.example.dialinkapp.repository.prepareAppointment
import kotlinx.coroutines.async
import com.example.dialinkapp.data.PatientNotice
import com.example.dialinkapp.data.NoticeType
import com.example.dialinkapp.screens.patient.NotificationsScreen
import com.example.dialinkapp.screens.patient.NotificationsViewModel
import com.example.dialinkapp.screens.patient.Bell
import com.example.dialinkapp.screens.patient.CurrentPrescription
import com.example.dialinkapp.navigation.AppNavigation
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.screens.nurse.dateTime
import com.example.dialinkapp.ui.theme.AppTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Source
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Rule
import org.junit.Test
import java.io.File

// Este archivo solo se compila en la copia temporal de tests/build-android-local.ps1.
class AndroidPersistenceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun waitFor(label: String) {
        compose.waitUntil(30_000) {
            compose.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun click(label: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private suspend fun expectDenied(action: suspend () -> Unit) {
        try {
            action()
            error("Se permitió una operación ajena")
        } catch (e: FirebaseFirestoreException) {
            check(e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
        }
    }

    private fun withLocalFirebase(test: (FirebaseAuth, FirebaseFirestore) -> Unit) {
        val context = compose.activity.applicationContext
        val options = checkNotNull(FirebaseOptions.fromResource(context))
        check(options.projectId == "demo-dialink" && options.apiKey == "demo-dialink-only")
        check(FirebaseApp.getApps(context).isEmpty())
        val app = FirebaseApp.initializeApp(context, options)
        val auth = FirebaseAuth.getInstance(app)
        auth.useEmulator("10.0.2.2", 9099)
        val db = FirebaseFirestore.getInstance(app)
        db.firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
        db.useEmulator("10.0.2.2", 8080)
        check(db.firestoreSettings.host == "10.0.2.2:8080" && !db.firestoreSettings.isSslEnabled)
        auth.signOut()
        try {
            test(auth, db)
        } finally {
            auth.signOut()
            runBlocking { db.terminate().await() }
            app.delete()
        }
    }

    @Test
    fun appointmentPersistence() = withLocalFirebase { auth, db ->
        runBlocking {
            val args = InstrumentationRegistry.getArguments()
            suspend fun login(key: String) = auth.signInWithEmailAndPassword(
                args.getString(key)!!, args.getString("password")!!
            ).await().user!!.uid
            val repo = FirestoreRepo()
            val id = "patient001"
            val doctor = login("doctorEmail")
            expectDenied { repo.loadAppointments(doctor, "patient002") }
            val old = repo.loadAppointments(doctor, id).single()
            check(repo.loadNextAppointment(doctor, id) == null)
            val complete = prepareAppointment(id, AppointmentAction.COMPLETE, old.details, old)
            check(repo.saveAppointment(doctor, complete) == AppointmentResult.SAVED)
            check(repo.saveAppointment(doctor, complete) == AppointmentResult.ALREADY_APPLIED)
            val draft = AppointmentDraft(System.currentTimeMillis() + 3600000, "Consulta", "Sala")
            val create = prepareAppointment(id, AppointmentAction.CREATE, draft)
            val blocked = create.copy(appointmentId = "11111111-1111-4111-8111-111111111111",
                revisionId = "22222222-2222-4222-8222-222222222222")
            expectDenied { repo.saveAppointment(doctor, blocked) }
            check(repo.loadAppointment(doctor, blocked.appointmentId, id) == null)
            check(repo.saveAppointment(doctor, create) == AppointmentResult.SAVED)
            check(repo.saveAppointment(doctor, create) == AppointmentResult.ALREADY_APPLIED)
            val original = checkNotNull(repo.loadNextAppointment(doctor, id))
            val edits = listOf("A", "B").map {
                prepareAppointment(id, AppointmentAction.UPDATE, draft.copy(location = it), original)
            }
            val results = edits.map { async { repo.saveAppointment(doctor, it) } }.map { it.await() }
            check(results.toSet() == setOf(AppointmentResult.SAVED, AppointmentResult.CONFLICT))
            val edited = checkNotNull(repo.loadAppointment(doctor, create.appointmentId, id))
            check(edited.revisionId == edits[results.indexOf(AppointmentResult.SAVED)].revisionId)
            val cancel = prepareAppointment(id, AppointmentAction.CANCEL, edited.details, edited)
            check(repo.saveAppointment(doctor, cancel) == AppointmentResult.SAVED)
            check(repo.saveAppointment(doctor, cancel) == AppointmentResult.ALREADY_APPLIED)
            check(repo.saveAppointment(doctor, create) == AppointmentResult.CONFLICT)
            val publication = Publication(java.util.UUID.randomUUID().toString(), null,
                PrescriptionForm("1", "1", "Prueba", "1"))
            check(!FirestoreRepo(doctor).publishPrescription(id, publication).conflict)

            val nurse = login("nurseEmail")
            val list = repo.loadAppointments(nurse, id)
            check(list.map { it.status } == listOf(AppointmentStatus.CANCELLED, AppointmentStatus.COMPLETED))
            check(runCatching { repo.saveAppointment(nurse, create) }.exceptionOrNull() is SecurityException)
            val patient = login("email")
            check(repo.loadAppointments(patient) == list)
            check(repo.loadAppointment(patient, create.appointmentId) == list.first())
            check(runCatching { repo.loadAppointments(patient, "patient002") }.exceptionOrNull() is SecurityException)
            check(runCatching { repo.saveAppointment(patient, create) }.exceptionOrNull() is SecurityException)
            db.disableNetwork().await()
            try {
                check(runCatching { repo.loadNextAppointment(patient) }.exceptionOrNull() is FirebaseFirestoreException)
            } finally {
                db.enableNetwork().await()
            }
            check(repo.loadAppointments(login("otherEmail")).isEmpty())
        }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun appointmentPanel(scale: Float) {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                DeviceConfigurationOverride.FontScale(scale)) { AppTheme { AppNavigation() } }
        }
    }

    private fun appointmentLogin(key: String, panel: String) {
        val args = InstrumentationRegistry.getArguments()
        waitFor("Iniciar sesión")
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement(checkNotNull(args.getString(key)))
        fields[1].performTextReplacement(checkNotNull(args.getString("password")))
        click("Entrar")
        waitFor(panel)
        check(FirebaseAuth.getInstance().currentUser?.email == args.getString(key))
    }

    private fun appointmentBack() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun appointmentItem(matcher: SemanticsMatcher) {
        // La consulta al servidor puede terminar después de entrar en la lista.
        compose.waitUntil(30_000) {
            try {
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(matcher)
                compose.onNode(matcher).performScrollTo().assertIsDisplayed()
                true
            } catch (_: AssertionError) { false }
        }
    }

    private fun appointmentTap(label: String, list: Boolean = false) {
        val action = hasText(label) and hasClickAction()
        if (list) appointmentItem(action) else waitFor(label)
        compose.onNode(action).performScrollTo().assertIsDisplayed().assertIsEnabled()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun assignedAppointments(doctor: Boolean) {
        appointmentTap(if (doctor) "Consultar pacientes" else "Mis pacientes")
        waitFor("Buscar")
        appointmentTap("Ficticio, Paciente", list = true)
        waitFor("Ficha del paciente")
        appointmentTap("Citas")
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun appointmentDoctor() = withLocalFirebase { auth, db ->
        appointmentPanel(1f)
        appointmentLogin("doctorEmail", "Tienes 1 paciente asignado.")
        assignedAppointments(true)
        appointmentTap("Historial", list = true)
        appointmentTap("Pendiente de confirmar realización", list = true)
        appointmentTap("Marcar como realizada")
        appointmentTap("Confirmar realización")
        waitFor("Realizada")
        capture("01-realizada-100", "appointments197")
        appointmentBack()
        appointmentTap("Programar cita", list = true)

        // El selector Material parte del mes UTC. Elegir un día futuro incluso al final del mes.
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val day = today.plusDays(3)
        appointmentTap("Fecha de la cita · Seleccionar fecha")
        waitFor("Hoy")
        if (day.month != today.month) {
            compose.onNode(hasContentDescription("next month", substring = true, ignoreCase = true) or
                hasContentDescription("mes siguiente", substring = true, ignoreCase = true)).performClick()
        }
        val dayLabel = checkNotNull(DatePickerDefaults.dateFormatter().formatDate(
            day.toEpochDay() * 86_400_000L, compose.activity.resources.configuration.locales[0],
            forContentDescription = true))
        compose.onNode(hasText(dayLabel, substring = true) and hasClickAction())
            .performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Aceptar").assertIsEnabled().performClick()
        appointmentTap("Hora de la cita · Seleccionar hora")
        waitFor("Usar teclado")
        compose.onNodeWithText("Aceptar").assertIsDisplayed().assertIsEnabled().performClick()
        fun fill(label: String, text: String) {
            compose.onNodeWithContentDescription(label).performScrollTo().assertHeightIsAtLeast(64.dp)
                .performTextReplacement(text)
        }
        fill("Motivo", "Consulta inicial")
        fill("Lugar", "Consulta 3")
        fill("Observaciones (opcionales)", "Ejemplo")
        appointmentTap("Continuar")
        val date = day.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        compose.onNodeWithText("$date 00:00").performScrollTo().assertIsDisplayed()
        capture("02-resumen-100", "appointments197")
        appointmentTap("Confirmar cita")
        waitFor("Operación confirmada")
        val repo = FirestoreRepo()
        val uid = checkNotNull(auth.currentUser).uid
        val created = runBlocking { checkNotNull(repo.loadNextAppointment(uid, "patient001")) }
        check(created.details.scheduledAtMillis == day.atStartOfDay(java.time.ZoneId.of("Europe/Madrid"))
            .toInstant().toEpochMilli())
        check(created.details.reason == "Consulta inicial")
        appointmentTap("Modificar")
        waitFor("Modificar cita")
        fill("Motivo", "Revisión modificada")
        appointmentTap("Continuar")
        appointmentTap("Confirmar cambios")
        waitFor("Operación confirmada")
        compose.onNodeWithText("Revisión modificada").performScrollTo().assertIsDisplayed()
        capture("03-modificada-100", "appointments197")
        appointmentTap("Cancelar cita")
        // Desactivar las consultas no garantiza que se interrumpa la transacción.
        // Distinguir el fallo de envío del fallo al releer una cancelación ya guardada.
        runBlocking { db.disableNetwork().await() }
        val retrySave: Boolean
        try {
            appointmentTap("Confirmar cancelación")
            waitFor("Reintentar")
            retrySave = compose.onAllNodesWithText("Guardado sin confirmar").fetchSemanticsNodes().isNotEmpty()
            if (retrySave) {
                compose.onNodeWithText("Revisión modificada").assertExists()
            } else {
                compose.onNodeWithText("No se pudieron consultar las citas.").assertExists()
                compose.onNodeWithText("Revisión modificada").assertDoesNotExist()
            }
            capture("04-reintento-100", "appointments197")
        } finally { runBlocking { db.enableNetwork().await() } }
        val beforeRetry = runBlocking { checkNotNull(repo.loadAppointment(uid, created.appointmentId, "patient001")) }
        check(beforeRetry.details.reason == "Revisión modificada")
        if (!retrySave) check(beforeRetry.status == AppointmentStatus.CANCELLED)
        appointmentTap("Reintentar")
        waitFor("Cancelada")
        compose.onNodeWithText("Modificar").assertDoesNotExist()
        val cancelled = runBlocking { repo.loadAppointment(uid, created.appointmentId, "patient001") }
        check(cancelled?.status == AppointmentStatus.CANCELLED)
        if (beforeRetry.status == AppointmentStatus.CANCELLED) check(cancelled == beforeRetry)
    }

    @Test
    fun appointmentReaders() = withLocalFirebase { auth, db ->
        appointmentPanel(2f)
        fun shot(name: String) = capture("$name-200", "appointments197")
        fun readOnly() {
            for (action in listOf("Programar cita", "Modificar", "Cancelar cita", "Marcar como realizada")) {
                compose.onNodeWithText(action).assertDoesNotExist()
            }
        }
        fun logout() {
            compose.onNodeWithContentDescription("Cerrar sesión").assertIsDisplayed().performClick()
            waitFor("Iniciar sesión")
            check(auth.currentUser == null)
            for (text in listOf("Seguimiento", "Revisión modificada", "Paciente Ficticio", "Detalle de la cita")) {
                compose.onNodeWithText(text, substring = true).assertDoesNotExist()
            }
        }
        fun bell() {
            compose.waitUntil(30_000) {
                compose.onAllNodesWithContentDescription("Avisos sin leer").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Avisos sin leer").assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
            waitFor("Pendiente")
        }
        fun openNotice(title: String) {
            val button = hasText("Ver cita") and hasAnySibling(hasText(title))
            appointmentItem(button)
            compose.onNode(button).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        }
        fun notices(id: String) = runBlocking {
            db.collection("users/${checkNotNull(auth.currentUser).uid}/notifications")
                .whereEqualTo("patientId", id).get(Source.SERVER).await().documents
        }
        fun readTypes() = notices("patient001").also { check(it.size == 4) }
            .filter { it.getTimestamp("readAt") != null }.map { checkNotNull(it.getString("type")) }.sorted()

        appointmentLogin("nurseEmail", "Panel de Enfermería")
        assignedAppointments(false)
        appointmentItem(hasText("Programada"))
        readOnly()
        shot("05-enfermeria")
        appointmentTap("Ver detalle", list = true)
        waitFor("Seguimiento")
        readOnly()
        runBlocking {
            expectDenied { db.collection("patients/patient002/appointments").get(Source.SERVER).await() }
            db.disableNetwork().await()
        }
        try {
            appointmentTap("Actualizar")
            waitFor("No se pudieron consultar las citas.")
            compose.onNodeWithText("Seguimiento").assertDoesNotExist()
            shot("06-sin-red")
        } finally { runBlocking { db.enableNetwork().await() } }
        appointmentTap("Reintentar")
        waitFor("Seguimiento")
        appointmentBack()
        appointmentTap("Historial", list = true)
        appointmentItem(hasText("Realizada"))
        appointmentTap("Cancelada", list = true)
        waitFor("Revisión modificada")
        readOnly()
        logout()

        appointmentLogin("email", "Panel de Paciente")
        waitFor("Motivo: Seguimiento")
        val next = runBlocking { checkNotNull(FirestoreRepo().loadNextAppointment(auth.currentUser!!.uid)) }
        val zone = java.time.ZoneId.of("Europe/Madrid")
        val time = java.time.Instant.ofEpochMilli(next.details.scheduledAtMillis).atZone(zone)
        val days = time.toLocalDate().toEpochDay() - java.time.LocalDate.now(zone).toEpochDay()
        val date = time.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        val hour = time.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        val summary = compose.onNodeWithText("Motivo: Seguimiento").performScrollTo().assertIsDisplayed()
        val labels = summary.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        check(labels == listOf("Faltan $days días", "Fecha: $date", "Hora: $hour (Madrid)", "Motivo: Seguimiento"))
        shot("07-inicio")
        appointmentTap("Ver mis citas", list = true)
        appointmentItem(hasText("$date $hour"))
        readOnly()
        appointmentTap("Ver detalle", list = true)
        waitFor("Seguimiento")
        compose.onNodeWithText("Hora de Madrid").performScrollTo().assertIsDisplayed()
        shot("08-detalle")
        compose.onNodeWithText("Ejemplo de prueba").performScrollTo().assertIsDisplayed()
        readOnly()
        appointmentBack()
        appointmentTap("Historial", list = true)
        appointmentItem(hasText("Realizada"))
        shot("09-historial")
        appointmentTap("Cancelada", list = true)
        waitFor("Revisión modificada")
        readOnly()
        appointmentBack()
        appointmentBack()
        waitFor("Panel de Paciente")
        compose.onNodeWithContentDescription("Abrir asistente automático").performClick()
        askAssistant("appointmentDetails")
        shot("10-asistente")
        assistantClick("Ver mis citas")
        waitFor("Mis citas")
        appointmentItem(hasText("Programada"))
        readOnly()
        appointmentBack()
        waitFor("Asistente automático")
        appointmentBack()
        waitFor("Panel de Paciente")
        check(readTypes().isEmpty())
        bell()
        shot("11-bandeja")
        appointmentItem(hasText("Cita modificada"))
        appointmentItem(hasText("Nueva pauta disponible"))
        openNotice("Nueva cita programada")
        waitFor("Revisión modificada")
        compose.onNodeWithText("Cancelada").assertExists()
        compose.onNodeWithText("Actualizar").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("La cita ha cambiado desde este aviso").assertIsDisplayed()
        shot("12-aviso-anterior")
        compose.waitUntil(30_000) { readTypes() == listOf("APPOINTMENT_CREATED") }
        appointmentBack()
        openNotice("Cita cancelada")
        waitFor("Revisión modificada")
        compose.onNodeWithText("La cita ha cambiado desde este aviso").assertDoesNotExist()
        compose.waitUntil(30_000) { readTypes() == listOf("APPOINTMENT_CANCELLED", "APPOINTMENT_CREATED") }
        appointmentBack()
        appointmentTap("Solo pendientes", list = true)
        openNotice("Cita modificada")
        waitFor("La cita ha cambiado desde este aviso")
        compose.onNodeWithText("Revisión modificada").assertExists()
        compose.onNodeWithText("Cancelada").assertExists()
        compose.waitUntil(30_000) {
            readTypes() == listOf("APPOINTMENT_CANCELLED", "APPOINTMENT_CREATED", "APPOINTMENT_UPDATED")
        }
        appointmentBack()
        appointmentBack()
        waitFor("Panel de Paciente")
        logout()

        appointmentLogin("otherEmail", "Panel de Paciente")
        waitFor("No tienes próximas citas.")
        compose.onNodeWithText("Seguimiento", substring = true).assertDoesNotExist()
        runBlocking {
            expectDenied { db.document("patients/patient001/appointments/${next.appointmentId}").get(Source.SERVER).await() }
        }
        appointmentTap("Ver mis citas", list = true)
        appointmentItem(hasText("No hay próximas citas."))
        appointmentTap("Historial", list = true)
        appointmentItem(hasText("No hay citas en el historial."))
        appointmentBack()
        bell()
        openNotice("Nueva cita programada")
        waitFor("No se encontró la cita.")
        appointmentTap("Reintentar")
        waitFor("No se encontró la cita.")
        shot("13-ausente")
        check(notices("patient002").single().getTimestamp("readAt") == null)
    }

    @Test
    fun admissionJourney() = withLocalFirebase { _, _ ->
        compose.setContent { AppTheme { AppNavigation() } }
        createAdmission(capture = true)
        click("Finalizar")
        waitFor("Dar de alta a un paciente")
        checkRegeneration()
    }

    private fun createAdmission(capture: Boolean, secret: String? = null) {
        val args = InstrumentationRegistry.getArguments()
        waitFor("Iniciar sesión")
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement(checkNotNull(args.getString("doctorEmail")))
        fields[1].performTextReplacement(secret ?: checkNotNull(args.getString("password")))
        click("Entrar")
        waitFor("Dar de alta a un paciente")
        click("Dar de alta a un paciente")
        waitFor("Revisar prealta")
        compose.waitUntil(30_000) {
            runCatching { compose.onNodeWithText("Revisar prealta").assertIsEnabled() }.isSuccess
        }
        if (capture) captureDevice("01-formulario", "admission")
        click("Revisar prealta")
        waitFor("Corrige los campos")
        fun fill(index: Int, value: String) {
            compose.onAllNodes(hasSetTextAction())[index].performScrollTo().performTextReplacement(value)
        }
        fill(0, "Clara")
        fill(1, "Ejemplo")
        fill(2, "00000000T")
        click("Fecha de nacimiento")
        // Material 3 expone el día como fecha completa en el idioma del dispositivo.
        val year = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).get(java.util.Calendar.YEAR)
        compose.onAllNodes(isSelectable() and hasText(year.toString(), substring = true)).onFirst().performClick()
        compose.onNodeWithText("Aceptar").performClick()
        fill(3, "alta@example.invalid")
        fill(4, "600000000")
        compose.onNodeWithText("Enfermero asignado").performScrollTo().performTouchInput { touchClick() }
        compose.onNodeWithText("Marta").performClick()
        click("Revisar prealta")
        compose.onNodeWithText("Editar").performClick()
        click("Revisar prealta")
        compose.onNodeWithText("Guardar prealta").performClick()
        waitFor("Prealta guardada")
        compose.onNodeWithText("Preparar borrador de correo").assertExists()
    }

    private fun checkRegeneration() {
        click("Pacientes pendientes de activación")
        waitFor("Código vigente")
        captureDevice("02-pendientes", "admission")
        click("Regenerar código")
        compose.onNodeWithText("Cancelar").performClick()
        click("Regenerar código")
        compose.onNodeWithText("Confirmar regeneración").performClick()
        waitFor("Código regenerado")
        compose.onNodeWithText("Preparar borrador de correo").assertDoesNotExist()
        click("Copiar código")
        waitFor("Código copiado")
        click("Finalizar")
        waitFor("Dar de alta a un paciente")
        compose.onNodeWithText("Copiar código").assertDoesNotExist()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun activationJourney() = withLocalFirebase { auth, db ->
        var scale by mutableFloatStateOf(1f)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(scale)) {
                AppTheme { AppNavigation() }
            }
        }
        val secret = readTestSecret()
        createAdmission(capture = false, secret = secret)
        val code = compose.onNode(SemanticsMatcher("Código de consulta") { node ->
            node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.singleOrNull()
                ?.text?.replace("-", "")?.matches(Regex("[0-9A-HJKMNP-TV-Z]{26}")) == true
        }).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        click("Finalizar")
        waitFor("Dar de alta a un paciente")
        compose.onNodeWithText("Cerrar sesión").performClick()
        waitFor("Iniciar sesión")
        compose.runOnIdle { scale = 2f }
        click("Activar mi cuenta de paciente")
        waitFor("Código de vinculación")
        compose.waitForIdle()
        captureDevice("01-formulario", "activation")
        val submit = compose.onNode(hasClickAction() and hasText("Activar mi cuenta"))
        submit.performScrollTo().performClick()
        waitFor("Revisa los campos")
        compose.onNodeWithText("Volver al inicio de sesión").performScrollTo()
        captureDevice("02-errores", "activation")
        val password = java.util.UUID.randomUUID().toString()
        fun fill(index: Int, value: String) {
            compose.onAllNodes(hasSetTextAction())[index].performScrollTo().performTextReplacement(value)
        }
        fill(0, "00000000T")
        fill(1, (if (code.first() == '0') "1" else "0") + code.drop(1))
        fill(2, password)
        fill(3, password)
        submit.performScrollTo().performClick()
        waitFor("No se pudo canjear")
        fill(1, code)
        submit.performScrollTo().performClick()
        waitFor("Cuenta creada")
        compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().let { check(it.isEmpty()) }
        captureDevice("03-creada", "activation")
        click("Volver al inicio de sesión")
        fun login(email: String, secret: String, panel: String) {
            waitFor("Iniciar sesión")
            fill(0, email)
            fill(1, secret)
            click("Entrar")
            waitFor(panel)
        }
        val email = "alta@example.invalid"
        login(email, password, "Verifica tu correo")
        compose.onNodeWithText("Panel de Paciente").assertDoesNotExist()
        captureDevice("04-verificacion", "activation")
        val uid = checkNotNull(auth.currentUser).uid
        runBlocking {
            check(!db.document("users/$uid").get(Source.SERVER).await().exists())
            expectDenied { db.document("patients/patient001").get(Source.SERVER).await() }
            expectDenied { db.collection("dailyRecords").get(Source.SERVER).await() }
        }
        click("Ya he verificado mi correo")
        waitFor("El correo sigue sin verificar")
        click("Enviar correo de verificación")
        waitFor("Correo enviado")
        compose.onNodeWithText("Reenviar correo").assertIsNotEnabled()
        compose.onNodeWithText("Cerrar sesión").performScrollTo().assertIsDisplayed()
        captureDevice("05-enviado", "activation")

        verifyMailbox(auth, email)
        click("Ya he verificado mi correo")
        waitFor("Panel de Paciente")
        check(auth.currentUser?.isEmailVerified == true)
        val args = InstrumentationRegistry.getArguments()
        fun exitPanel() = compose.onNodeWithContentDescription("Cerrar sesión").performClick()
        exitPanel()
        login(email, password, "Panel de Paciente")
        check(auth.currentUser?.uid == uid)
        exitPanel()
        login(checkNotNull(args.getString("email")), secret, "Panel de Paciente")
        exitPanel()
        login(checkNotNull(args.getString("nurseEmail")), secret, "Panel de Enfermería")
        exitPanel()
        waitFor("Iniciar sesión")
    }

    private fun readTestSecret(): String {
        val port = InstrumentationRegistry.getArguments().getString("port")!!.toInt()
        return java.net.Socket("127.0.0.1", port).use {
            it.soTimeout = 10000
            checkNotNull(it.getInputStream().bufferedReader().readLine())
        }
    }

    // Solo la instrumentación lee los mensajes del emulador.
    private fun verifyMailbox(auth: FirebaseAuth, email: String) {
        val mailbox = java.net.URL("http://10.0.2.2:9099/emulator/v1/projects/demo-dialink/oobCodes")
        val messages = org.json.JSONObject(mailbox.readText()).getJSONArray("oobCodes")
        val message = (0 until messages.length()).map { messages.getJSONObject(it) }.single {
            it.getString("email") == email && it.getString("requestType") == "VERIFY_EMAIL"
        }
        runBlocking { auth.applyActionCode(message.getString("oobCode")).await() }
    }

    @Test
    fun registerDoctor() = professionalJourney("NEPHROLOGIST", "Panel de Nefrología", 1f)

    @Test
    fun registerNurse() = professionalJourney("NURSE", "Panel de Enfermería", 2f)

    @OptIn(ExperimentalTestApi::class)
    private fun professionalJourney(role: String, panel: String, scale: Float) = withLocalFirebase { auth, db ->
        val code = readTestSecret()
        val email = role.lowercase() + "@example.invalid"
        val password = java.util.UUID.randomUUID().toString()
        val prefix = if (scale == 1f) "100" else "200"
        fun capturePage(name: String) = capture("$prefix-$name", "professional")
        fun fill(index: Int, value: String) {
            compose.onAllNodes(hasSetTextAction())[index].performScrollTo().performTextReplacement(value)
        }
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(scale)) {
                AppTheme { AppNavigation() }
            }
        }
        waitFor("Iniciar sesión")
        compose.onNodeWithText("Registrarme como profesional").performScrollTo()
        capturePage("01-acceso")
        click("Registrarme como profesional")
        waitFor("Código hospitalario")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Iniciar sesión").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Código hospitalario").assertIsDisplayed()
        capturePage("02-formulario")
        click("Mostrar contraseñas")
        click("Ocultar contraseñas")
        click("Registrarme")
        waitFor("Revisa los campos")
        compose.onNodeWithText("Volver al inicio de sesión").performScrollTo()
        capturePage("03-errores")
        fill(0, email)
        fill(1, (if (code.first() == '0') "1" else "0") + code.drop(1))
        fill(2, password)
        fill(3, password)
        click("Registrarme")
        waitFor("No se pudo canjear")
        fill(1, code)
        click("Registrarme")
        waitFor("Cuenta creada")
        check(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        capturePage("04-creada")
        click("Volver al inicio de sesión")
        waitFor("Iniciar sesión")
        fill(0, email)
        fill(1, password)
        click("Entrar")
        waitFor("Verifica tu correo")
        capturePage("05-verificacion")
        val uid = checkNotNull(auth.currentUser).uid
        click("Ya he verificado mi correo")
        waitFor("El correo sigue sin verificar")
        compose.onNodeWithText(panel).assertDoesNotExist()
        runBlocking {
            check(!db.document("users/$uid").get(Source.SERVER).await().exists())
            expectDenied { db.document("patients/patient001").get(Source.SERVER).await() }
        }
        click("Enviar correo de verificación")
        waitFor("Correo enviado")
        verifyMailbox(auth, email)
        runBlocking {
            check(!db.document("users/$uid").get(Source.SERVER).await().exists())
            expectDenied { db.document("patients/patient001").get(Source.SERVER).await() }
        }
        click("Ya he verificado mi correo")
        waitFor(panel)
        check(auth.currentUser?.isEmailVerified == true && auth.currentUser?.uid == uid)
        runBlocking {
            val profile = db.document("users/$uid").get(Source.SERVER).await()
            check(profile.get("active") == true && profile.get("role") == role)
            check(profile.get("name") == "Alba" && profile.get("surname") == "Prueba Local")
            check(!profile.contains("patientId"))
        }
    }

    @Test
    fun patientJourney() {
        val args = InstrumentationRegistry.getArguments()
        withLocalFirebase { auth, db ->
            compose.setContent { AppTheme { AppNavigation() } }
            waitFor("Iniciar sesión")
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextInput(checkNotNull(args.getString("email")))
            fields[1].performTextInput(checkNotNull(args.getString("password")))
            click("Entrar")
            waitFor("Panel de Paciente")
            val uid = checkNotNull(auth.currentUser).uid
            val repo = FirestoreRepo()
            runBlocking {
                val profile = checkNotNull(repo.readServerProfile(uid))
                check(profile["active"] == true && profile["role"] == "PATIENT")
                check(profile["patientId"] == "patient001")
                check(repo.loadDailyRecords().isEmpty())
            }

            if (args.getString("assistant") == "1") {
                compose.onNode(hasText("Asistente automático") and isSelectable()).performClick()
                askAssistant("recordVitals")
                assistantClick("Registrar constantes")
            } else compose.onNodeWithText("Registrar constantes").performClick()
            waitFor("Registro de constantes")
            fields[0].performScrollTo().performTextInput("72,5")
            fields[1].performScrollTo().performTextInput("120")
            fields[2].performScrollTo().performTextInput("80")
            click("Bien")
            click("Fecha de medición · Seleccionar fecha")
            compose.onNodeWithText("Hoy").performClick()
            click("Hora de medición · Seleccionar hora")
            compose.onNodeWithText("Aceptar").performClick()
            click("Guardar constantes")
            waitFor("Constantes guardadas.")
            val daily = runBlocking { repo.loadDailyRecords().single() }
            val stored = runBlocking { db.document("dailyRecords/" + daily.id).get(Source.SERVER).await() }
            check(daily.recordedAtMillis == stored.getTimestamp("recordedAt")?.toDate()?.time)
            check(daily.recordedAtMillis <= checkNotNull(stored.getTimestamp("createdAt")).toDate().time)
            waitFor("Hora de inicio")
            for (label in listOf("inicio", "fin")) {
                click("Fecha de $label · Seleccionar fecha")
                compose.onNodeWithText("Hoy").performClick()
                click("Hora de $label · Seleccionar hora")
                compose.onNodeWithText("Aceptar").performClick()
            }
            waitFor("No hay pauta vigente")
            compose.onNodeWithText("Toma").performScrollTo().performTextInput("1")
            compose.onNodeWithText("Volumen").performScrollTo().performTextInput("100,5")
            click("Aspecto")
            compose.onNodeWithText("Claro").performClick()
            click("Guardar intercambio")
            waitFor("Intercambio guardado.")
            waitFor("Panel de Paciente")

            runBlocking {
                suspend fun readExchange() = db.collection("exchanges")
                    .whereEqualTo("patientUid", uid).whereEqualTo("patientId", "patient001")
                    .get(Source.SERVER).await().documents.single().also {
                        check(!it.metadata.isFromCache && !it.metadata.hasPendingWrites())
                    }
                val exchange = readExchange()
                check(exchange.getString("dailyRecordId") == daily.id)
                val start = checkNotNull(exchange.getTimestamp("startedAt")).toDate().time
                val end = checkNotNull(exchange.getTimestamp("endedAt")).toDate().time
                check(end >= start)
                repo.saveDailyRecord(daily.id, daily.recordedAtMillis, 72.5, 120, 80, "GOOD", null)
                repo.saveExchange(exchange.id, daily.id, start, end, 1, 100.5, "CLEAR")
                check(FirestoreRepo().loadDailyRecords().single() == daily)
                check(readExchange().data == exchange.data)
                expectDenied { db.document("patients/patient002").get(Source.SERVER).await() }
                expectDenied { db.document("dailyRecords/foreign").get(Source.SERVER).await() }
                expectDenied { repo.saveExchange("denied", "foreign", start, end, 1, 100.5, "CLEAR") }
            }
            // Desde el acceso independiente se eligen las constantes de forma manual.
            if (args.getString("assistant") == "1") {
                val card = hasText("Asistente automático") and hasAnyAncestor(hasScrollToIndexAction())
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Asistente automático"))
                compose.onNode(card).performClick()
                askAssistant("recordExchange")
                assistantClick("Registrar líquido")
            } else click("Registrar líquido")
            waitFor("Fecha de constantes")
            click("Fecha de constantes · Seleccionar fecha")
            compose.onNodeWithText("Hoy").performClick()
            waitFor("Fecha y hora")
            compose.onNodeWithText("Horario del intercambio").assertDoesNotExist()
            click("Fecha y hora")
            compose.onNodeWithText(" · 1", substring = true).performClick()
            waitFor("Hora de inicio")
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            waitFor("Panel de Paciente")
            compose.onNodeWithContentDescription("Cerrar sesión").performClick()
            waitFor("Iniciar sesión")
            check(auth.currentUser == null)

            // Consultar lo que acaba de guardar el paciente, sin acceso administrativo.
            runBlocking {
                for (key in listOf("nurseEmail", "doctorEmail")) {
                    auth.signInWithEmailAndPassword(
                        checkNotNull(args.getString(key)), checkNotNull(args.getString("password"))
                    ).await()
                    val patient = repo.loadAssignedPatients().single()
                    check(patient.id == "patient001" && patient.uid == uid)
                    check(patient.name == "Paciente" && patient.surname == "Ficticio")
                    val record = repo.loadAssignedDailyRecords(patient).single()
                    check(record.id == daily.id && record.recordedAtMillis == daily.recordedAtMillis)
                    check(record.patientUid == uid && record.patientId == patient.id)
                    check(record.weightKg == 72.5 && record.systolic == 120L && record.diastolic == 80L)
                    check(record.orificeStatus == "GOOD" && record.status == "PENDING" && record.notes == null)
                    val exchange = repo.loadAssignedExchanges(record).single()
                    check(exchange.dailyRecordId == record.id && exchange.patientUid == uid)
                    check(exchange.patientId == patient.id && exchange.startedAtMillis <= exchange.endedAtMillis)
                    check(exchange.exchangeNumber == 1L && exchange.drainedVolumeMl == 100.5)
                    check(exchange.appearance == "CLEAR")
                    val other = patient.copy(id = "patient002", uid = checkNotNull(args.getString("otherUid")))
                    expectDenied { repo.loadAssignedDailyRecords(other) }
                    expectDenied { repo.loadAssignedExchanges(record.copy(id = "foreign")) }
                    auth.signOut()
                }
            }
        }
    }

    private fun assistantClick(label: String) {
        val button = hasText(label) and hasClickAction()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(button)
        compose.onNode(button).assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
    }

    private fun askAssistant(id: String) {
        val entry = assistantQuestions.single { it.id == id }
        waitFor("Asistente automático")
        assistantClick(entry.category.title)
        assistantClick(entry.question)
        compose.onNodeWithText(entry.answer).assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun assistantJourney() = withLocalFirebase { auth, db ->
        val args = InstrumentationRegistry.getArguments()
        var scale by mutableFloatStateOf(1f)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                DeviceConfigurationOverride.FontScale(scale)) { AppTheme { AppNavigation() } }
        }
        fun login(key: String, panel: String) {
            waitFor("Iniciar sesión")
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(checkNotNull(args.getString(key)))
            fields[1].performTextReplacement(checkNotNull(args.getString("password")))
            click("Entrar")
            waitFor(panel)
        }
        fun logout() {
            compose.onNodeWithContentDescription("Cerrar sesión").performClick()
            waitFor("Iniciar sesión")
            check(auth.currentUser == null)
        }
        fun back() = compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        fun open() {
            waitFor("Panel de Paciente")
            compose.onNodeWithContentDescription("Abrir asistente automático")
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
            waitFor("Ningún profesional")
        }
        fun shot(name: String) = capture(name, "assistant")
        val list = compose.onNode(hasScrollToIndexAction())
        fun checkText(text: String, nextRow: Int, name: String) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
            check(!layouts.single().hasVisualOverflow)
            if (scale == 2f) {
                list.performScrollToIndex(nextRow)
                list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -400f) }
                shot("fin-$name-200")
            }
        }
        login("email", "Panel de Paciente")
        open()
        for (size in listOf(1f, 2f)) {
            compose.runOnIdle { scale = size }
            val suffix = (100 * size).toInt()
            for (label in listOf("Inicio","Historial","Guías","Asistente automático")) {
                compose.onNode(hasText(label) and isSelectable()).assertIsDisplayed()
                    .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            }
            compose.onNodeWithText(ASSISTANT_NOTICE).assertIsDisplayed()
            shot("inicio-$suffix")
            checkText(ASSISTANT_NOTICE, 1, "inicio")
            list.performScrollToIndex(1)
            compose.onNodeWithText(EMERGENCY_NOTICE).assertIsDisplayed()
            shot("urgencias-$suffix")
            checkText(EMERGENCY_NOTICE, 2, "urgencias")
            list.performScrollToIndex(2)
            shot("accesos-$suffix")
            assistantClick(assistantQuestions.single { it.id == "cloudyFluid" }.question)
            shot("turbio-$suffix")
            checkText(assistantQuestions.single { it.id == "cloudyFluid" }.answer, 6, "turbio")
            assistantClick("Otra consulta")
            askAssistant("exitSiteCare")
            shot("respuesta-$suffix")
            checkText(assistantQuestions.single { it.id == "exitSiteCare" }.answer, 8, "respuesta")
            list.performScrollToIndex(6)
            shot("pregunta-$suffix")
            list.performScrollToIndex(5)
            shot("conversacion-$suffix")
            assistantClick("Reiniciar conversación")
            compose.onNodeWithText(ASSISTANT_NOTICE).assertIsDisplayed()
        }
        compose.runOnIdle { scale = 1f }
        askAssistant("viewPrescription")
        assistantClick("Ver prescripción")
        waitFor("Solución de prueba")
        click("Abrir asistente automático")
        waitFor("Ningún profesional")
        back()
        waitFor("Panel de Paciente")
        list.performScrollToNode(hasText("Registrar líquido"))
        compose.onNodeWithText("Registrar líquido").performClick()
        waitFor("Fecha de constantes")
        click("Fecha de constantes · Seleccionar fecha")
        compose.onNodeWithText("Hoy").performClick()
        click("Fecha y hora")
        compose.onNodeWithText(" · 1", substring = true).performClick()
        waitFor("Intercambios diarios: 5")
        compose.onNodeWithText("Volumen").performScrollTo().performTextInput("321,5")
        click("Consultar pauta vigente")
        waitFor("Solución de prueba")
        click("Abrir asistente automático")
        askAssistant("recordExchange")
        assistantClick("Registrar líquido")
        waitFor("Hora de inicio")
        compose.onNodeWithText("Volumen").performScrollTo().assert(hasText("321,5"))
        back()
        open()
        val notices = db.collection("users/${auth.currentUser!!.uid}/notifications").whereEqualTo("patientId", "patient001")
        fun read() = runBlocking { notices.get(Source.SERVER).await().documents.single().getTimestamp("readAt") }
        check(read() == null)
        askAssistant("findNotices")
        assistantClick("Ver avisos")
        waitFor("Nueva pauta disponible")
        check(read() == null)
        assistantClick("Ver pauta vigente")
        waitFor("Solución de prueba")
        compose.waitUntil(15000) { read() != null }
        back()
        waitFor("Solo pendientes")
        back()
        waitFor("Ningún profesional")
        askAssistant("contactTeam")
        compose.onNodeWithText("Inicio").performClick()
        waitFor("Panel de Paciente")
        logout()
        for ((key, panel) in listOf("doctorEmail" to "Panel de Nefrología", "nurseEmail" to "Panel de Enfermería")) {
            login(key, panel)
            compose.onNodeWithText("Asistente automático", substring = true, ignoreCase = true).assertDoesNotExist()
            compose.onNodeWithContentDescription("Abrir asistente automático").assertDoesNotExist()
            if (key == "doctorEmail") {
                compose.onNodeWithText("Cerrar sesión").assertIsDisplayed().assertIsEnabled().performClick()
                waitFor("Iniciar sesión")
                check(auth.currentUser == null)
            } else logout()
        }
        login("email", "Panel de Paciente")
        open()
        list.performScrollToIndex(4)
        compose.onNodeWithText("Elige una categoría").assertIsDisplayed()
        askAssistant("findGuides")
        val activity = compose.activity
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        try {
            check(automation.setRotation(1))
            compose.waitUntil(15000) { activity.isDestroyed }
            compose.activityRule.scenario.onActivity { it.setContent { AppTheme { AppNavigation() } } }
            compose.waitUntil(30000) {
                compose.onAllNodesWithText("Panel de Paciente").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText(ASSISTANT_NOTICE).fetchSemanticsNodes().isNotEmpty()
            }
            if (compose.onAllNodesWithText("Panel de Paciente").fetchSemanticsNodes().isNotEmpty()) open()
            list.performScrollToIndex(4)
            compose.onNodeWithText("Elige una categoría").assertIsDisplayed()
            shot("horizontal")
        } finally {
            automation.setRotation(-2)
        }
    }

    // Mantener la misma sesión de nefrología durante todas las publicaciones del recorrido.
    private fun withLocalDoctor(test: suspend (FirebaseFirestore) -> Unit) = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val app = FirebaseApp.initializeApp(compose.activity.applicationContext,
            FirebaseApp.getInstance().options, "local-doctor")
        val auth = FirebaseAuth.getInstance(app)
        auth.useEmulator("10.0.2.2", 9099)
        val db = FirebaseFirestore.getInstance(app)
        db.firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
        db.useEmulator("10.0.2.2", 8080)
        try {
            auth.signInWithEmailAndPassword(checkNotNull(args.getString("doctorEmail")),
                checkNotNull(args.getString("password"))).await()
            test(db)
        } finally {
            auth.signOut()
            db.terminate().await()
            app.delete()
        }
    }

    private suspend fun replacePrescription(db: FirebaseFirestore) {
        val patient = db.document("patients/patient001")
        val current = patient.collection("prescriptions").document("current")
        val versionId = java.util.UUID.randomUUID().toString()
        val uid = checkNotNull(patient.get(Source.SERVER).await().getString("uid"))
        val previous = checkNotNull(current.get(Source.SERVER).await().data)
        val data = previous + mapOf(
            "versionId" to versionId, "previousVersionId" to previous["versionId"],
            "exchangesPerDay" to if (previous["exchangesPerDay"] == 2L) 3L else 2L,
            "effectiveAt" to FieldValue.serverTimestamp()
        )
        db.batch().set(current, data)
            .set(patient.collection("prescriptionVersions").document(versionId), data)
            .set(db.document("users/$uid/notifications/prescription_$versionId"), mapOf(
                "type" to "PRESCRIPTION_UPDATED", "patientId" to patient.id,
                "sourceId" to versionId, "createdAt" to FieldValue.serverTimestamp(), "readAt" to null
            )).commit().await()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun liquidJourney() = withLocalFirebase { _, db ->
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                AppTheme { AppNavigation() }
            }
        }
        val args = InstrumentationRegistry.getArguments()
        waitFor("Iniciar sesión")
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement(checkNotNull(args.getString("email")))
        fields[1].performTextReplacement(checkNotNull(args.getString("password")))
        click("Entrar")
        waitFor("Panel de Paciente")
        val repo = FirestoreRepo()
        val daily = runBlocking {
            expectDenied { db.document("patients/patient001/prescriptionVersions/five").get(Source.SERVER).await() }
            expectDenied { db.document("patients/patient002/prescriptions/current").get(Source.SERVER).await() }
            repo.loadDailyRecords().single()
        }
        fun shot(name: String) {
            // Esperar al dibujo de la pantalla antes de capturar la ventana o el desplegable.
            InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350, 5000)
            captureDevice("$name-200", "liquid")
        }
        fun show(label: String) = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        fun open(amount: String) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Registrar líquido"))
            compose.onNodeWithText("Registrar líquido").performClick()
            waitFor("Fecha de constantes")
            click("Fecha de constantes · Seleccionar fecha")
            compose.onNodeWithText("Hoy").performClick()
            click("Fecha y hora")
            compose.onNodeWithText(" · 1", substring = true).performClick()
            waitFor("Intercambios diarios: 5")
            for (label in listOf("inicio", "fin")) {
                click("Fecha de $label · Seleccionar fecha")
                compose.onNodeWithText("Hoy").performClick()
                click("Hora de $label · Seleccionar hora")
                compose.onNodeWithText("Aceptar").performClick()
            }
            show("Consultar pauta vigente").assertHeightIsAtLeast(48.dp)
            shot("01-vigente")
            compose.onNodeWithText("Toma 1").assertDoesNotExist()
            click("Toma")
            compose.onNodeWithText("Toma 6").assertDoesNotExist()
            show("Toma 5")
            shot("02-selector")
            compose.onNodeWithText("Toma 5").performClick()
            show("Volumen").assert(hasText("")).performTextInput(amount)
            click("Aspecto")
            compose.onNodeWithText("Turbio").performClick()
        }
        open("321,5")
        click("Consultar pauta vigente")
        waitFor("Volumen de infusión por intercambio: 1500 mL")
        show("Volumen de infusión por intercambio: 1500 mL")
        shot("03-consulta")
        runBlocking { db.disableNetwork().await() }
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("Reintentar consulta")
        compose.onNodeWithText("Intercambios diarios: 5").assertDoesNotExist()
        show("321,5")
        show("Reintentar consulta")
        shot("08-sin-red")
        runBlocking { db.enableNetwork().await() }
        click("Reintentar consulta")
        waitFor("Intercambios diarios: 5")
        show("Toma 5")
        show("321,5")
        show("Turbio")
        shot("04-borrador")
        click("Guardar intercambio")
        waitFor("Intercambio guardado.")
        val first = runBlocking { repo.loadPatientExchanges(daily.id).single { it.exchangeNumber == 5L } }
        open("456")
        withLocalDoctor { replacePrescription(it) }
        click("Guardar intercambio")
        waitFor("Ha cambiado la pauta aplicable")
        show("Reintentar")
        shot("05-cambio")
        show("Intercambios diarios: 2")
        show("No se puede confirmar la pauta para ese inicio. Indica la toma manualmente.")
        shot("06-anterior")
        show("456")
        show("Turbio")
        show("Toma").assert(hasText("5")).performTextReplacement("7")
        click("Guardar intercambio")
        waitFor("Intercambio guardado.")
        runBlocking {
            // Una respuesta perdida se reconoce incluso cuando la versión ya es histórica.
            repo.saveExchange(first.id, daily.id, first.startedAtMillis, first.endedAtMillis,
                5, 321.5, "CLOUDY", "five")
            check(repo.loadPatientExchanges(daily.id).size == 3)
        }
        compose.onNodeWithText("Historial").performClick()
        fun findItem(text: String) {
            compose.waitUntil(30_000) {
                runCatching {
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
                }.isSuccess
            }
        }
        findItem("Peso: 72,5 kg")
        compose.onNodeWithText("Peso: 72,5 kg").performClick()
        findItem("Tomas de líquido")
        for (number in listOf(1, 5, 7)) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Toma $number"))
        }
        findItem("Volumen drenado: 321,5 ml")
        findItem("Toma 5")
        shot("07-historial")
    }

    @Test
    fun recordsJourney() = withLocalFirebase { auth, db ->
        compose.setContent { AppTheme { AppNavigation() } }
        val args = InstrumentationRegistry.getArguments()
        fun login(key: String) {
            waitFor("Iniciar sesión")
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(checkNotNull(args.getString(key)))
            fields[1].performTextReplacement(checkNotNull(args.getString("password")))
            click("Entrar")
        }
        fun find(text: String) = compose.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText(text)).let { compose.onNodeWithText(text).assertIsDisplayed() }
        fun back() = compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

        login("teamEmail")
        waitFor("¡Hola, Marta!")
        runBlocking {
            expectDenied { db.document("dailyRecords/foreign").get(Source.SERVER).await() }
        }
        click("Mis pacientes")
        waitFor("3 pacientes")
        compose.onNodeWithText("Álvarez Gil, Álvaro").performClick()
        click("Ver registros clínicos")
        waitFor("Este paciente no tiene registros.")
        back()
        back()
        compose.onNodeWithText("Molina Pérez, Carmen").performClick()
        runBlocking { db.disableNetwork().await() }
        click("Ver registros clínicos")
        waitFor("Reintentar")
        runBlocking { db.enableNetwork().await() }
        compose.onNodeWithText("Reintentar").performClick()
        val latest = "Peso: 63,5 kg"
        val middle = "Peso: 62,5 kg"
        waitFor(latest)
        val top = compose.onNodeWithText(latest).fetchSemanticsNode().boundsInRoot.top
        check(top < compose.onNodeWithText(middle).fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithText("Peso: 70 kg").assertDoesNotExist()
        compose.onNodeWithText(latest).performClick()
        waitFor("Toma 2")
        find("Ejemplo 2")
        find("Volumen drenado: 102,5 ml")
        find("Aspecto: Claro")
        compose.onNodeWithText("Toma 1").assertDoesNotExist()
        back()
        find("Peso: 61,5 kg").performClick()
        waitFor("Este registro no tiene intercambios.")
        find("Sin observaciones.")
        compose.onNodeWithContentDescription("Volver").performClick()
        runBlocking { db.disableNetwork().await() }
        find(middle).performClick()
        waitFor("Reintentar")
        compose.onNodeWithText("Toma 2").assertDoesNotExist()
        runBlocking { db.enableNetwork().await() }
        find("Reintentar").performClick()
        waitFor("Toma 1")
        find("Volumen drenado: 101,5 ml")
        compose.onNodeWithText("Toma 2").assertDoesNotExist()
        compose.onNodeWithContentDescription("Cerrar sesión").performClick()
        waitFor("Iniciar sesión")
        check(auth.currentUser == null)
        login("emptyEmail")
        waitFor("¡Hola, Sara!")
        click("Mis pacientes")
        waitFor("No tienes pacientes asignados.")
        for (text in listOf("Ejemplo 1", "Toma 1", middle, "Detalle del registro")) {
            compose.onNodeWithText(text).assertDoesNotExist()
        }
        runBlocking {
            expectDenied { db.document("dailyRecords/second").get(Source.SERVER).await() }
            expectDenied { db.document("exchanges/take-1").get(Source.SERVER).await() }
        }
    }

    private fun capture(name: String, folder: String = "nurse") {
        compose.waitForIdle()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(compose.activity.getExternalFilesDir(folder), "$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    // La captura del dispositivo incluye el diálogo de confirmación, que tiene su propia ventana.
    private fun captureDevice(name: String, folder: String) {
        compose.waitForIdle()
        val image = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        File(compose.activity.getExternalFilesDir(folder), "$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun captureReview(name: String) = captureDevice(name, "review")

    // M-01: historial del paciente. Solo lectura de registros propios sembrados en demo-dialink.
    @Test
    fun historyJourney() = withLocalFirebase { auth, db ->
        var scale by mutableFloatStateOf(1f)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(scale)) {
                AppTheme { AppNavigation() }
            }
        }
        val args = InstrumentationRegistry.getArguments()
        fun login(key: String) {
            waitFor("Iniciar sesión")
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(checkNotNull(args.getString(key)))
            fields[1].performTextReplacement(checkNotNull(args.getString("password")))
            click("Entrar")
        }
        fun find(text: String) = compose.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText(text)).let { compose.onNodeWithText(text).assertIsDisplayed() }
        // Espera la carga y desplaza la lista aunque la tarjeta todavía no esté compuesta.
        fun waitForItem(text: String) {
            compose.waitUntil(30_000) {
                try {
                    find(text)
                    true
                } catch (_: AssertionError) {
                    false
                }
            }
        }
        fun shot(name: String) = captureDevice(name, "history")
        val repo = FirestoreRepo()

        login("email")
        waitFor("Panel de Paciente")
        val uid = checkNotNull(auth.currentUser).uid
        runBlocking {
            // El paciente no puede consultar incidencias ni registros ajenos.
            expectDenied {
                db.collection("incidents").whereEqualTo("patientId", "patient001").get(Source.SERVER).await()
            }
            expectDenied { db.document("dailyRecords/foreign").get(Source.SERVER).await() }
            check(repo.loadPatientDailyRecords().map { it.id } == listOf("h-new", "h-mid", "h-old"))
            val takes = repo.loadPatientExchanges("h-old")
            check(takes.map { it.id } == listOf("hx-1", "hx-2"))
            check(takes.map { it.status } == listOf("VALIDATED", "PENDING"))
            check(repo.loadPatientDailyRecords().single { it.id == "h-mid" }.status == "PENDING")
        }

        compose.onNodeWithText("Historial").performClick()
        for (weight in listOf("70,5", "69,5")) {
            waitForItem("Peso: $weight kg")
            compose.onNodeWithText("Peso: $weight kg").assert(hasText("Pendiente de revisión"))
        }
        compose.onNodeWithText("Peso: 70 kg").assertDoesNotExist()
        for (hidden in listOf(uid, "patient001")) {
            check(compose.onAllNodesWithText(hidden, substring = true).fetchSemanticsNodes().isEmpty())
        }
        shot("listado")

        // Detalle con sus tomas vinculadas por dailyRecordId y la revisión sin UID.
        find("Peso: 68,5 kg").performClick()
        waitForItem("Toma 2")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Revisado por enfermería"))
        find("Nota ficticia antigua")
        find("Revisión ficticia de las constantes")
        find("Volumen drenado: 101,5 ml")
        find("Aspecto: Turbio")
        find("Sin observaciones de enfermería.")
        compose.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("No significa que los valores sean normales", substring = true))
        compose.onNodeWithText("Volumen drenado: 103,5 ml").assertDoesNotExist()
        check(compose.onAllNodesWithText(uid, substring = true).fetchSemanticsNodes().isEmpty())
        shot("detalle")
        compose.onNodeWithContentDescription("Volver").performClick()

        // Error y reintento con la red del cliente desactivada.
        waitForItem("Peso: 70,5 kg")
        runBlocking { db.disableNetwork().await() }
        find("Actualizar historial").performClick()
        waitForItem("Reintentar")
        shot("error")
        runBlocking { db.enableNetwork().await() }
        compose.onNodeWithText("Reintentar").performClick()
        waitForItem("Peso: 70,5 kg")

        // Fuente al 200 %: el listado sigue siendo navegable y los botones mantienen su tamaño.
        scale = 2f
        compose.waitForIdle()
        find("Actualizar historial").assertHeightIsAtLeast(48.dp)
        find("Peso: 69,5 kg")
        shot("listado-200")
        scale = 1f
        compose.waitForIdle()

        // Al cambiar de cuenta no queda ningún dato del paciente anterior.
        compose.onNodeWithText("Inicio").performClick()
        waitFor("Panel de Paciente")
        compose.onNodeWithContentDescription("Cerrar sesión").performClick()
        waitFor("Iniciar sesión")
        check(auth.currentUser == null)
        login("otherEmail")
        waitFor("Panel de Paciente")
        compose.onNodeWithText("Historial").performClick()
        waitForItem("Peso: 70 kg")
        for (text in listOf("Peso: 70,5 kg", "Peso: 68,5 kg", "Nota ficticia antigua")) {
            compose.onNodeWithText(text).assertDoesNotExist()
        }
        runBlocking {
            check(repo.loadPatientExchanges("h-old").isEmpty())
            expectDenied { db.document("dailyRecords/h-old").get(Source.SERVER).await() }
        }
        find("Peso: 70 kg").performClick()
        waitForItem("Volumen drenado: 104,5 ml")
        shot("otra-cuenta")
    }

    @Test
    fun incidentJourney() = withLocalFirebase { auth, db ->
        compose.setContent { AppTheme { AppNavigation() } }
        val args = InstrumentationRegistry.getArguments()
        val repo = FirestoreRepo()
        val reason = "Solicito valoración de las constantes registradas."
        val takeReason = "Solicito revisar los datos de esta toma."
        val action = "Derivar al nefrólogo"
        val confirm = "Confirmar derivación"
        val success = "Incidencia guardada para el nefrólogo asignado."
        fun shot(name: String) = captureDevice(name, "incidents")
        fun login(key: String) {
            waitFor("Iniciar sesión")
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(checkNotNull(args.getString(key)))
            fields[1].performTextReplacement(checkNotNull(args.getString("password")))
            click("Entrar")
        }
        fun logout() {
            compose.onNodeWithContentDescription("Cerrar sesión").performClick()
            waitFor("Iniciar sesión")
            check(auth.currentUser == null)
            compose.onNodeWithText(reason).assertDoesNotExist()
            compose.onNodeWithText(takeReason).assertDoesNotExist()
        }
        fun find(text: String) = compose.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText(text)).let { compose.onNodeWithText(text).assertIsDisplayed() }

        login("teamEmail")
        waitFor("¡Hola, Marta!")
        shot("01-panel")
        click("Incidencias")
        waitFor("No hay incidencias")
        compose.onNodeWithText("Pacientes").performClick()
        waitFor("3 pacientes")
        compose.onNodeWithText("Molina Pérez, Carmen").performClick()
        click("Ver registros clínicos")
        waitFor("Peso: 63,5 kg")
        compose.onNodeWithText("Peso: 63,5 kg").performClick()
        waitFor("Constantes validadas")
        val actions = compose.onAllNodesWithText(action)
        compose.waitUntil(30_000) {
            runCatching { actions.onFirst().assertIsEnabled() }.isSuccess
        }
        shot("02-constantes")
        actions.onFirst().performScrollTo().performClick()
        waitFor(confirm)
        compose.onNodeWithText(confirm).assertIsNotEnabled()
        click("Cancelar")
        actions.onFirst().performScrollTo().performClick()
        waitFor(confirm)
        compose.onNode(hasSetTextAction()).performTextReplacement(reason)
        shot("03-confirmar")
        runBlocking { db.disableNetwork().await() }
        click(confirm)
        waitFor("Reintentar")
        compose.onNodeWithText(reason).assertExists()
        compose.onNodeWithText(success).assertDoesNotExist()
        shot("04-error")
        runBlocking { db.enableNetwork().await() }
        click("Reintentar")
        waitFor(confirm)
        compose.onNodeWithText(reason).assertExists()
        click(confirm)
        waitFor(success)
        shot("05-guardada")
        click("Aceptar")
        find("Registro derivado")
        find("Constantes validadas")
        compose.onNodeWithContentDescription("Volver").performClick()
        find("Peso: 62,5 kg").performClick()
        waitFor("Toma 1")
        find("Validar intercambio")
        actions.onLast().performScrollTo().assertIsDisplayed()
        shot("06-intercambio")
        actions.onLast().performClick()
        waitFor(confirm)
        compose.onNodeWithText("Toma 1 ·", substring = true).assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement(takeReason)
        click(confirm)
        waitFor(success)
        click("Aceptar")
        find("Intercambio pendiente")
        find("Registro derivado")
        runBlocking {
            val file = repo.loadAssignedPatients().single { it.id == "DL-003" }
            val daily = repo.loadAssignedDailyRecords(file).first()
            val source = IncidentSource(daily, null)
            val target = repo.loadReferralTarget(source)
            check(target.alreadySent)
            check(!repo.createIncident(source, checkNotNull(target.nephrologistId), "Segundo intento"))
            check(daily.status == "VALIDATED" && daily.notes == "Ejemplo 2")
        }
        compose.onNodeWithText("Inicio").performClick()
        waitFor("¡Hola, Marta!")
        click("Incidencias")
        waitFor(takeReason)
        find(reason)
        shot("07-listado")
        runBlocking { db.disableNetwork().await() }
        compose.onNodeWithContentDescription("Actualizar incidencias").performClick()
        waitFor("Reintentar")
        compose.onNodeWithText(reason).assertDoesNotExist()
        runBlocking { db.enableNetwork().await() }
        compose.onNodeWithText("Reintentar").performClick()
        waitFor(takeReason)
        logout()
        login("emptyEmail")
        waitFor("¡Hola, Sara!")
        click("Incidencias")
        waitFor("No hay incidencias")
        compose.onNodeWithText(reason).assertDoesNotExist()
        compose.onNodeWithText(takeReason).assertDoesNotExist()
        runBlocking { expectDenied { db.document("incidents/DAILY_RECORD_latest").get(Source.SERVER).await() } }
        logout()
        // El panel de nefrología usa el mismo método con sus propias asignaciones.
        runBlocking {
            auth.signInWithEmailAndPassword(checkNotNull(args.getString("doctorEmail")),
                checkNotNull(args.getString("password"))).await()
            val incidents = repo.loadAssignedIncidents()
            check(incidents.map { it.reason } == listOf(takeReason, reason))
            check(incidents.all { it.patient.id == "DL-003" && it.status == "OPEN" })
            auth.signOut()
        }
    }

    @Test
    fun reviewJourney() = withLocalFirebase { auth, db ->
        compose.setContent { AppTheme { AppNavigation() } }
        val args = InstrumentationRegistry.getArguments()
        val latest = "Peso: 63,5 kg"
        val notes = "He revisado las constantes del registro."
        val takeNotes = "Revisado el horario de la toma."
        fun find(text: String) = compose.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText(text)).let { compose.onNodeWithText(text).assertIsDisplayed() }
        fun back() = compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("Iniciar sesión")
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement(checkNotNull(args.getString("teamEmail")))
        fields[1].performTextReplacement(checkNotNull(args.getString("password")))
        click("Entrar")
        waitFor("¡Hola, Marta!")
        captureReview("01-panel")
        click("Revisar registros")
        waitFor("3 pacientes")
        compose.onNodeWithText("Álvarez Gil, Álvaro").performClick()
        waitFor("No hay revisiones pendientes.")
        back()
        waitFor("3 pacientes")
        compose.onNodeWithText("Molina Pérez, Carmen").performClick()
        waitFor(latest)
        captureReview("02-pendientes")
        compose.onNodeWithText(latest).performClick()
        waitFor("Toma 2")
        find("Validar constantes").assertIsEnabled().performClick()
        click("Cancelar")
        find("Validar constantes").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement(notes)
        captureReview("03-confirmar")
        runBlocking { db.disableNetwork().await() }
        click("Confirmar validación")
        waitFor("Reintentar")
        compose.onNodeWithText("Revisión guardada.").assertDoesNotExist()
        compose.onNodeWithText(notes).assertExists()
        captureReview("04-error")
        runBlocking { db.enableNetwork().await() }
        click("Reintentar")
        waitFor("Revisión guardada.")
        captureReview("05-guardada")
        click("Aceptar")
        find("Ejemplo 2")
        find(notes)
        compose.onNodeWithText("Validar constantes").assertDoesNotExist()
        back()
        waitFor("Constantes validadas")
        captureReview("06-toma-pendiente")
        compose.onNodeWithText(latest).performClick()
        waitFor("Toma 2")
        find("Validar intercambio").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement(takeNotes)
        click("Confirmar validación")
        waitFor("Revisión guardada.")
        click("Aceptar")
        find(takeNotes)
        back()
        waitFor("Registros pendientes")
        compose.onNodeWithText(latest).assertDoesNotExist()
        compose.onNodeWithContentDescription("Actualizar registros").performClick()
        waitFor("Peso: 62,5 kg")
        compose.onNodeWithText(latest).assertDoesNotExist()
        compose.onNodeWithText("Pacientes").performClick()
        waitFor("Mis pacientes")
        compose.onNodeWithText("Molina Pérez, Carmen").performClick()
        click("Ver registros clínicos")
        waitFor(latest)
        compose.onNodeWithText(latest).performClick()
        waitFor("Toma 2")
        find(notes)
        captureReview("07-constantes")
        find(takeNotes)
        captureReview("08-intercambio")
        compose.onNodeWithText("Validar intercambio").assertDoesNotExist()
        runBlocking {
            val repo = FirestoreRepo()
            val patient = repo.loadAssignedPatients().single { it.id == "DL-003" }
            val daily = repo.loadAssignedDailyRecords(patient).first()
            val take = repo.loadAssignedExchanges(daily).single()
            check(daily.notes == "Ejemplo 2" && daily.review?.nurseNotes == notes)
            check(take.review?.nurseNotes == takeNotes)
            for (review in listOfNotNull(daily.review, take.review)) {
                check(review.reviewedBy == auth.currentUser?.uid && review.reviewedAtMillis > 0)
            }
            val repeated = repo.validateRecord(daily, take, "Reintento")
            check(!repeated.created && repeated.review == take.review)
        }
        compose.onNodeWithContentDescription("Cerrar sesión").performClick()
        waitFor("Iniciar sesión")
        check(auth.currentUser == null)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun prescriptionJourney() = withLocalFirebase { auth, db ->
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                AppTheme { AppNavigation() }
            }
        }
        val args = InstrumentationRegistry.getArguments()
        val fields = compose.onAllNodes(hasSetTextAction())
        fun login() {
            waitFor("Iniciar sesión")
            fields[0].performTextReplacement(checkNotNull(args.getString("doctorEmail")))
            fields[1].performTextReplacement(checkNotNull(args.getString("password")))
            click("Entrar")
            waitFor("Tienes 2 pacientes asignados.")
        }
        fun open(name: String) {
            click("Consultar pacientes")
            waitFor("Buscar")
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(name))
            compose.onNodeWithText(name).performClick()
            waitFor("Ficha del paciente")
            click("Pauta de diálisis")
        }
        fun shot(name: String) = captureDevice(name + "-200", "prescription")
        fun fill(index: Int, value: String) {
            fields[index].performScrollTo().assertHeightIsAtLeast(64.dp).performTextReplacement(value)
        }
        fun back() = compose.onNodeWithContentDescription("Volver").performClick()
        login()
        val uid = checkNotNull(auth.currentUser).uid
        val repo = FirestoreRepo(uid)
        runBlocking {
            expectDenied { repo.loadPrescription("patient002") }
            expectDenied { repo.loadPrescriptionHistory("patient002") }
            check(repo.loadPrescription("patient001") == null)
        }
        open("Ficticio, Paciente")
        waitFor("Crear pauta")
        shot("01-sin-pauta")
        click("Crear pauta")
        waitFor("Datos obligatorios")
        click("Revisar cambios")
        waitFor("Corrige los campos")
        compose.onNodeWithText("Escribe el tipo de solución.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Confirmar publicación").assertDoesNotExist()
        fill(0, "5")
        fill(1, "123,5")
        fill(2, "Solución A")
        fill(3, "1.25")
        fill(5, "Texto ficticio")
        fields[0].performScrollTo()
        shot("02-formulario")
        click("Revisar cambios")
        waitFor("Resumen de cambios")
        compose.onNodeWithText("1,25").performScrollTo().assertIsDisplayed()
        runBlocking { db.disableNetwork().await() }
        click("Confirmar publicación")
        waitFor("Reintentar")
        compose.onNodeWithText("Solución A").assertExists()
        runBlocking { db.enableNetwork().await() }
        click("Reintentar")
        waitFor("Pauta publicada.")
        shot("03-vigente")
        val first = runBlocking { checkNotNull(repo.loadPrescription("patient001")) }
        check(first.createdBy == uid && first.previousVersionId == null)
        click("Modificar pauta")
        waitFor("Datos obligatorios")
        fields[1].assert(hasText("123,5"))
        fields[5].assert(hasText("Texto ficticio"))
        fill(2, "Solución B")
        fill(4, "Cuidado de prueba")
        fill(6, "Actividad de prueba")
        fill(5, "")
        click("Revisar cambios")
        waitFor("Antes · Solución A")
        compose.onNodeWithText("Ahora · Se elimina").performScrollTo().assertIsDisplayed()
        // Otra sesión del mismo profesional publica mientras el resumen sigue abierto.
        val other = Publication(java.util.UUID.randomUUID().toString(), first.versionId, first.treatment.copy(solutionType = "Cambio simultáneo"))
        runBlocking {
            expectDenied { repo.publishPrescription("patient002", other) }
            check(!repo.publishPrescription("patient001", other).conflict)
        }
        click("Confirmar publicación")
        waitFor("La pauta ha cambiado")
        compose.onNodeWithText("Confirmar publicación").assertDoesNotExist()
        shot("04-conflicto")
        click("Revisar mi borrador")
        waitFor("Datos obligatorios")
        fields[2].assert(hasText("Solución B"))
        click("Revisar cambios")
        waitFor("Antes · Cambio simultáneo")
        compose.onNodeWithText("Ahora · Se elimina").performScrollTo()
        shot("05-resumen")
        click("Confirmar publicación")
        waitFor("Pauta publicada.")
        runBlocking {
            val latest = checkNotNull(repo.loadPrescription("patient001"))
            check(latest.previousVersionId == other.versionId && latest.treatment.solutionType == "Solución B")
            // Una respuesta perdida se reconoce incluso cuando la versión ya no es la vigente.
            val repeated = repo.publishPrescription("patient001", other)
            check(!repeated.conflict && repeated.current == latest)
            val versions = repo.loadPrescriptionHistory("patient001")
            check(versions.size == 3 && versions.first() == latest && versions.last() == first)
        }
        click("Historial de pautas")
        waitFor("Versión 3")
        shot("06-historial")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Ver versión 1"))
        click("Ver versión 1")
        waitFor("Versión publicada")
        compose.onNodeWithText("Autor · $uid").assertExists()
        compose.onNodeWithText("Solución A").performScrollTo().assertIsDisplayed()
        shot("07-detalle")
        back()
        waitFor("Historial de pautas")
        back()
        waitFor("Modificar pauta")
        click("Modificar pauta")
        fill(2, "Borrador temporal")
        compose.onNodeWithText("Inicio").performClick()
        waitFor("Consultar pacientes")
        open("Molina Pérez, Carmen")
        waitFor("Crear pauta")
        click("Crear pauta")
        waitFor("Datos obligatorios")
        compose.onNodeWithText("Borrador temporal").assertDoesNotExist()
        fill(2, "Solo en memoria")
        compose.onNodeWithContentDescription("Cerrar sesión").performClick()
        login()
        open("Molina Pérez, Carmen")
        waitFor("Crear pauta")
        click("Crear pauta")
        waitFor("Datos obligatorios")
        compose.onNodeWithText("Solo en memoria").assertDoesNotExist()
        compose.onNodeWithContentDescription("Cerrar sesión").performClick()
        waitFor("Iniciar sesión")
    }

    // Fijar el instante del corte sin depender de la velocidad de la navegación.
    @Test
    fun notificationOffline() = withLocalFirebase { auth, db ->
        val args = InstrumentationRegistry.getArguments()
        val uid = runBlocking {
            auth.signInWithEmailAndPassword(checkNotNull(args.getString("email")),
                checkNotNull(args.getString("password"))).await()
            checkNotNull(auth.currentUser).uid
        }
        val repo = FirestoreRepo()
        val current = runBlocking { checkNotNull(repo.readCurrentPrescription(uid, null)) }
        val ref = db.document("users/$uid/notifications/prescription_${current.versionId}")
        val notice = PatientNotice(ref.id, NoticeType.PRESCRIPTION_UPDATED, current.versionId, current.effectiveAtMillis, true)
        var cut = true
        val model = compose.runOnUiThread {
            NotificationsViewModel(uid, listen = { _, _, _, receive -> receive(listOf(notice)) },
                mark = { user, source ->
                    if (cut) {
                        // Forzar un fallo de lectura del servidor justo antes de enviar la transacción.
                        db.disableNetwork().await()
                        ref.get(Source.SERVER).await()
                    }
                    repo.markNotificationRead(user, source)
                }).also {
                it.start()
                it.showInbox()
                check(it.select(notice))
                it.hideInbox()
            }
        }
        fun checkPending() = runBlocking {
            db.enableNetwork().await()
            val saved = ref.get(Source.SERVER).await()
            check(saved.exists() && saved.getTimestamp("readAt") == null)
        }
        runBlocking { db.disableNetwork().await() }
        compose.setContent { AppTheme { CurrentPrescription(uid, notifications = model) } }
        waitFor("No se ha podido consultar la pauta")
        checkPending()
        click("Reintentar")
        waitFor("Reintentar marcado")
        compose.onNodeWithText("Tipo de solución: Solución B").assertExists()
        capture("error-marcado-100", "notifications")
        checkPending()
        compose.runOnIdle { cut = false }
        compose.onNodeWithText("Reintentar marcado").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(30_000) { model.opened.value?.notice?.unread == false }
        runBlocking { checkNotNull(ref.get(Source.SERVER).await().getTimestamp("readAt")) }
        compose.runOnIdle { model.stop() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun notificationLive() = withLocalFirebase { auth, db ->
        val args = InstrumentationRegistry.getArguments()
        runBlocking {
            auth.signInWithEmailAndPassword(checkNotNull(args.getString("email")),
                checkNotNull(args.getString("password"))).await()
        }
        val uid = checkNotNull(auth.currentUser).uid
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1f)) {
                AppTheme { AppNavigation() }
            }
        }
        fun bell(label: String) {
            compose.waitUntil(30_000) {
                compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(label).assertIsDisplayed().assertIsEnabled().assert(hasClickAction())
                .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        bell("Avisos sin leer")
        val model = compose.runOnIdle {
            ViewModelProvider(compose.activity)["notifications/$uid", NotificationsViewModel::class.java]
        }
        fun checkOrder(count: Int) {
            compose.waitUntil(30_000) { model.inbox.value?.notices?.size == count }
            val list = checkNotNull(model.inbox.value).notices
            check(list.zipWithNext().all { (a, b) -> a.createdAtMillis > b.createdAtMillis })
            check(list.map { it.sourceId }.distinct().size == count)
            val id = runBlocking { db.document("patients/patient001/prescriptions/current")
                .get(Source.SERVER).await().getString("versionId") }
            check(list.first().sourceId == id)
        }
        captureDevice("campana-100", "notifications")
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun hasBell(node: android.view.accessibility.AccessibilityNodeInfo?, button: Boolean = false): Boolean {
            if (node == null) return false
            // Android puede exponer la descripción en el icono hijo del botón.
            val clickable = button || (node.isClickable && node.isEnabled)
            if (node.contentDescription?.toString() == "Avisos sin leer") return clickable
            return (0 until node.childCount).any { hasBell(node.getChild(it), clickable) }
        }
        automation.waitForIdle(300, 5000)
        val accessibleBell = hasBell(automation.rootInActiveWindow)
        compose.onNodeWithContentDescription("Avisos sin leer").performClick()
        checkOrder(3)
        waitFor("Pendiente")
        captureDevice("bandeja-100", "notifications")
        val filter = compose.onNodeWithText("Solo pendientes")
        filter.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        // Salir del modo táctil antes de solicitar el foco de teclado.
        val keyboard = InstrumentationRegistry.getInstrumentation()
        keyboard.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        filter.performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        keyboard.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
        compose.waitForIdle()
        val keyboardFilter = model.inbox.value?.pending == true
        // Registrar las dos comprobaciones del dispositivo por separado del recorrido táctil.
        File(compose.activity.getExternalFilesDir("notifications"), "accesibilidad.txt").writeText(
            "Campana accesible en Android = $accessibleBell\nFiltro con teclado = $keyboardFilter\n"
        )
        check(accessibleBell && keyboardFilter)
        filter.assertIsOn()
        compose.waitUntil(30_000) { model.inbox.value?.notices?.size == 1 }
        compose.onNodeWithText("Ver pauta vigente").assertHeightIsAtLeast(48.dp).performClick()
        waitFor("Tipo de solución: Solución B")
        compose.waitUntil(30_000) { model.opened.value?.notice?.unread == false }
        captureDevice("vigente-100", "notifications")
        fun back() = compose.onNodeWithContentDescription("Volver")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        back()
        waitFor("No tienes avisos pendientes.")
        back()
        bell("Avisos")
        captureDevice("sin-pendientes-100", "notifications")
        fun checkStopped() {
            check(model.bell.value == Bell.LOADING && model.opened.value == null)
            check(checkNotNull(model.inbox.value).notices.isEmpty())
        }
        withLocalDoctor { doctorDb ->
            replacePrescription(doctorDb)
            bell("Avisos sin leer")
            compose.onNodeWithContentDescription("Avisos sin leer").performClick()
            waitFor("Pendiente")
            filter.assertIsOn().performClick()
            checkOrder(4)
            replacePrescription(doctorDb)
            checkOrder(5)
            captureDevice("directo-100", "notifications")
            val scenario = compose.activityRule.scenario
            scenario.moveToState(Lifecycle.State.CREATED)
            checkStopped()
            replacePrescription(doctorDb)
            checkStopped()
            scenario.moveToState(Lifecycle.State.RESUMED)
        }
        checkOrder(6)
        runBlocking { db.disableNetwork().await() }
        waitFor("No se han podido comprobar los avisos")
        compose.onNodeWithText("Pendiente").assertDoesNotExist()
        captureDevice("sin-conexion-100", "notifications")
        runBlocking { db.enableNetwork().await() }
        checkOrder(6)
        back()
        bell("Avisos sin leer")
        compose.onNodeWithContentDescription("Cerrar sesión").performClick()
        waitFor("Iniciar sesión")
        checkStopped()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun notificationPages() = withLocalFirebase { auth, db ->
        val args = InstrumentationRegistry.getArguments()
        val uid = runBlocking {
            auth.signInWithEmailAndPassword(checkNotNull(args.getString("otherEmail")),
                checkNotNull(args.getString("password"))).await()
            checkNotNull(auth.currentUser).uid
        }
        val model = compose.runOnUiThread { NotificationsViewModel(uid) }
        var scale by mutableFloatStateOf(1f)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 560.dp)) then
                DeviceConfigurationOverride.FontScale(scale)) {
                AppTheme { NotificationsScreen(model, {}, {}, onOpen = {}) }
            }
        }
        fun scroll(label: String) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        waitFor("Consultando avisos…")
        runBlocking { db.disableNetwork().await() }
        compose.runOnIdle { model.showInbox() }
        waitFor("No se han podido comprobar los avisos")
        runBlocking { db.enableNetwork().await() }
        scroll("Reintentar")
        compose.onNodeWithText("Reintentar").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.runOnIdle { model.start() }
        compose.waitUntil(30_000) { model.inbox.value?.notices?.size == 20 && model.bell.value == Bell.PENDING }
        check(checkNotNull(model.inbox.value).notices.none { it.unread })
        waitFor("Leído")
        capture("pequena-100", "notifications")
        compose.runOnIdle { scale = 2f }
        compose.onAllNodesWithText("Ver pauta vigente").onFirst().performScrollTo()
        capture("pequena-200", "notifications")
        scroll("Cargar más")
        compose.onNodeWithText("Cargar más").assertHeightIsAtLeast(56.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.waitUntil(30_000) { model.inbox.value?.notices?.size == 21 }
        check(checkNotNull(model.inbox.value).notices.last().unread)
        scroll("Nueva pauta disponible")
        scroll("Solo pendientes")
        compose.onNodeWithText("Solo pendientes").performClick()
        compose.waitUntil(30_000) { model.inbox.value?.notices?.size == 1 }
        check(model.inbox.value?.limit == 20)
        scroll("Pendiente")
        compose.onNodeWithText("Leído").assertDoesNotExist()
        for (text in listOf("Solo pendientes", "Pendiente", "Nueva pauta disponible", "Ver pauta vigente")) {
            scroll(text)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
            val layout = layouts.single()
            val lines = 0 until layout.lineCount
            // Admitir el redondeo de un píxel entre el ancho de línea y el tamaño entero.
            check(!layout.didOverflowHeight && layout.getLineEnd(lines.last) == text.length &&
                lines.none { layout.isLineEllipsized(it) || layout.getLineLeft(it) < -1f ||
                    layout.getLineRight(it) > layout.size.width + 1f }) {
                "Layout $text, ${layout.size}, ${lines.map { layout.getLineRight(it) }}"
            }
        }
        compose.onNodeWithText("Ver pauta vigente").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        capture("filtro-200", "notifications")
        compose.runOnIdle { model.stop() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun readPrescriptionJourney() = withLocalFirebase { auth, db ->
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                AppTheme { AppNavigation() }
            }
        }
        val args = InstrumentationRegistry.getArguments()
        fun login(key: String) {
            waitFor("Iniciar sesión")
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(checkNotNull(args.getString(key)))
            fields[1].performTextReplacement(checkNotNull(args.getString("password")))
            click("Entrar")
            waitFor(if (key == "nurseEmail") "Panel de Enfermería" else "Panel de Paciente")
        }
        fun logout() {
            compose.onNodeWithContentDescription("Cerrar sesión").performClick()
            waitFor("Iniciar sesión")
            check(auth.currentUser == null)
            compose.onNodeWithText("Solución B", substring = true).assertDoesNotExist()
        }
        fun select(label: String) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
            compose.onNodeWithText(label).performClick()
        }
        fun shot(name: String) = captureDevice(name + "-200", "prescription")
        fun readOnly() {
            for (action in listOf("Crear pauta", "Modificar pauta", "Historial de pautas")) {
                compose.onNodeWithText(action).assertDoesNotExist()
            }
        }
        fun checkCurrent() {
            waitFor("Tipo de solución: Solución B")
            readOnly()
            compose.onNodeWithText("Vigente desde el", substring = true).assertExists()
            compose.onNodeWithText("Intercambios diarios: 5").assertExists()
            compose.onNodeWithText("Volumen de infusión por intercambio: 123,5 mL").assertExists()
            compose.onNodeWithText("Tiempo de permanencia: 1,25 h").assertExists()
            compose.onNodeWithText("Cuidado de prueba").assertExists()
            compose.onNodeWithText("Actividad física: Actividad de prueba").assertExists()
            compose.onNodeWithText("Texto ficticio", substring = true).assertDoesNotExist()
            runBlocking {
                val patient = db.document("patients/patient001")
                val current = patient.collection("prescriptions").document("current")
                val id = checkNotNull(current.get(Source.SERVER).await().getString("versionId"))
                expectDenied { patient.collection("prescriptionVersions").document(id).get(Source.SERVER).await() }
                expectDenied { current.update("solutionType", "Cambio denegado").await() }
                expectDenied { db.document("patients/patient002/prescriptions/current").get(Source.SERVER).await() }
            }
        }
        login("email")
        select("Ver prescripción")
        checkCurrent()
        shot("08-paciente")
        compose.onNodeWithText("Abrir asistente automático").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(56.dp)
        shot("09-indicaciones")
        runBlocking { db.disableNetwork().await() }
        click("Actualizar")
        waitFor("Reintentar")
        compose.onNodeWithText("Solución B", substring = true).assertDoesNotExist()
        shot("10-error")
        runBlocking { db.enableNetwork().await() }
        click("Reintentar")
        waitFor("Tipo de solución: Solución B")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Panel de Paciente")
        fun openBell(label: String) {
            compose.waitUntil(30_000) {
                compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
            }
            val bell = compose.onNodeWithContentDescription(label).assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            if (label == "Avisos sin leer") captureDevice("campana-200", "notifications")
            bell.performClick()
            waitFor("Solo pendientes")
        }
        val notices = db.collection("users/${checkNotNull(auth.currentUser).uid}/notifications")
            .whereEqualTo("patientId", "patient001")
        fun pendingCount() = runBlocking {
            notices.get(Source.SERVER).await().documents.count { it.getTimestamp("readAt") == null }
        }
        openBell("Avisos sin leer")
        waitFor("Pendiente")
        check(pendingCount() == 3)
        shot("14-avisos")
        compose.onNodeWithText("Solo pendientes").performClick()
        waitFor("Se ha actualizado tu pauta")
        val firstAction = hasText("Ver pauta vigente") and hasAnySibling(hasText("Nueva pauta disponible"))
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(firstAction)
        compose.onNode(firstAction).assertIsDisplayed().assertHeightIsAtLeast(56.dp).performClick()
        waitFor("Hay una pauta posterior")
        checkCurrent()
        shot("15-pauta-posterior")
        compose.waitUntil(30_000) { pendingCount() == 2 }
        val read = runBlocking { notices.get(Source.SERVER).await().documents.single { it.getTimestamp("readAt") != null } }
        check(read.getString("type") == "PRESCRIPTION_CREATED")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Solo pendientes")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Solo pendientes"))
        compose.onNodeWithText("Solo pendientes").performClick()
        waitFor("Se ha actualizado tu pauta")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(firstAction)
        compose.onNodeWithText("Leído").assertIsDisplayed()
        shot("16-leido")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Panel de Paciente")
        logout()
        login("otherEmail")
        openBell("Avisos")
        waitFor("No tienes avisos.")
        compose.onNodeWithText("Pendiente").assertDoesNotExist()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Panel de Paciente")
        select("Ver prescripción")
        waitFor("Tu prescripción todavía")
        readOnly()
        compose.onNodeWithText("Solución B", substring = true).assertDoesNotExist()
        shot("11-sin-pauta")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Panel de Paciente")
        logout()
        login("nurseEmail")
        waitFor("Mis pacientes")
        click("Mis pacientes")
        waitFor("Buscar")
        select("Ficticio, Paciente")
        waitFor("Ficha del paciente")
        click("Pauta de diálisis")
        checkCurrent()
        compose.onNodeWithText("Abrir asistente automático").assertDoesNotExist()
        shot("12-enfermeria")
        compose.onNodeWithText("Pacientes").performClick()
        waitFor("Buscar")
        select("Molina Pérez, Carmen")
        waitFor("Ficha del paciente")
        click("Pauta de diálisis")
        waitFor("Este paciente no tiene una pauta vigente.")
        readOnly()
        compose.onNodeWithText("Solución B", substring = true).assertDoesNotExist()
        shot("13-otra-ficha")
        logout()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun doctorJourney() = withLocalFirebase { auth, db ->
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                AppTheme { AppNavigation() }
            }
        }
        val args = InstrumentationRegistry.getArguments()
        fun login(key: String) {
            waitFor("Iniciar sesión")
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(checkNotNull(args.getString(key)))
            fields[1].performTextReplacement(checkNotNull(args.getString("password")))
            click("Entrar")
            waitFor(if (key == "nurseEmail") "Panel de Enfermería" else "Panel de Nefrología")
            check(auth.currentUser?.email == args.getString(key))
        }
        fun logout() {
            compose.onNodeWithContentDescription("Cerrar sesión").assertIsDisplayed()
                .assertIsEnabled().assertHeightIsAtLeast(48.dp).performClick()
            waitFor("Iniciar sesión")
            check(auth.currentUser == null)
            compose.onNodeWithText("Detalle de la incidencia").assertDoesNotExist()
        }
        // Esperar al servidor y buscar también fuera de la zona visible de la LazyColumn.
        fun show(label: String) {
            compose.waitUntil(30_000) {
                try {
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
                    compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
                    true
                } catch (_: AssertionError) {
                    false
                }
            }
        }
        fun openIncident(origin: String, reason: String) {
            show(origin)
            val button = hasText("Ver incidencia y registro") and hasAnySibling(hasText(origin))
            compose.onNode(button).performScrollTo().assertIsDisplayed()
                .assertHeightIsAtLeast(56.dp).performClick()
            waitFor("Detalle de la incidencia")
            show(reason)
            show("Origen: $origin")
        }
        login("doctorEmail")
        waitFor("Tienes 2 pacientes asignados.")
        runBlocking {
            for (path in listOf("patients/patient002", "dailyRecords/foreign",
                "exchanges/hx-foreign", "incidents/DAILY_RECORD_foreign")) {
                expectDenied { db.document(path).get(Source.SERVER).await() }
            }
        }
        click("Consultar pacientes")
        show("2 pacientes · Por apellidos")
        show("Molina Pérez, Carmen")
        show("Buscar")
        compose.onNode(hasSetTextAction()).performTextReplacement("Externo")
        show("No hay resultados para esta búsqueda.")
        show("Buscar")
        compose.onNode(hasSetTextAction()).performTextReplacement("Ficticio")
        show("1 paciente")
        show("Ficticio, Paciente")
        compose.onNodeWithText("Ficticio, Paciente").performClick()
        waitFor("Ficha del paciente")
        click("Ver registros clínicos")
        show("Peso: 68,5 kg")
        compose.onNodeWithText("Peso: 68,5 kg").performClick()
        show("Constantes")
        show("Constantes validadas")
        show("Revisión ficticia de las constantes")
        show("Intercambio validado")
        show("Volumen drenado: 101,5 ml")
        show("Intercambio pendiente")
        show("Volumen drenado: 102,5 ml")
        captureDevice("01-intercambios-200", "doctor")

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Incidencias", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        val label = layouts.single()
        check(label.lineCount == 1 && !label.isLineEllipsized(0) && label.getLineEnd(0) == "Incidencias".length)
        check(label.getLineLeft(0) >= 0 && label.getLineRight(0) <= label.size.width)
        val doctor = FirestoreRepo(checkNotNull(auth.currentUser).uid)
        val items = runBlocking { doctor.loadAssignedIncidents() }
        val daily = items.single { it.sourceId == "h-new" }
        val take = items.single { it.sourceId == "hx-2" }
        check(take.exchangeNumber == 2L)
        val takeLabel = "Intercambio · Toma 2 · ${dateTime(checkNotNull(take.sourceAtMillis))}"
        compose.onNodeWithText("Incidencias").assertIsDisplayed().performClick()
        show("Resueltas")
        click("Resueltas")
        show("No hay incidencias con este estado.")
        show("Abiertas")
        click("Abiertas")
        openIncident("Constantes · ${dateTime(checkNotNull(daily.sourceAtMillis))}", "Revisar medición")
        show("Constantes")
        show("Peso: 70,5 kg")
        show("Constantes pendientes")
        captureDevice("02-constantes-200", "doctor")
        show("Ajustar pauta de diálisis")
        captureDevice("06-ajustar-pauta-200", "doctor")
        click("Ajustar pauta de diálisis")
        waitFor("Crear pauta")
        compose.onNodeWithText("Paciente Ficticio · patient001").assertExists()
        click("Crear pauta")
        waitFor("Datos obligatorios")
        val fields = compose.onAllNodes(hasSetTextAction())
        listOf("5", "123,5", "Solución ficticia", "1,25").forEachIndexed { index, value ->
            fields[index].performScrollTo().performTextReplacement(value)
        }
        click("Revisar cambios")
        waitFor("Resumen de cambios")
        runBlocking {
            check(doctor.loadPrescription(daily.patient.id) == null)
            expectDenied { doctor.loadPrescription("patient002") }
        }
        click("Confirmar publicación")
        waitFor("Pauta publicada.")
        runBlocking {
            check(doctor.loadPrescription(daily.patient.id)?.treatment?.solutionType == "Solución ficticia")
            check(doctor.loadAssignedIncidents().single { it.id == daily.id }.status == "OPEN")
        }
        compose.onNodeWithContentDescription("Volver").performClick()
        show("Revisar medición")
        show("Incidencia abierta")
        show("Peso: 70,5 kg")
        compose.onNodeWithContentDescription("Volver").performClick()
        openIncident(takeLabel, "Revisar segunda toma")
        show("Toma 2")
        show("Intercambio pendiente")
        show("Volumen drenado: 102,5 ml")
        captureDevice("03-toma-200", "doctor")
        show("Constantes")
        show("Peso: 68,5 kg")
        show("Constantes validadas")
        val notes = "Valoración ficticia de la toma."
        show("Ajustar pauta de diálisis")
        click("Ajustar pauta de diálisis")
        waitFor("Modificar pauta")
        compose.onNodeWithText("Solución ficticia").assertExists()
        compose.onNodeWithContentDescription("Volver").performClick()
        show("Resolver incidencia")
        click("Resolver incidencia")
        waitFor("Continuar")
        compose.onNodeWithText("Continuar").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement(notes)
        click("Continuar")
        waitFor("Confirmar resolución")
        click("Volver a editar")
        compose.onNodeWithText(notes).assertExists()
        click("Continuar")
        compose.onNodeWithText("Confirmar resolución").performScrollTo().assertIsDisplayed()
        captureDevice("04-confirmar-200", "doctor")
        runBlocking { db.disableNetwork().await() }
        click("Confirmar resolución")
        waitFor("Reintentar")
        compose.onNodeWithText(notes).assertExists()
        compose.onNodeWithText("Resolución guardada.").assertDoesNotExist()
        runBlocking { db.enableNetwork().await() }
        click("Reintentar")
        waitFor("Resolución guardada.")
        click("Aceptar")
        show("Incidencia resuelta")
        show(notes)
        captureDevice("05-resuelta-200", "doctor")
        val saved = runBlocking { doctor.resolveIncident(take, "Intento repetido") }
        check(!saved.created && saved.resolution.resolutionNotes == notes)
        val date = "Resuelta el ${dateTime(saved.resolution.resolvedAtMillis)}"
        show(date)
        compose.onNodeWithContentDescription("Volver").performClick()
        show("Resueltas")
        click("Resueltas")
        openIncident(takeLabel, "Revisar segunda toma")
        show(notes)
        show("Constantes validadas")
        compose.onNodeWithText("Resolver incidencia").assertDoesNotExist()
        logout()

        login("nurseEmail")
        click("Incidencias")
        show("Incidencia resuelta")
        show(date)
        show(notes)
        compose.onNodeWithText("Resolver incidencia").assertDoesNotExist()
        captureDevice("06-enfermeria-200", "doctor")
        show("Incidencia abierta")
        logout()

        login("secondDoctorEmail")
        waitFor("Tienes 1 paciente asignado.")
        click("Consultar pacientes")
        show("Externo, Paciente")
        compose.onNodeWithText("Ficticio").assertDoesNotExist()
        compose.onNodeWithText("Incidencias").performClick()
        show("Derivación externa")
        runBlocking {
            expectDenied { db.document("patients/patient001").get(Source.SERVER).await() }
            expectDenied { db.document("incidents/EXCHANGE_hx-2").get(Source.SERVER).await() }
        }
        logout()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun nurseJourney() = withLocalFirebase { auth, db ->
        var scale by mutableFloatStateOf(1f)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(scale)) {
                AppTheme { AppNavigation() }
            }
        }
        val args = InstrumentationRegistry.getArguments()
        fun login(key: String) {
            waitFor("Iniciar sesión")
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(checkNotNull(args.getString(key)))
            fields[1].performTextReplacement(checkNotNull(args.getString("password")))
            click("Entrar")
        }
        fun logout() {
            compose.onNodeWithContentDescription("Cerrar sesión").performClick()
            waitFor("Iniciar sesión")
            check(auth.currentUser == null)
            compose.onNodeWithText("Ficha del paciente").assertDoesNotExist()
            compose.onNodeWithText("Mis pacientes").assertDoesNotExist()
        }
        fun back() = compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        val first = "Álvarez Gil, Álvaro"
        val second = "Molina Pérez, Carmen"
        val third = "Vega Ríos, Lucía"
        login("teamEmail")
        waitFor("¡Hola, Marta!")
        compose.onNodeWithText("3").assertIsDisplayed()
        capture("panel")
        click("Mis pacientes")
        waitFor("3 pacientes")
        compose.onNodeWithText("Pacientes").performClick()
        val positions = listOf(first, second, third).map {
            compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        }
        check(positions == positions.sorted())
        compose.onNodeWithText("Sin activar, Cuenta").assertDoesNotExist()
        compose.onNodeWithText("Ficticio, Paciente").assertDoesNotExist()
        runBlocking {
            expectDenied { db.document("patients/patient001").get(Source.SERVER).await() }
        }
        capture("listado")
        val search = compose.onNode(hasSetTextAction())
        search.performTextReplacement("lucia")
        compose.onNodeWithText(third).assertExists()
        compose.onNodeWithText(first).assertDoesNotExist()
        search.performTextReplacement("ficticio")
        waitFor("No hay resultados")
        compose.onNodeWithContentDescription("Borrar búsqueda").performClick()
        waitFor("3 pacientes")
        search.performTextReplacement("MOLINA")
        search.performImeAction()
        compose.onNodeWithText(second).performClick()
        waitFor("Ficha del paciente")
        for (text in listOf("Carmen", "Molina Pérez", "DL-003")) {
            compose.onNodeWithText(text).assertIsDisplayed()
        }
        capture("ficha")
        back()
        waitFor("1 paciente")
        compose.onNodeWithContentDescription("Borrar búsqueda").performClick()
        back()
        waitFor("Panel de Enfermería")
        compose.onNodeWithText("Inicio").performClick()
        compose.onNodeWithText("Pacientes").performClick()
        waitFor("3 pacientes")

        // El servidor deja de estar disponible aun habiendo datos en la caché local.
        runBlocking { db.disableNetwork().await() }
        compose.onNodeWithContentDescription("Actualizar pacientes").performClick()
        waitFor("Reintentar")
        compose.onNodeWithText(first).assertDoesNotExist()
        runBlocking { db.enableNetwork().await() }
        compose.onNodeWithText("Reintentar").performClick()
        waitFor("3 pacientes")
        compose.onNodeWithText("Inicio").performClick()
        waitFor("Panel de Enfermería")

        compose.runOnIdle { scale = 2f }
        compose.onNodeWithContentDescription("Cerrar sesión")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        capture("panel-200")
        compose.onNodeWithText("Chat").performScrollTo().assertIsDisplayed()
        click("Mis pacientes")
        waitFor("3 pacientes")
        capture("listado-200")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(third))
        compose.onNodeWithText(third).assertHeightIsAtLeast(48.dp).performClick()
        waitFor("Ficha del paciente")
        capture("ficha-200")
        compose.onNodeWithText("DL-001").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("3 pacientes")
        compose.runOnIdle { scale = 1f }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(first))
        compose.onNodeWithText(first).performClick()
        waitFor("Ficha del paciente")
        logout()

        login("emptyEmail")
        waitFor("¡Hola, Sara!")
        compose.onNodeWithText("0").assertExists()
        compose.onNodeWithText("¡Hola, Marta!").assertDoesNotExist()
        click("Mis pacientes")
        waitFor("No tienes pacientes asignados.")
        compose.onNodeWithText(first).assertDoesNotExist()
        logout()
        login("inactiveEmail")
        waitFor("No se ha podido verificar")
        check(auth.currentUser == null)
        compose.onNodeWithText("Panel de Enfermería").assertDoesNotExist()
        login("doctorEmail")
        waitFor("Panel de Nefrología")
        compose.onNodeWithText("Mis pacientes").assertDoesNotExist()
        compose.onNodeWithText("Cerrar sesión").assertIsDisplayed().assertIsEnabled().performClick()
        login("email")
        waitFor("Panel de Paciente")
        compose.onNodeWithText("Mis pacientes").assertDoesNotExist()
        logout()
    }
}
