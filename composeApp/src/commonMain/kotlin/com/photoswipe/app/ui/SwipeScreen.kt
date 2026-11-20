package com.photoswipe.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.photoswipe.app.UiState
import com.photoswipe.app.data.Verdict
import com.photoswipe.app.picker.PickedMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun SwipeScreen(
    state: UiState,
    onDecide: (Verdict) -> Unit,
    onUndo: () -> Unit,
    onPickMore: () -> Unit,
    onOpenArchive: () -> Unit,
    onHome: () -> Unit,
) {
    val top = state.queue.firstOrNull()
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onHome) { Text("‹ Inicio") }
            Spacer(Modifier.weight(1f))
            Text(
                "Quedan ${state.queue.size}  ·  ✓ ${state.keptThisRound}  ·  ✕ ${state.archivedThisRound}",
                style = MaterialTheme.typography.labelLarge,
            )
        }

        if (top == null) {
            FinishedRound(state, onPickMore, onOpenArchive, onHome, onUndo)
            return@Column
        }

        // Estado de animación de la carta superior; se reinicia con cada foto nueva.
        val swipe = remember(top.id) { CardSwipeState() }
        val scope = rememberCoroutineScope()
        val decide: (Verdict) -> Unit = { verdict ->
            if (!swipe.decided) {
                swipe.decided = true
                scope.launch {
                    swipe.flingOut(verdict)
                    onDecide(verdict)
                }
            }
        }

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().widthIn(max = 600.dp).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Carta siguiente (debajo), ya cargando su imagen.
            state.queue.getOrNull(1)?.let { next ->
                key(next.id) {
                    PhotoCard(
                        item = next,
                        token = state.accessToken,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            val p = abs(swipe.progress)
                            scaleX = 0.92f + 0.08f * p
                            scaleY = 0.92f + 0.08f * p
                        },
                    )
                }
            }
            key(top.id) {
                SwipeableCard(item = top, token = state.accessToken, swipe = swipe, scope = scope, onDecide = decide)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton("✕", ArchiveRed, 68) { decide(Verdict.ARCHIVE) }
            RoundButton("↺", Color.Gray, 50, enabled = state.canUndo) { onUndo() }
            RoundButton("♥", KeepGreen, 68) { decide(Verdict.KEEP) }
        }
    }
}

@Stable
private class CardSwipeState {
    val offsetX = Animatable(0f)
    val offsetY = Animatable(0f)
    var width by mutableFloatStateOf(1f)
    var decided by mutableStateOf(false)

    /** -1 (archive) … 0 … 1 (keep) */
    val progress: Float get() = (offsetX.value / (width * SWIPE_THRESHOLD)).coerceIn(-1f, 1f)

    suspend fun flingOut(verdict: Verdict) = coroutineScope {
        val dir = if (verdict == Verdict.KEEP) 1f else -1f
        launch { offsetX.animateTo(dir * width * 1.5f, tween(260)) }
        launch { offsetY.animateTo(offsetY.value + 60f, tween(260)) }
    }

    suspend fun reset() = coroutineScope {
        launch { offsetX.animateTo(0f, spring()) }
        launch { offsetY.animateTo(0f, spring()) }
    }

    companion object {
        const val SWIPE_THRESHOLD = 0.3f
    }
}

@Composable
private fun SwipeableCard(
    item: PickedMediaItem,
    token: String?,
    swipe: CardSwipeState,
    scope: CoroutineScope,
    onDecide: (Verdict) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { swipe.width = it.width.toFloat().coerceAtLeast(1f) }
            .graphicsLayer {
                translationX = swipe.offsetX.value
                translationY = swipe.offsetY.value
                rotationZ = swipe.offsetX.value / swipe.width * 18f
            }
            .pointerInput(item.id) {
                detectDragGestures(
                    onDragEnd = {
                        when {
                            swipe.progress >= 1f -> onDecide(Verdict.KEEP)
                            swipe.progress <= -1f -> onDecide(Verdict.ARCHIVE)
                            else -> scope.launch { swipe.reset() }
                        }
                    },
                    onDragCancel = { scope.launch { swipe.reset() } },
                ) { change, drag ->
                    if (swipe.decided) return@detectDragGestures
                    change.consume()
                    scope.launch {
                        swipe.offsetX.snapTo(swipe.offsetX.value + drag.x)
                        swipe.offsetY.snapTo(swipe.offsetY.value + drag.y)
                    }
                }
            },
    ) {
        PhotoCard(item = item, token = token, modifier = Modifier.fillMaxSize())
        Stamp(
            text = "GUARDAR",
            color = KeepGreen,
            angle = -15f,
            alpha = swipe.progress.coerceAtLeast(0f),
            modifier = Modifier.align(Alignment.TopStart).padding(24.dp),
        )
        Stamp(
            text = "ARCHIVE",
            color = ArchiveRed,
            angle = 15f,
            alpha = (-swipe.progress).coerceAtLeast(0f),
            modifier = Modifier.align(Alignment.TopEnd).padding(24.dp),
        )
    }
}

@Composable
private fun PhotoCard(item: PickedMediaItem, token: String?, modifier: Modifier = Modifier) {
    val context = LocalPlatformContext.current
    val request = remember(item.mediaFile.baseUrl, token) {
        ImageRequest.Builder(context)
            // "=w..-h.." pide una versión redimensionada (para videos devuelve la miniatura).
            .data("${item.mediaFile.baseUrl}=w1600-h1600")
            .httpHeaders(NetworkHeaders.Builder().set("Authorization", "Bearer ${token.orEmpty()}").build())
            .crossfade(true)
            .build()
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Black),
    ) {
        AsyncImage(
            model = request,
            contentDescription = item.mediaFile.filename,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                .padding(16.dp),
        ) {
            Text(
                (if (item.isVideo) "🎬 " else "") + (item.mediaFile.filename ?: "Sin nombre"),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(formatDate(item.createTime), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
        }
    }
}

@Composable
private fun Stamp(text: String, color: Color, angle: Float, alpha: Float, modifier: Modifier) {
    if (alpha <= 0.01f) return
    Text(
        text = text,
        color = color,
        fontSize = 32.sp,
        fontWeight = FontWeight.Black,
        modifier = modifier
            .graphicsLayer { this.alpha = alpha }
            .rotate(angle)
            .border(4.dp, color, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun RoundButton(label: String, color: Color, sizeDp: Int, enabled: Boolean = true, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = color,
        ),
        modifier = Modifier.size(sizeDp.dp),
    ) {
        Text(label, fontSize = (sizeDp / 2.4).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun FinishedRound(
    state: UiState,
    onPickMore: () -> Unit,
    onOpenArchive: () -> Unit,
    onHome: () -> Unit,
    onUndo: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().widthIn(max = 480.dp).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("¡Listo! 🎉", fontSize = 32.sp, fontWeight = FontWeight.Black)
        Text(
            "Conservaste ${state.keptThisRound} y mandaste ${state.archivedThisRound} al Archive." +
                if (state.skippedAlreadyDecided > 0) "\n(${state.skippedAlreadyDecided} ya estaban decididas)" else "",
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onPickMore, modifier = Modifier.fillMaxWidth()) { Text("Elegir más fotos") }
        OutlinedButton(onClick = onOpenArchive, modifier = Modifier.fillMaxWidth()) { Text("Ver Archive") }
        if (state.canUndo) TextButton(onClick = onUndo) { Text("↺ Deshacer la última") }
        TextButton(onClick = onHome) { Text("Inicio") }
    }
}
