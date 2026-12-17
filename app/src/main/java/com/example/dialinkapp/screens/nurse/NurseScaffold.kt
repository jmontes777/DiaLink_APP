package com.example.dialinkapp.screens.nurse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.example.dialinkapp.R
import com.example.dialinkapp.ui.theme.Dimensions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NurseScaffold(
    onSignOut: () -> Unit,
    onBack: (() -> Unit)? = null,
    onHome: (() -> Unit)? = null,
    onPatients: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val home = onBack == null
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Volver")
                        }
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
                    ) {
                        Icon(painterResource(R.drawable.ic_water_drop), contentDescription = null)
                        Text("DiaLink", style = MaterialTheme.typography.headlineSmall)
                    }
                },
                actions = {
                    IconButton(onClick = onSignOut, modifier = Modifier.size(Dimensions.minTouchTarget)) {
                        Icon(painterResource(R.drawable.ic_logout), contentDescription = "Cerrar sesión")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    titleContentColor = MaterialTheme.colorScheme.primary,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = home,
                    onClick = { onHome?.invoke() },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                    label = { Text("Inicio", style = MaterialTheme.typography.labelMedium) }
                )
                NavigationBarItem(
                    selected = !home,
                    onClick = { onPatients?.invoke() },
                    icon = { Icon(painterResource(R.drawable.ic_person), contentDescription = null) },
                    label = { Text("Pacientes", style = MaterialTheme.typography.labelMedium) }
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            content()
        }
    }
}
