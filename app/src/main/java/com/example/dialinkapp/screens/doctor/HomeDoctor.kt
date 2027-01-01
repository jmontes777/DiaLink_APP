package com.example.dialinkapp.screens.doctor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.dialinkapp.R
import com.example.dialinkapp.screens.appointments.*
import com.example.dialinkapp.screens.nurse.*
import com.example.dialinkapp.ui.theme.Dimensions

private const val START = "DoctorStart"
private const val PATIENTS = "DoctorPatients"
private const val FILE = "DoctorPatientFile"
private const val RECORDS = "DoctorRecords"
private const val PRESCRIPTION = "DoctorPrescription"
private const val INCIDENTS = "DoctorIncidents"
private const val DETAIL = "DoctorIncidentDetail"
private const val ADMISSION = "PreAdmission"
private const val PENDING = "PendingPatients"

@Composable
internal fun HomeDoctor(uid: String, onSignOut: () -> Unit) {
    // El modelo pertenece a la entrada de navegación de este nefrólogo.
    val model = viewModel<DoctorViewModel>(key = uid) { DoctorViewModel(uid) }
    DisposableEffect(model) {
        model.loadPanel()
        onDispose { model.clearSession() }
    }
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route?.substringBefore('/') ?: START
    val panel by model.panel.observeAsState(NurseState.Loading)
    val incidents by model.incidents.observeAsState(IncidentState(loading = true))
    val report by model.report.observeAsState()
    val inRecord = route == RECORDS && report?.selected != null
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val back: () -> Unit = {
        when {
            inRecord -> model.backToRecords()
            (route == PRESCRIPTION || route in appointmentRoutes) && dispatcher != null -> dispatcher.onBackPressed()
            else -> nav.popBackStack()
        }
    }
    fun open(destination: String) {
        nav.navigate(destination) { launchSingleTop = true }
    }
    fun openPrescription(patientId: String) {
        open("$PRESCRIPTION/${android.net.Uri.encode(patientId)}")
    }
    fun tab(destination: String) {
        if (nav.currentDestination?.route == destination) return
        nav.popBackStack(START, false)
        if (destination != START) open(destination)
    }

    Scaffold(
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Dimensions.spacingSmall),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (route != START) {
                        IconButton(onClick = back, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                            Icon(painterResource(R.drawable.ic_arrow_back), "Volver")
                        }
                    }
                    Icon(painterResource(R.drawable.ic_water_drop), null, tint = MaterialTheme.colorScheme.primary)
                    Text("DiaLink", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    if (route == START) {
                        TextButton(onClick = onSignOut, modifier = Modifier.weight(1.4f).heightIn(min = Dimensions.minTouchTarget)) {
                            Text("Cerrar sesión")
                        }
                    } else {
                        IconButton(onClick = onSignOut, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                            Icon(painterResource(R.drawable.ic_logout), "Cerrar sesión")
                        }
                    }
                }
            }
        },
        bottomBar = { DoctorBottomBar(route, ::tab) }
    ) { padding ->
        NavHost(nav, START, Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            composable(START) {
                DoctorStart(panel, model::loadPanel, { tab(PATIENTS) }, { tab(INCIDENTS) },
                    { open(ADMISSION) }, { open(PENDING) })
            }
            composable(ADMISSION) {
                AdmissionScreen(uid, pending = false) { tab(START) }
            }
            composable(PENDING) {
                AdmissionScreen(uid, pending = true) { tab(START) }
            }
            composable(PATIENTS) {
                NursePatientList(panel, model::search, model::loadPanel) { id ->
                    open("$FILE/${android.net.Uri.encode(id)}")
                }
            }
            composable("$FILE/{patientId}") { file ->
                NursePatientDetail(panel, file.arguments?.getString("patientId"), model::loadPanel,
                    onPrescription = ::openPrescription, onAppointments = { nav.showAppointments(it) }) { id ->
                    model.openPatient(id)
                    open(RECORDS)
                }
            }
            appointmentScreens(nav, uid, createEditor = { AppointmentEditorViewModel(uid, it) }) { id, content ->
                val patient = (panel as? NurseState.Loaded)?.patients?.find { it.id == id }
                    ?: report?.incident?.patient?.takeIf { it.id == id }
                if (patient == null) Text("Esta ficha ya no está disponible.")
                else content(patient)
            }
            composable("$PRESCRIPTION/{patientId}") { file ->
                val id = file.arguments?.getString("patientId")
                val state = panel
                if (state !is NurseState.Loaded) {
                    PatientLoadStatus(state, model::loadPanel)
                } else {
                    val patient = state.patients.find { it.id == id }
                    if (patient == null) Text("Esta ficha ya no está disponible.")
                    else DoctorPrescription(uid, patient)
                }
            }
            composable(INCIDENTS) {
                LaunchedEffect(Unit) { model.loadIncidents() }
                IncidentList(incidents, model::loadIncidents) { id ->
                    model.openIncident(id)
                    open(DETAIL)
                }
            }
            composable(RECORDS) {
                BackHandler(enabled = report?.selected != null) { model.backToRecords() }
                PatientReport(report?.takeIf { it.incident == null }, model::selectRecord, model::retry)
            }
            composable(DETAIL) {
                val detail = report?.takeIf { it.incident != null }
                PatientReport(detail, model::selectRecord, model::retry,
                    onResolve = model::openResolution, onPrescription = ::openPrescription,
                    onSchedule = { nav.scheduleAppointment(it) })
                detail?.dialog?.let {
                    ResolutionDialog(it, checkNotNull(detail.incident), model::editResolution,
                        model::confirmResolution, model::dismissResolution)
                }
            }
        }
    }
}

