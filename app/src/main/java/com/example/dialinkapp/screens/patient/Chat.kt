package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.navigation.NavHostController
import com.example.dialinkapp.R
import com.example.dialinkapp.data.ASSISTANT_NOTICE
import com.example.dialinkapp.data.AssistantCategory
import com.example.dialinkapp.data.AssistantQuestion
import com.example.dialinkapp.data.EMERGENCY_NOTICE
import com.example.dialinkapp.data.assistantQuestions
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors

// Recuperar la pantalla existente, incluso si se llegó a la pauta a través de la bandeja.
internal fun NavHostController.openAssistantDestination(route: String) {
    val existingRoute = if (route == "RecordLiquid") "RecordLiquid?dailyRecordId={dailyRecordId}" else route
    if (popBackStack(existingRoute, inclusive = false)) return
    navigate(route) {
        // Líquidos comunica el guardado a la entrada inmediatamente anterior, que debe ser Inicio.
        if (route == "RecordLiquid") popUpTo(PATIENT_HOME_ROUTE)
        launchSingleTop = true
    }
}

@Composable
fun ChatScreen(navController: NavHostController) {
    Scaffold(
        topBar = {
            PatientSubScreenTopBar("Asistente automático") { navController.popBackStack() }
        },
        bottomBar = { PatientBottomBar(navController, PATIENT_CHAT_ROUTE) }
    ) { padding ->
        AssistantContent(Modifier.padding(padding)) { route ->
            if (navController.currentDestination?.route == PATIENT_CHAT_ROUTE) {
                navController.openAssistantDestination(route)
            }
        }
    }
}

private val cloudyFluid = assistantQuestions.first { it.id == "cloudyFluid" }
private const val INTRO_ROWS = 4

@Composable
private fun AssistantContent(modifier: Modifier, onOpen: (String) -> Unit) {
    // Solo en memoria, también la posición de lectura. Se permiten preguntas repetidas.
    val selectedIds = remember { mutableStateListOf<String>() }
    val list = remember { LazyListState() }
    var category by remember { mutableStateOf<AssistantCategory?>(null) }
    var choosing by remember { mutableStateOf(true) }

    fun ask(question: AssistantQuestion) {
        selectedIds.add(question.id)
        category = null
        choosing = false
        // Tras la introducción, cada consulta añade la pregunta y después la respuesta.
        list.requestScrollToItem(INTRO_ROWS + selectedIds.lastIndex * 2 + 1)
    }

    fun showOptions(group: AssistantCategory?) {
        category = group
        choosing = true
        list.requestScrollToItem(INTRO_ROWS + selectedIds.size * 2)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item { InfoMessage(ASSISTANT_NOTICE) }
        item { EmergencyWarning() }
        item { AssistantButton(cloudyFluid.question) { ask(cloudyFluid) } }
        item { AssistantButton("Ver posibles incidencias") { onOpen(checkNotNull(cloudyFluid.destination)) } }
        // La posición distingue dos consultas con el mismo identificador.
        selectedIds.forEachIndexed { index, id ->
            val entry = assistantQuestions.first { it.id == id }
            item(key = "question-$index") { Message(entry.question, isQuestion = true) }
            item(key = "answer-$index") {
                Message(entry.answer, isQuestion = false, announce = index == selectedIds.lastIndex)
            }
        }
        if (choosing) {
            val group = category
            item {
                Text(
                    group?.title ?: "Elige una categoría",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() }
                )
            }
            if (group == null) {
                items(AssistantCategory.entries) { option ->
                    AssistantButton(option.title) { showOptions(option) }
                }
            } else {
                items(assistantQuestions.filter { it.category == group }) { option ->
                    AssistantButton(option.question) { ask(option) }
                }
                item { AssistantButton("Cambiar categoría") { showOptions(null) } }
            }
        } else {
            val last = assistantQuestions.first { it.id == selectedIds.last() }
            last.destination?.let { route ->
                item { AssistantButton(destinationLabel(route)) { onOpen(route) } }
            }
            item {
                Button(
                    onClick = { showOptions(null) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
                ) { Text("Otra consulta", style = MaterialTheme.typography.labelLarge) }
            }
        }
        if (selectedIds.isNotEmpty()) {
            item {
                AssistantButton("Reiniciar conversación") {
                    selectedIds.clear()
                    category = null
                    choosing = true
                    list.requestScrollToItem(0)
                }
            }
            item { AssistantButton("Volver a las advertencias") { list.requestScrollToItem(0) } }
        }
    }
}

@Composable
private fun EmergencyWarning() {
    Surface(
        color = StatusColors.alertContainer,
        contentColor = StatusColors.onAlertContainer,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(Modifier.padding(Dimensions.cardPadding)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
            ) {
                Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
                Text("Urgencias", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            }
            Text(EMERGENCY_NOTICE, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Message(text: String, isQuestion: Boolean, announce: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val indent = Dimensions.spacingMedium
    Surface(
        modifier = Modifier.fillMaxWidth().padding(
            start = if (isQuestion) indent else Dimensions.spacingExtraSmall,
            end = if (isQuestion) Dimensions.spacingExtraSmall else indent
        ).semantics(mergeDescendants = true) {
            if (announce) liveRegion = LiveRegionMode.Polite
        },
        shape = MaterialTheme.shapes.large,
        color = if (isQuestion) colors.primaryContainer else StatusColors.infoContainer,
        contentColor = if (isQuestion) colors.onPrimaryContainer else StatusColors.onInfoContainer
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Text(if (isQuestion) "Tu pregunta" else "Respuesta automática", style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun AssistantButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight),
        shape = MaterialTheme.shapes.medium
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}

private fun destinationLabel(route: String) = when (route) {
    PATIENT_GUIDE_ROUTE -> "Ver guías"
    "RecordVitalSigns" -> "Registrar constantes"
    "RecordLiquid" -> "Registrar líquido"
    PATIENT_HISTORY_ROUTE -> "Ver historial"
    "Prescription" -> "Ver prescripción"
    PATIENT_APPOINTMENTS_ROUTE -> "Ver mis citas"
    NOTIFICATIONS_ROUTE -> "Ver avisos"
    "$PATIENT_GUIDE_DETAIL_ROUTE/catheter-care" -> "Ver cuidados del catéter"
    "$PATIENT_GUIDE_DETAIL_ROUTE/incidents" -> "Abrir guía de incidencias"
    else -> error("Destino desconocido")
}
