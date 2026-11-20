package com.photoswipe.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun CenteredColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content() }
    }
}

@Composable
fun LoadingScreen(message: String) = CenteredColumn {
    CircularProgressIndicator()
    Text(message, textAlign = TextAlign.Center)
}

@Composable
fun LoginScreen(onSignIn: () -> Unit) = CenteredColumn {
    Text("PhotoSwipe", fontSize = 40.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
    Text(
        "Desliza tus fotos de Google Photos:\n→ derecha para conservar · ← izquierda para mandar al Archive",
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(8.dp))
    Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) {
        Text("Conectar con Google Photos")
    }
}

@Composable
fun HomeScreen(
    keptTotal: Int,
    archivedTotal: Int,
    onPick: () -> Unit,
    onArchive: () -> Unit,
    onKept: () -> Unit,
    onSignOut: () -> Unit,
) = CenteredColumn {
    Text("PhotoSwipe", fontSize = 36.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Conservadas: $keptTotal", color = KeepGreen, fontWeight = FontWeight.Bold)
            Text("En Archive: $archivedTotal", color = ArchiveRed, fontWeight = FontWeight.Bold)
        }
    }
    Text(
        "Se abrirá Google Photos para que elijas hasta 2000 fotos (puedes seleccionar por día " +
            "o un álbum completo). Al tocar \"Listo\" vuelve a esta app y empieza a deslizar.",
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
    Button(onClick = onPick, modifier = Modifier.fillMaxWidth()) { Text("Elegir fotos") }
    OutlinedButton(onClick = onArchive, modifier = Modifier.fillMaxWidth()) {
        Text("Ver Archive ($archivedTotal)")
    }
    OutlinedButton(onClick = onKept, modifier = Modifier.fillMaxWidth()) {
        Text("Ver conservadas ($keptTotal)")
    }
    TextButton(onClick = onSignOut) { Text("Cerrar sesión") }
}

@Composable
fun PickingScreen(pickerUri: String, onCheckNow: () -> Unit, onCancel: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(pickerUri) { uriHandler.openUri(pickerUri) }
    CenteredColumn {
        CircularProgressIndicator()
        Text(
            "Elige tus fotos en Google Photos y toca \"Listo\".\nDespués regresa aquí; detectaremos tu selección automáticamente.",
            textAlign = TextAlign.Center,
        )
        Button(onClick = onCheckNow, modifier = Modifier.fillMaxWidth()) { Text("Ya terminé de elegir") }
        OutlinedButton(onClick = { uriHandler.openUri(pickerUri) }, modifier = Modifier.fillMaxWidth()) {
            Text("Abrir Google Photos otra vez")
        }
        TextButton(onClick = onCancel) { Text("Cancelar") }
    }
}
