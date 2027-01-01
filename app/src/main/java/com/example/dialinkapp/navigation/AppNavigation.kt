package com.example.dialinkapp.navigation

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.livedata.observeAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.dialinkapp.screens.patient.Bell
import com.example.dialinkapp.screens.patient.NOTIFICATIONS_ROUTE
import com.example.dialinkapp.screens.patient.NotificationsScreen
import com.example.dialinkapp.screens.patient.NotificationsViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.NavType
import com.example.dialinkapp.AuthState
import com.example.dialinkapp.AuthViewModel
import com.example.dialinkapp.UserRole
import com.example.dialinkapp.screens.appointments.AppointmentsState
import com.example.dialinkapp.screens.appointments.AppointmentsViewModel
import com.example.dialinkapp.screens.appointments.appointmentScreens
import com.example.dialinkapp.screens.appointments.showAppointments
import com.example.dialinkapp.screens.authentication.LoginPage
import com.example.dialinkapp.screens.authentication.SignUpPage
import com.example.dialinkapp.screens.authentication.VerificationPage
import com.example.dialinkapp.screens.doctor.HomeDoctor
import com.example.dialinkapp.screens.nurse.HomeNurse
import com.example.dialinkapp.screens.nurse.IncidentState
import com.example.dialinkapp.screens.nurse.NurseIncidents
import com.example.dialinkapp.screens.nurse.NursePatientDetail
import com.example.dialinkapp.screens.nurse.NursePatientList
import com.example.dialinkapp.screens.nurse.NurseRecords
import com.example.dialinkapp.screens.nurse.NurseScaffold
import com.example.dialinkapp.screens.nurse.NurseState
import com.example.dialinkapp.screens.nurse.NurseViewModel
import com.example.dialinkapp.screens.nurse.ReferralDialog
import com.example.dialinkapp.screens.patient.ChatScreen
import com.example.dialinkapp.screens.patient.openAssistantDestination
import com.example.dialinkapp.screens.patient.GuideDetailScreen
import com.example.dialinkapp.screens.patient.GuideScreen
import com.example.dialinkapp.screens.patient.HistoryDetailScreen
import com.example.dialinkapp.screens.patient.HistoryScreen
import com.example.dialinkapp.screens.patient.HomePatient
import com.example.dialinkapp.screens.patient.PATIENT_GUIDE_DETAIL_ROUTE
import com.example.dialinkapp.screens.patient.PATIENT_HISTORY_DETAIL_ROUTE
import com.example.dialinkapp.screens.patient.PATIENT_HOME_ROUTE
import com.example.dialinkapp.screens.patient.patientAppointmentScreens
import com.example.dialinkapp.screens.patient.patientReader
import com.example.dialinkapp.screens.patient.PrescriptionScreen
import com.example.dialinkapp.screens.patient.CurrentPrescription
import com.example.dialinkapp.screens.patient.CurrentPrescriptionState
import com.example.dialinkapp.screens.patient.currentPrescriptionModel
import com.example.dialinkapp.screens.patient.PATIENT_CHAT_ROUTE
import com.example.dialinkapp.screens.nurse.PatientLoadStatus
import com.example.dialinkapp.screens.patient.RecordLiquidScreen
import com.example.dialinkapp.screens.patient.RecordVitalSignsScreen

private const val LOGIN = "Login"
private const val PROFESSIONAL_SIGN_UP = "ProfessionalSignUp"
private const val ACTIVATION = "SignUpPage"
private const val HOME_NURSE = "HomeNurse"
private const val NURSE_PATIENTS = "NursePatients"
private const val NURSE_REVIEW = "NurseReview"
private const val NURSE_INCIDENTS = "NurseIncidents"
private const val NURSE_PRESCRIPTION = "NursePrescription"
private const val NURSE_DETAIL = "NursePatientDetail"
private const val NURSE_RECORDS = "NurseRecords"
private const val HOME_DOCTOR = "HomeDoctor"

