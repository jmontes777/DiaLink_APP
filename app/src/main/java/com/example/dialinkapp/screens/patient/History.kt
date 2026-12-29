package com.example.dialinkapp.screens.patient

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.dialinkapp.R
import com.example.dialinkapp.data.DailyRecord
import com.example.dialinkapp.data.Exchange
import com.example.dialinkapp.data.NurseReview
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Ruta del detalle: solo se pasa el identificador del registro, nunca el objeto completo.
const val PATIENT_HISTORY_DETAIL_ROUTE = "HistoryDetail"

fun historyDetailRoute(dailyRecordId: String) = "$PATIENT_HISTORY_DETAIL_ROUTE/${Uri.encode(dailyRecordId)}"

// Fechas siempre en hora de Madrid, como en los formularios del paciente.
internal fun historyDateTime(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy · HH:mm", Locale.forLanguageTag("es-ES"))
        .apply { timeZone = TimeZone.getTimeZone("Europe/Madrid") }
        .format(Date(millis))

// Coma decimal española sin ceros sobrantes.
internal fun historyDecimal(value: Double): String =
    if (value.isFinite()) value.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')
    else "Sin dato"

internal fun orificeLabel(value: String) = when (value) {
    "GOOD" -> "Bien"
    "MEDIUM" -> "Regular"
    "BAD" -> "Mal"
    else -> "Sin dato reconocido"
}

internal fun appearanceLabel(value: String) = when (value) {
    "CLEAR" -> "Claro"
    "CLOUDY" -> "Turbio"
    "HEMATIC" -> "Hemático"
    else -> "Sin dato reconocido"
}

// ---------- Listado ----------

@Composable
fun HistoryScreen(navController: NavHostController, viewModel: HistoryViewModel = viewModel()) {
    val state by viewModel.history.observeAsState(HistoryState.Loading)
    val period by viewModel.period.observeAsState(EvolutionPeriod.MONTH)
    // Pestaña elegida: 0 = registros, 1 = evolución. Se conserva al volver del detalle.
    var tab by rememberSaveable { mutableIntStateOf(0) }

    // Se vuelve a consultar al entrar y al regresar del detalle para ver tomas y revisiones nuevas.
    LaunchedEffect(Unit) { viewModel.loadHistory() }

    Scaffold(
        topBar = {
            PatientSubScreenTopBar(title = "Mi historial", onBack = { navController.popBackStack() })
        },
        bottomBar = {
            PatientBottomBar(navController = navController, currentRoute = PATIENT_HISTORY_ROUTE)
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(modifier = Modifier.padding(paddingValues)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                HistoryTab("Registros", R.drawable.ic_edit_note, selected = tab == 0, onClick = { tab = 0 })
                HistoryTab("Evolución", R.drawable.ic_monitoring, selected = tab == 1, onClick = { tab = 1 })
            }
            if (tab == 0) {
                HistoryContent(
                    state = state,
                    onRefresh = viewModel::loadHistory,
                    onOpen = { id -> navController.navigate(historyDetailRoute(id)) { launchSingleTop = true } }
                )
            } else {
                EvolutionContent(
                    state = state,
                    period = period,
                    onSelectPeriod = viewModel::selectPeriod,
                    onRetry = viewModel::loadHistory
                )
            }
        }
    }
}

// Pestaña con icono decorativo y texto visible (objetivo táctil de 48 dp del propio Tab).
@Composable
private fun HistoryTab(label: String, icon: Int, selected: Boolean, onClick: () -> Unit) {
    Tab(
        selected = selected,
        onClick = onClick,
        text = { Text(label, style = MaterialTheme.typography.labelLarge) },
        icon = { Icon(painterResource(icon), contentDescription = null) },
        modifier = Modifier.heightIn(min = Dimensions.minTouchTarget)
    )
}

@Composable
fun HistoryContent(
    state: HistoryState,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item {
            Text(
                text = "Tus registros de constantes, del más reciente al más antiguo.",
                style = MaterialTheme.typography.bodyLarge
            )
        }
        if (state != HistoryState.Error) item {
            OutlinedButton(
                onClick = onRefresh,
                enabled = state != HistoryState.Loading,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
            ) { Text("Actualizar historial", style = MaterialTheme.typography.labelLarge) }
        }
        when (state) {
            HistoryState.Loading -> item { LoadingMessage("Cargando tu historial…") }
            HistoryState.Error -> item {
                ErrorMessage("No se ha podido cargar tu historial. Comprueba tu conexión.", onRefresh)
            }
            is HistoryState.Loaded -> {
                if (state.records.isEmpty()) {
                    item {
                        InfoMessage("Todavía no tienes registros. Aparecerán aquí cuando guardes tus constantes.")
                    }
                } else {
                    items(state.records, key = { it.id }) { record ->
                        HistoryRecordCard(record = record, onClick = { onOpen(record.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRecordCard(record: DailyRecord, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.minTouchTarget),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = Dimensions.cardElevation)
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Text(historyDateTime(record.recordedAtMillis), style = MaterialTheme.typography.titleLarge)
            ReviewBadge(record.status)
            RecordValues(record)
            Text(
                text = "Ver detalle y tomas",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

// ---------- Detalle ----------

@Composable
fun HistoryDetailScreen(
    navController: NavHostController,
    dailyRecordId: String?,
    viewModel: HistoryViewModel = viewModel()
) {
    val state by viewModel.detail.observeAsState(HistoryDetailState.Loading)

    LaunchedEffect(dailyRecordId) { viewModel.loadDetail(dailyRecordId) }

    Scaffold(
        topBar = {
            PatientSubScreenTopBar(title = "Detalle del registro", onBack = { navController.popBackStack() })
        },
        bottomBar = {
            // El detalle pertenece a la sección Historial de la barra inferior.
            PatientBottomBar(navController = navController, currentRoute = PATIENT_HISTORY_ROUTE)
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        HistoryDetailContent(
            state = state,
            onRetry = { viewModel.loadDetail(dailyRecordId) },
            modifier = Modifier.padding(paddingValues)
        )
    }
}

@Composable
fun HistoryDetailContent(state: HistoryDetailState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        when (state) {
            HistoryDetailState.Loading -> item { LoadingMessage("Cargando el registro…") }
            HistoryDetailState.Error -> item {
                ErrorMessage("No se ha podido cargar el registro. Comprueba tu conexión.", onRetry)
            }
            HistoryDetailState.NotFound -> item {
                InfoMessage("No se ha encontrado este registro en tu historial.")
            }
            is HistoryDetailState.Loaded -> {
                item { RecordDetailCard(state.record) }
                item {
                    Text(
                        text = "Tomas de líquido",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                if (state.exchanges.isEmpty()) {
                    item { InfoMessage("No hay tomas registradas para este día.") }
                } else {
                    items(state.exchanges, key = { it.id }) { exchange -> ExchangeDetailCard(exchange) }
                }
                item {
                    // Aclaración obligatoria: la revisión es administrativa, no un diagnóstico.
                    InfoMessage(
                        "«Revisado por enfermería» indica que el registro se ha revisado. " +
                            "No significa que los valores sean normales. Ante cualquier duda, " +
                            "consulta con tu equipo sanitario."
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordDetailCard(record: DailyRecord) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Text(
                text = historyDateTime(record.recordedAtMillis),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            ReviewBadge(record.status)
            RecordValues(record)
            Text("Tus observaciones", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(record.notes?.takeIf { it.isNotBlank() } ?: "Sin observaciones.")
            NurseReviewDetails(record.review)
        }
    }
}

@Composable
private fun ExchangeDetailCard(exchange: Exchange) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Text(
                text = "Toma ${exchange.exchangeNumber}",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            ReviewBadge(exchange.status)
            Text("Inicio: ${historyDateTime(exchange.startedAtMillis)}", style = MaterialTheme.typography.bodyLarge)
            Text("Fin: ${historyDateTime(exchange.endedAtMillis)}", style = MaterialTheme.typography.bodyLarge)
            Text("Volumen drenado: ${historyDecimal(exchange.drainedVolumeMl)} ml", style = MaterialTheme.typography.bodyLarge)
            Text("Aspecto: ${appearanceLabel(exchange.appearance)}", style = MaterialTheme.typography.bodyLarge)
            NurseReviewDetails(exchange.review)
        }
    }
}

// ---------- Piezas comunes ----------

@Composable
private fun RecordValues(record: DailyRecord) {
    Text("Peso: ${historyDecimal(record.weightKg)} kg", style = MaterialTheme.typography.bodyLarge)
    Text("Tensión arterial: ${record.systolic}/${record.diastolic} mmHg", style = MaterialTheme.typography.bodyLarge)
    Text("Estado del orificio: ${orificeLabel(record.orificeStatus)}", style = MaterialTheme.typography.bodyLarge)
}

// Solo fecha y observaciones de la revisión; nunca el UID del revisor.
@Composable
private fun NurseReviewDetails(review: NurseReview?) {
    if (review == null) return
    HorizontalDivider()
    Text("Revisión de enfermería", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Text("Fecha: ${historyDateTime(review.reviewedAtMillis)}", style = MaterialTheme.typography.bodyLarge)
    Text(review.nurseNotes.ifBlank { "Sin observaciones de enfermería." }, style = MaterialTheme.typography.bodyLarge)
}

// Estado con icono y texto, no solo color. Un estado desconocido no se presenta como revisado.
@Composable
private fun ReviewBadge(status: String) {
    val reviewed = status == "VALIDATED"
    val label = when (status) {
        "VALIDATED" -> "Revisado por enfermería"
        "PENDING" -> "Pendiente de revisión"
        else -> "Estado de revisión desconocido"
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (reviewed) StatusColors.successContainer else StatusColors.pendingContainer,
        contentColor = if (reviewed) StatusColors.onSuccessContainer else StatusColors.onPendingContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dimensions.spacingSmall, vertical = Dimensions.spacingExtraSmall),
            horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(if (reviewed) R.drawable.ic_check_circle else R.drawable.ic_edit_note),
                contentDescription = null,
                modifier = Modifier.size(Dimensions.iconMedium)
            )
            Text(label, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
internal fun LoadingMessage(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(modifier = Modifier.size(Dimensions.iconLarge))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun ErrorMessage(text: String, onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = StatusColors.alertContainer,
        contentColor = StatusColors.onAlertContainer
    ) {
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = Dimensions.spacingSmall))
            }
            Button(
                onClick = onRetry,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = Dimensions.buttonHeight)
            ) { Text("Reintentar", style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
internal fun InfoMessage(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = StatusColors.infoContainer,
        contentColor = StatusColors.onInfoContainer
    ) {
        Row(modifier = Modifier.padding(Dimensions.cardPadding), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_chat_info), contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = Dimensions.spacingSmall))
        }
    }
}

// ---------- Vistas previas con datos ficticios aislados ----------

private val previewRecord = DailyRecord(
    id = "preview", patientId = "DL-000", patientUid = "ficticio", createdAtMillis = 0L,
    recordedAtMillis = 1_797_750_000_000L, weightKg = 70.5, systolic = 120, diastolic = 80,
    orificeStatus = "GOOD", status = "VALIDATED", notes = "Dato ficticio",
    review = NurseReview("ficticio", 1_797_760_000_000L, "")
)

@Preview(name = "Historial", showBackground = true, widthDp = 360, heightDp = 760)
@Preview(name = "Historial - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun HistoryPreview() {
    AppTheme {
        HistoryContent(
            state = HistoryState.Loaded(listOf(previewRecord, previewRecord.copy(id = "p2", status = "PENDING", review = null))),
            onRefresh = {}, onOpen = {}
        )
    }
}

@Preview(name = "Detalle del historial", showBackground = true, widthDp = 360, heightDp = 900)
@Composable
private fun HistoryDetailPreview() {
    AppTheme {
        HistoryDetailContent(
            state = HistoryDetailState.Loaded(
                previewRecord,
                listOf(
                    Exchange("e1", "DL-000", "ficticio", "preview", 0L, 1_797_750_600_000L,
                        1_797_752_400_000L, 1, 2000.0, "CLEAR")
                )
            ),
            onRetry = {}
        )
    }
}
