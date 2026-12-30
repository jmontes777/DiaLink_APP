package com.example.dialinkapp.screens.authentication

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dialinkapp.AuthState
import com.example.dialinkapp.ui.theme.Dimensions

@Composable
internal fun SignUpPage(onBack: () -> Unit, professional: Boolean = false, model: SignUpViewModel = viewModel()) {
    val state by model.state.observeAsState(SignUpState())
    BackHandler(enabled = state.loading) { }
    val title = if (professional) "Registro profesional" else "Activar mi cuenta"
    ActivationLayout(if (state.created) "Cuenta creada" else title) {
        if (state.created) {
            Text("Inicia sesión con tu correo y contraseña para verificar el correo.")
        } else if (state.uncertain) {
            Notice(checkNotNull(state.message), true)
        } else {
            // Al salir del formulario se descartan los cuatro valores, también tras el canje.
            var identity by remember { mutableStateOf("") }
            var code by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var confirmation by remember { mutableStateOf("") }
            var visible by remember { mutableStateOf(false) }

            if (professional) {
                Text("Usa el correo y el código de tu invitación. El hospital ya ha asignado tu perfil.")
            } else {
                Text("Usa los datos de tu prealta y el código que recibiste en consulta.")
            }
            val field = if (professional) "email" else "document"
            ActivationField(
                if (professional) "Correo electrónico" else "DNI/NIE",
                identity, state.errors[field], state.loading,
                keyboardType = if (professional) KeyboardType.Email else KeyboardType.Text
            ) {
                identity = it
                model.edit(field)
            }
            val codeLabel = if (professional) "Código hospitalario" else "Código de vinculación"
            ActivationField(codeLabel, code, state.errors["code"], state.loading, true) {
                code = it
                model.edit("code")
            }
            Text("Elige una contraseña de 12 a 128 caracteres.")
            ActivationField("Contraseña", password, state.errors["password"], state.loading, true, visible) {
                password = it
                model.edit("password")
            }
            ActivationField("Confirmar contraseña", confirmation, state.errors["confirmation"],
                state.loading, true, visible) {
                confirmation = it
                model.edit("confirmation")
            }
            TextButton(onClick = { visible = !visible }, enabled = !state.loading) {
                Text(if (visible) "Ocultar contraseñas" else "Mostrar contraseñas")
            }
            state.message?.let { Notice(it, true) }
            val action = when {
                state.loading -> if (professional) "Registrando…" else "Activando…"
                professional -> "Registrarme"
                else -> "Activar mi cuenta"
            }
            ActivationButton(action, !state.loading) {
                visible = false
                model.activate(identity, code, password, confirmation, professional)
            }
        }
        TextButton(onClick = onBack, enabled = !state.loading) { Text("Volver al inicio de sesión") }
    }
}

@Composable
private fun ActivationField(
    label: String, value: String, problem: String?, loading: Boolean,
    secret: Boolean = false, visible: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, enabled = !loading, singleLine = true,
        label = { Text(label) }, shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.textFieldHeight),
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType),
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        isError = problem != null,
        supportingText = problem?.let { { Notice(it, true) } }
    )
}

@Composable
internal fun VerificationPage(
    state: AuthState.PendingVerification, onSend: () -> Unit, onCheck: () -> Unit, onExit: () -> Unit
) {
    BackHandler { onExit() }
    ActivationLayout("Verifica tu correo") {
        if (state.verified) {
            Text("Correo verificado. Completa la activación para acceder a tu panel.")
        } else {
            Text("Solicita el enlace de verificación en el correo de tu cuenta. Ábrelo y vuelve a esta pantalla.")
            ActivationButton(if (state.sent) "Reenviar correo" else "Enviar correo de verificación",
                !state.busy && !state.blocked, onSend)
            if (state.blocked) Text("Puedes solicitar otro envío pasado un minuto.")
        }
        state.message?.let { Notice(it, state.error) }
        if (state.busy) Notice("Procesando…", false)
        ActivationButton(if (state.verified) "Completar activación" else "Ya he verificado mi correo",
            !state.busy, onCheck)
        TextButton(onClick = onExit) { Text("Cerrar sesión") }
    }
}

@Composable
private fun ActivationLayout(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        content()
    }
}

@Composable
private fun ActivationButton(label: String, enabled: Boolean, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)) {
        Text(label)
    }
}

@Composable
private fun Notice(message: String, isError: Boolean) {
    Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
        if (isError) Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
        Text(message, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
}
