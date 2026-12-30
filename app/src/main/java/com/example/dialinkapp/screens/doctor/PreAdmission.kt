package com.example.dialinkapp.screens.doctor

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dialinkapp.R
import com.example.dialinkapp.data.*
import com.example.dialinkapp.screens.patient.*
import com.example.dialinkapp.ui.theme.Dimensions

private val actionSize = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
private val spacing = Arrangement.spacedBy(Dimensions.spacingMedium)

@Composable
internal fun AdmissionScreen(uid: String, pending: Boolean, finish: () -> Unit) {
    val model = viewModel<PreAdmissionViewModel>(key = uid) { PreAdmissionViewModel(uid, pending) }
    val state by model.state.observeAsState(AdmissionState())
    val receipt = state.receipt
    when {
        receipt != null || state.alreadySaved -> CodeScreen(receipt, finish)
        pending -> PendingList(state, model::refresh, model::confirm)
        else -> AdmissionFields(state, model::edit, model::refresh) { model.confirm(null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdmissionFields(
    state: AdmissionState, edit: (AdmissionForm) -> Unit, refresh: () -> Unit, confirm: () -> Unit
) {
    val form = state.form
    var showDate by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    var validate by remember { mutableStateOf(false) }
    val errors = if (validate) form.errors() else emptyMap()
    val enabled = !state.loading
    val day = form.birth?.let { admissionDate(it, "dd/MM/yyyy") }
    fun label(nurse: NurseOption) = if (state.nurses.count { it.name == nurse.name } > 1)
        "${nurse.name} · ${nurse.id}" else nurse.name

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimensions.screenPadding),
        verticalArrangement = spacing) {
        FormSectionTitle("Prealta hospitalaria")
        Text("Serás el nefrólogo responsable. Todos los campos son obligatorios.")
        FormTextField(form.name, { edit(form.copy(name = it)) }, "Nombre", errors["name"], enabled = enabled)
        FormTextField(form.surname, { edit(form.copy(surname = it)) }, "Apellidos", errors["surname"], enabled = enabled)
        FormTextField(form.document, { edit(form.copy(document = it)) }, "DNI/NIE", errors["document"], enabled = enabled)
        OutlinedButton({ showDate = true }, actionSize, enabled = enabled, shape = MaterialTheme.shapes.medium) {
            Icon(painterResource(R.drawable.ic_calendar_month), null)
            Spacer(Modifier.width(Dimensions.spacingSmall))
            Text(day?.let { "Fecha de nacimiento · $it" } ?: "Fecha de nacimiento")
        }
        errors["birth"]?.let { FormErrorText(it) }
        FormTextField(form.email, { edit(form.copy(email = it)) }, "Correo electrónico", errors["email"],
            keyboardType = KeyboardType.Email, enabled = enabled)
        FormTextField(form.phone, { edit(form.copy(phone = it)) }, "Teléfono", errors["phone"],
            keyboardType = KeyboardType.Phone, enabled = enabled)
        FormDropdownField("Enfermero asignado", state.nurses, form.nurse, ::label,
            { edit(form.copy(nurse = it)) }, errors["nurse"], enabled && state.nurses.isNotEmpty())
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (state.nurses.isEmpty() && state.error == null) Text("No hay enfermeros disponibles.")
        state.error?.let { FormErrorText(it) }
        TextButton(refresh, actionSize, enabled = enabled) { Text("Actualizar enfermería") }
        if (errors.isNotEmpty()) FormErrorText("Corrige los campos indicados antes de continuar.")
        Button({
            validate = true
            review = form.errors().isEmpty()
        }, actionSize, enabled = enabled && state.nurses.isNotEmpty(), shape = MaterialTheme.shapes.medium) {
            Text("Revisar prealta")
        }
    }
    if (showDate) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = form.birth)
        DatePickerDialog(onDismissRequest = { showDate = false }, confirmButton = {
            TextButton({
                edit(form.copy(birth = picker.selectedDateMillis))
                showDate = false
            }, enabled = picker.selectedDateMillis != null) { Text("Aceptar") }
        }, dismissButton = { TextButton({ showDate = false }) { Text("Cancelar") } }) {
            DatePicker(picker)
        }
    }
    if (review) {
        AlertDialog(onDismissRequest = { review = false }, title = { Text("Confirmar prealta") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = spacing) {
                    Text("${form.name} ${form.surname}")
                    Text("${form.document} · $day")
                    Text(form.email.trim())
                    Text(form.phone)
                    Text("Enfermería · " + label(checkNotNull(form.nurse)))
                    Text("Comprueba que el correo está autorizado para recibir el código.")
                }
            },
            confirmButton = { TextButton({ review = false; confirm() }) { Text("Guardar prealta") } },
            dismissButton = { TextButton({ review = false }) { Text("Editar") } })
    }
}

