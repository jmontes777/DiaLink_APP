package com.example.dialinkapp

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.example.dialinkapp.navigation.AppNavigation
import com.example.dialinkapp.repository.FirestoreRepo
import com.example.dialinkapp.ui.theme.AppTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Source
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Rule
import org.junit.Test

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

    @Test
    fun patientJourney() {
        val args = InstrumentationRegistry.getArguments()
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

            compose.onNodeWithText("Registrar constantes").performClick()
            waitFor("Registro de constantes")
            fields[0].performScrollTo().performTextInput("72,5")
            fields[1].performScrollTo().performTextInput("120")
            fields[2].performScrollTo().performTextInput("80")
            click("Bien")
            click("Guardar constantes")
            waitFor("Constantes guardadas.")
            val daily = runBlocking { repo.loadDailyRecords().single() }
            waitFor("Hora de inicio")
            for (label in listOf("inicio", "fin")) {
                click("Hora de $label · Seleccionar hora")
                compose.onNodeWithText("Aceptar").performClick()
            }
            click("Toma")
            compose.onNodeWithText("Toma 1").performClick()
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
            click("Registrar líquido")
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
        } finally {
            auth.signOut()
            runBlocking { db.terminate().await() }
            app.delete()
        }
    }
}