@Composable
internal fun DoctorBottomBar(route: String, onTab: (String) -> Unit) {
    val selected = when (route) {
        FILE, RECORDS, PRESCRIPTION, ADMISSION, PENDING -> PATIENTS
        DETAIL -> INCIDENTS
        in appointmentRoutes -> PATIENTS
        else -> route
    }
    val items = listOf(START to "Inicio", PATIENTS to "Pacientes", INCIDENTS to "Incidencias")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 300.dp * LocalDensity.current.fontScale) 2 else 3
        NavigationBar {
            Column {
                items.chunked(columns).forEach { group ->
                    Row(Modifier.fillMaxWidth()) {
                        for ((destination, label) in group) {
                            NavigationBarItem(selected == destination, { onTab(destination) },
                                icon = {
                                    when (destination) {
                                        START -> Icon(Icons.Rounded.Home, null)
                                        PATIENTS -> Icon(painterResource(R.drawable.ic_person), null)
                                        else -> Icon(painterResource(R.drawable.ic_medical_services), null)
                                    }
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DoctorStart(
    state: NurseState,
    onRetry: () -> Unit,
    onPatients: () -> Unit,
    onIncidents: () -> Unit,
    onAdmission: () -> Unit,
    onPending: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.sectionSpacing)) {
        Text("Panel de Nefrología", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        if (state !is NurseState.Loaded) {
            PatientLoadStatus(state, onRetry)
            return@Column
        }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.fillMaxWidth().padding(Dimensions.cardPadding),
                verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                Text(state.name?.takeIf { it.isNotBlank() }?.let { "Hola, $it" } ?: "Equipo de Nefrología",
                    style = MaterialTheme.typography.titleLarge)
                Text(when (val count = state.patients.size) {
                    0 -> "No tienes pacientes asignados."
                    1 -> "Tienes 1 paciente asignado."
                    else -> "Tienes $count pacientes asignados."
                })
            }
        }
        val button = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
        Button(onClick = onPatients, modifier = button, shape = MaterialTheme.shapes.medium) {
            Text("Consultar pacientes")
        }
        OutlinedButton(onClick = onIncidents, modifier = button, shape = MaterialTheme.shapes.medium) {
            Text("Incidencias de enfermería")
        }
        OutlinedButton(onClick = onAdmission, modifier = button, shape = MaterialTheme.shapes.medium) {
            Text("Dar de alta a un paciente")
        }
        OutlinedButton(onClick = onPending, modifier = button, shape = MaterialTheme.shapes.medium) {
            Text("Pacientes pendientes de activación")
        }
    }
}