@Composable
internal fun PendingList(state: AdmissionState, refresh: () -> Unit, confirm: (PendingPatient) -> Unit) {
    var selected by remember { mutableStateOf<PendingPatient?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(state.error, state.loading) {
        if (state.error != null || state.loading) list.scrollToItem(0)
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = spacing) {
        item {
            FormSectionTitle("Pacientes pendientes de activación")
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { FormErrorText(it) }
            TextButton(refresh, actionSize, enabled = !state.loading) { Text("Actualizar listado") }
            if (!state.loading && state.error == null && state.patients.isEmpty())
                Text("No hay pacientes pendientes de activación.")
        }
        items(state.patients, key = { it.id }) { patient ->
            Card(shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(Dimensions.cardPadding), verticalArrangement = spacing) {
                    Text(patient.name, style = MaterialTheme.typography.titleLarge)
                    val (icon, message) = when (patient.status) {
                        "VALID" -> R.drawable.ic_check_circle to "Código vigente"
                        "EXPIRED" -> R.drawable.ic_warning to "Código caducado"
                        "LINKING" -> R.drawable.ic_history to "Vinculación en curso. Espera a que termine."
                        "AWAITING_EMAIL" -> R.drawable.ic_notifications to "El paciente debe verificar su correo."
                        else -> R.drawable.ic_warning to "Estado desconocido"
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                        Icon(painterResource(icon), null)
                        Text(message)
                    }
                    patient.expiry?.let { Text("Caducidad · $it (Madrid)") }
                    if (patient.canRegenerate) {
                        OutlinedButton({ selected = patient }, actionSize, enabled = !state.loading,
                            shape = MaterialTheme.shapes.medium) { Text("Regenerar código") }
                    }
                }
            }
        }
    }
    selected?.let { patient ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text("¿Regenerar el código?") },
            text = { Text("El código anterior de ${patient.name} dejará de funcionar. Se permiten tres regeneraciones por paciente en una hora.") },
            confirmButton = { TextButton({ selected = null; confirm(patient) }) { Text("Confirmar regeneración") } },
            dismissButton = { TextButton({ selected = null }) { Text("Cancelar") } })
    }
}

@Composable
internal fun CodeScreen(receipt: AdmissionReceipt?, finish: () -> Unit) {
    val context = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimensions.screenPadding),
        verticalArrangement = spacing) {
        FormSectionTitle("Código de vinculación")
        if (receipt == null) {
            Text("El servidor ya confirmó esta operación. Si no recibiste el código, regenera uno desde pacientes pendientes.")
        } else {
            Text(if (receipt.email == null) "Código regenerado" else "Prealta guardada")
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(receipt.code, Modifier.fillMaxWidth().padding(Dimensions.cardPadding),
                    style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
            }
            Text("Válido durante 48 horas. Caduca el ${receipt.expiry} (hora de Madrid).")
            Text("Solo se muestra una vez. El portapapeles y el correo pueden conservar una copia.")
            OutlinedButton({
                notice = try {
                    val clip = ClipData.newPlainText("Código de vinculación", receipt.code)
                    clip.description.extras = PersistableBundle().apply {
                        val key = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE
                            else "android.content.extra.IS_SENSITIVE"
                        putBoolean(key, true)
                    }
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                    "Código copiado"
                } catch (_: RuntimeException) { "No se pudo copiar. Entrégalo en consulta." }
            }, actionSize, shape = MaterialTheme.shapes.medium) { Text("Copiar código") }
            receipt.email?.let { email ->
                OutlinedButton({
                    val draft = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", email, null))
                        .putExtra(Intent.EXTRA_SUBJECT, "Código de vinculación")
                        .putExtra(Intent.EXTRA_TEXT, "Código de vinculación: ${receipt.code}\nCaduca el ${receipt.expiry} (Madrid).")
                    notice = try {
                        context.startActivity(draft)
                        null
                    } catch (_: RuntimeException) { "No se pudo abrir el correo. Entrega el código en consulta." }
                }, actionSize, shape = MaterialTheme.shapes.medium) { Text("Preparar borrador de correo") }
            }
            notice?.let { Text(it) }
        }
        Button(finish, actionSize, shape = MaterialTheme.shapes.medium) { Text("Finalizar") }
    }
}
