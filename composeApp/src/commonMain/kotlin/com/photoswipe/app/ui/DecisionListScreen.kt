package com.photoswipe.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.photoswipe.app.data.Decision

@Suppress("DEPRECATION") // LocalClipboardManager: suficiente para copiar texto plano en ambas plataformas
@Composable
fun DecisionListScreen(
    title: String,
    explanation: String,
    archived: List<Decision>,
    onBack: () -> Unit,
    onRestore: (String) -> Unit,
    /** null = no mostrar el botón "Vaciar lista" */
    onClearAll: (() -> Unit)?,
) {
    val clipboard = LocalClipboardManager.current
    var confirmClear by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Inicio") }
            Spacer(Modifier.weight(1f))
            Text("$title (${archived.size})", style = MaterialTheme.typography.titleLarge)
        }

        Card(Modifier.fillMaxWidth()) {
            Text(
                explanation,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val text = archived.joinToString("\n") { "${it.filename ?: it.id}\t${formatDate(it.createTime)}" }
                    clipboard.setText(AnnotatedString(text))
                },
                enabled = archived.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { Text("Copiar lista") }
            if (onClearAll != null) {
                OutlinedButton(
                    onClick = { confirmClear = true },
                    enabled = archived.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("Vaciar lista") }
            }
        }

        LazyColumn(Modifier.weight(1f)) {
            items(archived, key = { it.id }) { decision ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (decision.isVideo) "🎬 " else "") + (decision.filename ?: decision.id),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(formatDate(decision.createTime), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { onRestore(decision.id) }) { Text("Olvidar") }
                }
                HorizontalDivider()
            }
        }
    }

    if (confirmClear && onClearAll != null) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("¿Vaciar Archive?") },
            text = { Text("Hazlo solo cuando ya hayas borrado esas fotos en Google Photos. No se borra nada en Google.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClearAll() }) { Text("Vaciar") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } },
        )
    }
}
