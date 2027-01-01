package com.example.dialinkapp.screens.patient

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import com.example.dialinkapp.R
import com.example.dialinkapp.data.Guide
import com.example.dialinkapp.data.GuideResource
import com.example.dialinkapp.data.GuideSection
import com.example.dialinkapp.data.findGuide
import com.example.dialinkapp.data.patientGuides
import com.example.dialinkapp.ui.theme.AppTheme
import com.example.dialinkapp.ui.theme.Dimensions
import com.example.dialinkapp.ui.theme.StatusColors

// Detalle de una guía: la ruta recibe solo su identificador (M-03)
const val PATIENT_GUIDE_DETAIL_ROUTE = "GuideDetail"

private const val GUIDE_NOTICE =
    "Información general. No sustituye las indicaciones de tu equipo sanitario ni tu pauta."
private const val SOURCES_NOTICE =
    "Son páginas de otros centros y pueden incluir procedimientos o tratamientos que no son los tuyos. " +
        "No los apliques sin consultarlo con tu equipo."

// ---------- Listado ----------

@Composable
fun GuideScreen(navController: NavHostController) {
    Scaffold(
        topBar = {
            PatientSubScreenTopBar(title = "Guías y formación", onBack = { navController.popBackStack() })
        },
        bottomBar = {
            PatientBottomBar(navController = navController, currentRoute = PATIENT_GUIDE_ROUTE)
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        GuideList(
            onGuide = { id ->
                navController.navigate("$PATIENT_GUIDE_DETAIL_ROUTE/$id") { launchSingleTop = true }
            },
            modifier = Modifier.padding(paddingValues)
        )
    }
}

@Composable
private fun GuideList(onGuide: (String) -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        item { InfoMessage(GUIDE_NOTICE) }
        items(patientGuides, key = { it.id }) { guide -> GuideCard(guide) { onGuide(guide.id) } }
    }
}

@Composable
private fun GuideCard(guide: Guide, onClick: () -> Unit) {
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
        // La ilustración es decorativa en el listado: el título ya identifica la guía.
        Image(
            painter = painterResource(guide.image),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f)
        )
        Column(
            modifier = Modifier.padding(Dimensions.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)
        ) {
            Text(guide.title, style = MaterialTheme.typography.titleLarge)
            Text(guide.summary, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = "Abrir guía",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

// ---------- Detalle ----------

@Composable
fun GuideDetailScreen(navController: NavHostController, guideId: String?) {
    val guide = findGuide(guideId)
    val uriHandler = LocalUriHandler.current
    // Enlace que no se ha podido abrir, para avisar y permitir reintentarlo
    var failedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val openResource: (String) -> Unit = { url ->
        failedUrl = try {
            uriHandler.openUri(url)
            null
        } catch (_: IllegalArgumentException) {
            // El dispositivo no tiene ninguna aplicación que pueda abrir el enlace.
            url
        }
    }

    Scaffold(
        topBar = {
            PatientSubScreenTopBar(title = "Guía", onBack = { navController.popBackStack() })
        },
        bottomBar = {
            // El detalle pertenece a la sección Guías de la barra inferior.
            PatientBottomBar(navController = navController, currentRoute = PATIENT_GUIDE_ROUTE)
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        GuideDetailContent(guide, failedUrl, openResource, Modifier.padding(paddingValues))
    }
}

@Composable
private fun GuideDetailContent(
    guide: Guide?,
    failedUrl: String?,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimensions.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        if (guide == null) {
            item { InfoMessage("No se ha encontrado esta guía. Vuelve al listado y elige otra.") }
            return@LazyColumn
        }
        item {
            Image(
                painter = painterResource(guide.image),
                contentDescription = guide.imageDescription,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f).clip(MaterialTheme.shapes.large)
            )
        }
        item {
            Text(
                text = guide.title,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() }
            )
        }
        guide.warning?.let { warning -> item { GuideWarning(warning) } }
        items(guide.sections) { section -> GuideSectionCard(section) }
        item { InfoMessage(GUIDE_NOTICE) }
        item {
            Text(
                text = "Fuentes y recursos",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
        }
        item { InfoMessage(SOURCES_NOTICE) }
        items(guide.resources, key = { it.url }) { resource ->
            Column(verticalArrangement = Arrangement.spacedBy(Dimensions.spacingSmall)) {
                ResourceCard(resource) { onOpen(resource.url) }
                if (failedUrl == resource.url) {
                    ErrorMessage("No se ha podido abrir el enlace en este dispositivo.") { onOpen(resource.url) }
                }
            }
        }
    }
}

@Composable
private fun GuideSectionCard(section: GuideSection) {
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
                text = section.title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            section.points.forEach { point ->
                // TalkBack lee la viñeta y el texto como un solo elemento.
                Text("• $point", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun GuideWarning(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = StatusColors.alertContainer,
        contentColor = StatusColors.onAlertContainer
    ) {
        Row(modifier = Modifier.padding(Dimensions.cardPadding), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_warning), contentDescription = "Importante")
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = Dimensions.spacingSmall))
        }
    }
}

// El botón indica qué se abre y que se sale de la aplicación.
@Composable
private fun ResourceCard(resource: GuideResource, onOpen: () -> Unit) {
    OutlinedButton(
        onClick = onOpen,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimensions.buttonHeight)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Dimensions.spacingExtraSmall)
        ) {
            Text(resource.title, style = MaterialTheme.typography.labelLarge)
            Text("Fuente: ${resource.source}", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = if (resource.isVideo) "Ver vídeo (se abre en YouTube)" else "Abrir (fuera de la aplicación)",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

// Pantalla común para las secciones que todavía no están disponibles (Chat).
@Composable
internal fun PatientPlaceholderContent(icon: Int, title: String, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Dimensions.screenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimensions.spacingMedium)
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(Dimensions.iconExtraLarge)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { heading() }
        )
        InfoMessage(message)
    }
}

@Preview(name = "Guías", showBackground = true, widthDp = 360, heightDp = 640)
@Preview(name = "Guías - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun GuideListPreview() {
    AppTheme { GuideList(onGuide = {}) }
}

@Preview(name = "Detalle de guía", showBackground = true, widthDp = 360, heightDp = 640)
@Preview(name = "Detalle de guía - fuente 200 %", showBackground = true, widthDp = 320, heightDp = 560, fontScale = 2f)
@Composable
private fun GuideDetailPreview() {
    AppTheme { GuideDetailContent(patientGuides.first(), failedUrl = null, onOpen = {}) }
}
