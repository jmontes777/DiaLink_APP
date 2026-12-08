package com.example.dialinkapp.ui.theme

import androidx.compose.ui.graphics.Color

object StatusColors {

    // Correcto: registros validados y acciones completadas
    val success = Color(0xFF216E39)
    val onSuccess = Color(0xFFFFFFFF)
    val successContainer = Color(0xFFE0F2E3)
    val onSuccessContainer = Color(0xFF216E39)

    // Advertencia: requiere revisión
    val warning = Color(0xFF8A5100)
    val onWarning = Color(0xFFFFFFFF)
    val warningContainer = Color(0xFFFFF0D5)
    val onWarningContainer = Color(0xFF8A5100)

    // Alerta: incidencias
    val alert = Color(0xFF740006)
    val onAlert = Color(0xFFFFFFFF)
    val alertContainer = Color(0xFFFFDAD6)
    val onAlertContainer = Color(0xFF740006)

    // Información: avisos y recomendaciones
    val info = Color(0xFF254777)
    val onInfo = Color(0xFFFFFFFF)
    val infoContainer = Color(0xFFD6E3FF)
    val onInfoContainer = Color(0xFF254777)

    // Pendiente: registros sin validar
    val pending = Color(0xFF4B5551)
    val onPending = Color(0xFFFFFFFF)
    val pendingContainer = Color(0xFFE3EAE6)
    val onPendingContainer = Color(0xFF4B5551)
}
