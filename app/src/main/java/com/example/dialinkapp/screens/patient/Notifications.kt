package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import com.example.dialinkapp.data.PrescriptionNotice
import com.example.dialinkapp.ui.theme.Dimensions

private const val NOTICE_ERROR = "No se han podido comprobar los avisos"

@Composable
internal fun NotificationBell(bell: Bell, onClick: () -> Unit) {
    val label = when (bell) {
        Bell.PENDING -> "Avisos sin leer"
        Bell.EMPTY -> "Avisos"
        Bell.LOADING -> "Comprobando avisos"
        Bell.ERROR -> NOTICE_ERROR
    }
    IconButton(onClick, Modifier.size(Dimensions.minTouchTarget)) {
        BadgedBox(badge = {
            if (bell == Bell.PENDING) Badge()
            if (bell == Bell.ERROR) Icon(Icons.Default.ErrorOutline, null,
                Modifier.size(Dimensions.iconSmall), tint = MaterialTheme.colorScheme.error)
        }) { Icon(Icons.Default.Notifications, label) }
    }
}

@Composable
internal fun NotificationsScreen(
    model: NotificationsViewModel, onBack: () -> Unit, onOpen: (PrescriptionNotice) -> Unit
) {
    val inbox = model.inbox.observeAsState(Inbox()).value
    val position = rememberLazyListState()
    LaunchedEffect(inbox.pending) { position.scrollToItem(0) }
    Scaffold(topBar = { PatientSubScreenTopBar("Avisos", onBack) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = position,
            contentPadding = PaddingValues(Dimensions.screenPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Dimensions.minTouchTarget)
                        .toggleable(inbox.pending, role = Role.Checkbox, onValueChange = model::filter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(inbox.pending, onCheckedChange = null)
                    Text("Solo pendientes", Modifier.padding(start = Dimensions.spacingSmall))
                }
            }
            items(inbox.notices, key = { it.sourceId }) { notice ->
                NoticeCard(notice) { onOpen(notice) }
            }
            item {
                when {
                    inbox.loading -> Text("Consultando avisos…")
                    inbox.error -> Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                        FormErrorText(NOTICE_ERROR)
                        Button(model::showInbox, Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)) {
                            Text("Reintentar")
                        }
                    }
                    inbox.notices.isEmpty() ->
                        Text(if (inbox.pending) "No tienes avisos pendientes." else "No tienes avisos.")
                    inbox.hasMore -> OutlinedButton(
                        model::more, Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
                    ) { Text("Cargar más") }
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(notice: PrescriptionNotice, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (notice.unread) colors.secondaryContainer else colors.surfaceContainer,
            contentColor = if (notice.unread) colors.onSecondaryContainer else colors.onSurface
        )
    ) {
        Column(Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
            Text(if (notice.unread) "Pendiente" else "Leído",
                fontWeight = if (notice.unread) FontWeight.Bold else FontWeight.Normal)
            Text(if (notice.isNewPrescription) "Nueva pauta disponible" else "Se ha actualizado tu pauta",
                style = MaterialTheme.typography.titleLarge)
            Text("${recordLabel(notice.createdAtMillis)} (Madrid)", style = MaterialTheme.typography.bodyMedium)
            Button(onOpen, Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)) {
                Text("Ver pauta vigente")
            }
        }
    }
}
