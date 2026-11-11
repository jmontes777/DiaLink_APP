package com.example.dialinkapp.screens.autentication

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.dialinkapp.AuthState
import com.example.dialinkapp.AuthViewModel


@Composable
fun LoginPage(navController: NavHostController, authViewModel: AuthViewModel) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }


    val authState = authViewModel.authState.observeAsState()
    val context = LocalContext.current

    LaunchedEffect(key1 = authState.value) {
        when (authState.value) {
            is AuthState.Authenticated -> {
                if (email in authViewModel.medicos) {
                    navController.navigate("HomeMedico")
                } else {
                    navController.navigate("HomePaciente")
                }


            }

            is AuthState.Error -> Toast.makeText(context,
                (authState.value as AuthState.Error).message,
                Toast.LENGTH_SHORT).show()
            else -> Unit
        }
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {

        //Icono

        Icon(
            imageVector  = Icons.Filled.AccountCircle,
            contentDescription = "Login Icon",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.height(60.dp)
        )

        //texto
        Text("Login Page", fontSize = 32.sp)
        Spacer(modifier = Modifier.height(16.dp))


        //email
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
        )
        Spacer(modifier = Modifier.height(16.dp))

        //password
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Contraseña") },
            visualTransformation = PasswordVisualTransformation()

        )
        Spacer(modifier = Modifier.height(16.dp))


        //boton login
        Button(onClick = { authViewModel.login(email, password) }) {
            Text("Login")
        }
        Spacer(modifier = Modifier.height(16.dp))

        //texto pregunta
        TextButton(onClick = {navController.navigate("SignUpPage")})
        {
            Text("¿No tienes una cuenta? Registrate")
        }
    }
}