@Composable
fun AppNavigation(authViewModel: AuthViewModel = viewModel()) {
    val state = authViewModel.authState.observeAsState(AuthState.Loading)
    val pending = state.value as? AuthState.PendingVerification
    if (pending != null) {
        // Mientras no haya perfil, ni siquiera se construye el grafo de paneles.
        key(pending.uid) {
            VerificationPage(pending, authViewModel::sendVerification,
                authViewModel::checkVerification, authViewModel::signOut)
        }
        return
    }
    val session = state.value as? AuthState.Authenticated
    val role = session?.role
    val startDestination = when (role) {
        null -> LOGIN
        UserRole.PATIENT -> PATIENT_HOME_ROUTE
        UserRole.NURSE -> HOME_NURSE
        UserRole.NEPHROLOGIST -> HOME_DOCTOR
    }

    // Al cambiar de sesión o rol se crea otro controlador y se descarta la pila anterior.
    key(session?.uid, role) {
        val navController = rememberNavController()
        val notifications = if (role == UserRole.PATIENT) {
            val model = viewModel<NotificationsViewModel>(key = "notifications/${session.uid}") {
                NotificationsViewModel(session.uid)
            }
            LifecycleStartEffect(model) {
                model.start()
                onStopOrDispose { model.stop() }
            }
            model
        } else null
        // Las pantallas de enfermería comparten el listado de la sesión.
        val nurseModel = if (role == UserRole.NURSE) {
            val model = viewModel<NurseViewModel>()
            DisposableEffect(session.uid) {
                model.loadPatients(session.uid)
                onDispose { model.clearSession() }
            }
            model
        } else null

        NavHost(navController = navController, startDestination = startDestination) {
            when (role) {
                null -> {
                    composable(LOGIN) {
                        LoginPage(
                            authState = state.value,
                            onLogin = authViewModel::login,
                            onActivateAccount = {
                                navController.navigate(ACTIVATION) { launchSingleTop = true }
                            },
                            onRegisterProfessional = {
                                navController.navigate(PROFESSIONAL_SIGN_UP) { launchSingleTop = true }
                            }
                        )
                    }
                    composable(PROFESSIONAL_SIGN_UP) {
                        SignUpPage(onBack = { navController.popBackStack() }, professional = true)
                    }
                    composable(ACTIVATION) {
                        SignUpPage(onBack = { navController.popBackStack() })
                    }
                }
                UserRole.PATIENT -> {
                    val notices = checkNotNull(notifications)
                    composable(PATIENT_HOME_ROUTE) { entry ->
                        val reader = viewModel<AppointmentsViewModel>(key = "next/${session.uid}") {
                            patientReader(session.uid)
                        }
                        LifecycleResumeEffect(reader) {
                            reader.loadNext()
                            onPauseOrDispose { reader.clear() }
                        }
                        HomePatient(navController, authViewModel::signOut, entry.savedStateHandle,
                            notices.bell.observeAsState(Bell.LOADING).value,
                            reader.state.observeAsState(AppointmentsState()).value, reader::loadNext)
                    }
                    composable(NOTIFICATIONS_ROUTE) { entry ->
                        LifecycleResumeEffect(notices) {
                            notices.showInbox()
                            onPauseOrDispose { notices.hideInbox() }
                        }
                        NotificationsScreen(notices, onBack = { navController.popBackStack() },
                            onAppointment = { route ->
                                if (navController.currentBackStackEntry == entry) {
                                    navController.navigate(route) { launchSingleTop = true }
                                }
                            }) {
                            if (navController.currentBackStackEntry == entry && notices.select(it)) {
                                navController.navigate("Prescription") { launchSingleTop = true }
                            }
                        }
                    }
                    patientAppointmentScreens(navController, session.uid, notices)
                    composable("RecordVitalSigns") { RecordVitalSignsScreen(navController) }
                    composable(
                        "RecordLiquid?dailyRecordId={dailyRecordId}",
                        arguments = listOf(navArgument("dailyRecordId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        })
                    ) { entry ->
                        val model = currentPrescriptionModel(session.uid)
                        RecordLiquidScreen(
                            navController, entry.arguments?.getString("dailyRecordId"),
                            prescriptionState = model.state.observeAsState(CurrentPrescriptionState.Loading).value,
                            onReloadPrescription = model::load
                        )
                    }
                    composable("Prescription") { entry ->
                        val fromInbox = remember(entry) {
                            navController.previousBackStackEntry?.destination?.route == NOTIFICATIONS_ROUTE
                        }
                        PrescriptionScreen(onBack = { navController.popBackStack() }) { modifier ->
                            CurrentPrescription(session.uid, modifier, notifications = notices.takeIf { fromInbox }) {
                                if (navController.currentBackStackEntry == entry) {
                                    navController.openAssistantDestination(PATIENT_CHAT_ROUTE)
                                }
                            }
                        }
                    }
                    composable("History") { HistoryScreen(navController) }
                    // Detalle del historial: recibe solo el identificador del registro (M-01)
                    composable(
                        "$PATIENT_HISTORY_DETAIL_ROUTE/{dailyRecordId}",
                        arguments = listOf(navArgument("dailyRecordId") { type = NavType.StringType })
                    ) { entry ->
                        HistoryDetailScreen(navController, entry.arguments?.getString("dailyRecordId"))
                    }
                    composable("Guide") { GuideScreen(navController) }
                    // Detalle de una guía: recibe solo su identificador (M-03)
                    composable(
                        "$PATIENT_GUIDE_DETAIL_ROUTE/{guideId}",
                        arguments = listOf(navArgument("guideId") { type = NavType.StringType })
                    ) { entry ->
                        GuideDetailScreen(navController, entry.arguments?.getString("guideId"))
                    }
                    composable(PATIENT_CHAT_ROUTE) { ChatScreen(navController) }
                }
                UserRole.NURSE -> {
                    val model = checkNotNull(nurseModel)
                    val reload = { model.loadPatients(session.uid) }
                    val openList = {
                        navController.navigate(NURSE_PATIENTS) {
                            popUpTo(HOME_NURSE)
                            launchSingleTop = true
                        }
                    }
                    composable(HOME_NURSE) {
                        NurseScaffold(onSignOut = authViewModel::signOut, onPatients = openList) {
                            HomeNurse(
                                model.state.observeAsState(NurseState.Loading).value, openList, reload,
                                onIncidents = { navController.navigate(NURSE_INCIDENTS) { launchSingleTop = true } }
                            ) {
                                model.search("")
                                navController.navigate(NURSE_REVIEW) { launchSingleTop = true }
                            }
                        }
                    }
                    composable(NURSE_INCIDENTS) {
                        DisposableEffect(session.uid) {
                            model.loadIncidents()
                            onDispose { model.clearIncidents() }
                        }
                        NurseScaffold(
                            onSignOut = authViewModel::signOut,
                            onBack = { navController.popBackStack() },
                            onHome = { navController.popBackStack(HOME_NURSE, false) },
                            onPatients = openList
                        ) {
                            NurseIncidents(
                                model.incidents.observeAsState(IncidentState(loading = true)).value,
                                model::loadIncidents
                            )
                        }
                    }
                    for (route in listOf(NURSE_PATIENTS, NURSE_REVIEW)) {
                        composable(route) {
                            val review = route == NURSE_REVIEW
                            NurseScaffold(
                                onSignOut = authViewModel::signOut,
                                onBack = { navController.popBackStack() },
                                onHome = { navController.popBackStack(HOME_NURSE, false) },
                                onPatients = if (review) openList else null
                            ) {
                                NursePatientList(
                                    state = model.state.observeAsState(NurseState.Loading).value,
                                    onSearch = model::search,
                                    onReload = reload,
                                    reviewMode = review,
                                    onPatient = { id ->
                                        val destination = if (review) "$NURSE_RECORDS/${Uri.encode(id)}?pending=true"
                                            else "$NURSE_DETAIL/${Uri.encode(id)}"
                                        navController.navigate(destination) { launchSingleTop = true }
                                    }
                                )
                            }
                        }
                    }
                    composable(
                        "$NURSE_DETAIL/{patientId}",
                        arguments = listOf(navArgument("patientId") { type = NavType.StringType })
                    ) { entry ->
                        NurseScaffold(
                            onSignOut = authViewModel::signOut,
                            onBack = { navController.popBackStack() },
                            onHome = { navController.popBackStack(HOME_NURSE, false) },
                            onPatients = { navController.popBackStack(NURSE_PATIENTS, false) }
                        ) {
                            NursePatientDetail(
                                state = model.state.observeAsState(NurseState.Loading).value,
                                patientId = entry.arguments?.getString("patientId"),
                                onRetry = reload,
                                onAppointments = { navController.showAppointments(it) },
                                onPrescription = { id ->
                                    navController.navigate("$NURSE_PRESCRIPTION/${Uri.encode(id)}") {
                                        launchSingleTop = true
                                    }
                                },
                                onRecords = { id ->
                                    navController.navigate("$NURSE_RECORDS/${Uri.encode(id)}") {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }
                    }
                    appointmentScreens(navController, session.uid) { id, content ->
                        val panel = model.state.observeAsState(NurseState.Loading).value
                        NurseScaffold(
                            onSignOut = authViewModel::signOut,
                            onBack = { navController.popBackStack() },
                            onHome = { navController.popBackStack(HOME_NURSE, false) },
                            onPatients = { navController.popBackStack(NURSE_PATIENTS, false) }
                        ) {
                            val patient = (panel as? NurseState.Loaded)?.patients?.find { it.id == id }
                            if (patient != null) content(patient)
                            else PatientLoadStatus(if (panel is NurseState.Loaded) NurseState.Error else panel, reload)
                        }
                    }
                    composable(
                        "$NURSE_PRESCRIPTION/{patientId}",
                        arguments = listOf(navArgument("patientId") { type = NavType.StringType })
                    ) { entry ->
                        val id = entry.arguments?.getString("patientId")
                        val panel = model.state.observeAsState(NurseState.Loading).value
                        NurseScaffold(
                            onSignOut = authViewModel::signOut,
                            onBack = { navController.popBackStack() },
                            onHome = { navController.popBackStack(HOME_NURSE, false) },
                            onPatients = { navController.popBackStack(NURSE_PATIENTS, false) }
                        ) {
                            val patient = (panel as? NurseState.Loaded)?.patients?.find { it.id == id }
                            if (patient != null) CurrentPrescription(session.uid, patient = patient)
                            else PatientLoadStatus(if (panel is NurseState.Loaded) NurseState.Error else panel, reload)
                        }
                    }
                    composable(
                        "$NURSE_RECORDS/{patientId}?pending={pending}",
                        arguments = listOf(
                            navArgument("patientId") { type = NavType.StringType },
                            navArgument("pending") {
                                type = NavType.BoolType
                                defaultValue = false
                            }
                        )
                    ) { entry ->
                        val id = entry.arguments?.getString("patientId")
                        val pending = entry.arguments?.getBoolean("pending") == true
                        val panel = model.state.observeAsState(NurseState.Loading).value
                        val clinical = model.clinical.observeAsState().value?.takeIf { it.patient.id == id }
                        DisposableEffect(id, panel, pending) {
                            model.loadRecords(id, pending)
                            onDispose { model.clearRecords() }
                        }
                        val showingDetail = clinical?.selected != null
                        BackHandler(enabled = showingDetail) { model.backToRecords() }
                        clinical?.referral?.let { referral ->
                            ReferralDialog(
                                referral, clinical.patient, model::editReason,
                                model::confirmReferral, model::dismissReferral
                            )
                        }
                        NurseScaffold(
                            onSignOut = authViewModel::signOut,
                            onBack = {
                                if (showingDetail) model.backToRecords() else navController.popBackStack()
                            },
                            onHome = { navController.popBackStack(HOME_NURSE, false) },
                            onPatients = {
                                if (pending) openList() else navController.popBackStack(NURSE_PATIENTS, false)
                            }
                        ) {
                            NurseRecords(
                                panel, clinical, model::selectRecord,
                                onRefer = model::openReferral,
                                onReview = model::openReview,
                                onNotes = model::editNotes,
                                onConfirm = model::confirmReview,
                                onDismiss = model::dismissReview,
                                onRetry = {
                                    when {
                                        panel == NurseState.Error -> reload()
                                        clinical?.selected != null -> model.selectRecord(clinical.selected.id)
                                        else -> model.loadRecords(id, pending)
                                    }
                                }
                            )
                        }
                    }
                }
                UserRole.NEPHROLOGIST -> composable(HOME_DOCTOR) {
                    HomeDoctor(session.uid, authViewModel::signOut)
                }
            }
        }
    }
}
