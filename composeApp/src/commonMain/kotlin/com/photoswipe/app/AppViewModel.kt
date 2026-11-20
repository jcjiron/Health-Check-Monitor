package com.photoswipe.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.photoswipe.app.auth.AuthCancelledException
import com.photoswipe.app.auth.AuthProvider
import com.photoswipe.app.data.Decision
import com.photoswipe.app.data.DecisionStore
import com.photoswipe.app.data.Verdict
import com.photoswipe.app.picker.PickedMediaItem
import com.photoswipe.app.picker.PickerApi
import com.photoswipe.app.picker.parseGoogleDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

sealed interface Screen {
    data class Loading(val message: String) : Screen
    data object Login : Screen
    data object Home : Screen
    data class Picking(val pickerUri: String) : Screen
    data object Swipe : Screen
    data object Archive : Screen
    data object Kept : Screen
}

data class UiState(
    val screen: Screen = Screen.Loading("Iniciando…"),
    /** Token actual: lo usa la UI para descargar las imágenes (requieren Authorization). */
    val accessToken: String? = null,
    /** Fotos pendientes de decidir; la primera es la carta de arriba. */
    val queue: List<PickedMediaItem> = emptyList(),
    val canUndo: Boolean = false,
    val keptThisRound: Int = 0,
    val archivedThisRound: Int = 0,
    /** Fotos que elegiste pero ya habías decidido antes (no se vuelven a mostrar). */
    val skippedAlreadyDecided: Int = 0,
    val message: String? = null,
)

class AppViewModel(
    private val auth: AuthProvider,
    private val store: DecisionStore = DecisionStore(),
) : ViewModel() {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val decisions: StateFlow<Map<String, Decision>> = store.decisions

    private val api = PickerApi { force -> currentToken(force) }

    private var tokenObtainedAt: TimeMark? = null
    private var sessionId: String? = null
    private var itemsFetchedAt: TimeMark? = null
    private var pollJob: Job? = null
    private val history = ArrayDeque<PickedMediaItem>()

    init {
        viewModelScope.launch {
            val token = try {
                auth.getAccessToken(interactive = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (token != null) {
                onNewToken(token)
                go(Screen.Home)
            } else {
                go(Screen.Login)
            }
        }
    }

    // ---------- Auth ----------

    fun signIn() = launchSafely {
        val token = auth.getAccessToken(interactive = true) ?: error("No se obtuvo token")
        onNewToken(token)
        go(Screen.Home)
    }

    fun signOut() = launchSafely {
        endPickerSession()
        _state.value.accessToken?.let { api.revokeToken(it) }
        auth.signOut()
        tokenObtainedAt = null
        _state.update { UiState(screen = Screen.Login) }
    }

    private suspend fun currentToken(forceRefresh: Boolean): String {
        val cached = _state.value.accessToken
        val age = tokenObtainedAt?.elapsedNow() ?: Duration.INFINITE
        if (!forceRefresh && cached != null && age < TOKEN_MAX_AGE) return cached
        val token = auth.getAccessToken(interactive = true, forceRefresh = true)
            ?: error("Sesión de Google expirada, vuelve a iniciar sesión")
        onNewToken(token)
        return token
    }

    private fun onNewToken(token: String) {
        tokenObtainedAt = TimeSource.Monotonic.markNow()
        _state.update { it.copy(accessToken = token) }
    }

    // ---------- Picker ----------

    fun startPicking() = launchSafely {
        endPickerSession()
        go(Screen.Loading("Creando sesión de Google Photos…"))
        val session = api.createSession()
        sessionId = session.id
        // "/autoclose" hace que la ventana del picker se cierre sola al tocar "Listo".
        go(Screen.Picking(session.pickerUri.trimEnd('/') + "/autoclose"))

        val interval = parseGoogleDuration(session.pollingConfig?.pollInterval) ?: 3.seconds
        val timeout = parseGoogleDuration(session.pollingConfig?.timeoutIn) ?: 30.minutes
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            val started = TimeSource.Monotonic.markNow()
            while (started.elapsedNow() < timeout) {
                delay(interval.coerceAtLeast(1.seconds))
                if (_state.value.screen !is Screen.Picking || sessionId != session.id) return@launch
                try {
                    if (checkSessionOnce(session.id)) return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showMessage(e.message ?: e.toString())
                    go(Screen.Home)
                    return@launch
                }
            }
            if (_state.value.screen is Screen.Picking) {
                showMessage("Se acabó el tiempo para elegir fotos. Inténtalo de nuevo.")
                endPickerSession()
                go(Screen.Home)
            }
        }
    }

    /** Botón "Ya terminé": consulta en el momento sin esperar al siguiente poll. */
    fun checkPickingNow() = launchSafely {
        val id = sessionId ?: return@launchSafely
        if (!checkSessionOnce(id)) showMessage("Aún no confirmas la selección en Google Photos.")
    }

    fun cancelPicking() = launchSafely {
        endPickerSession()
        go(Screen.Home)
    }

    private suspend fun checkSessionOnce(id: String): Boolean {
        val session = try {
            api.getSession(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false // error transitorio: seguimos esperando
        }
        if (!session.mediaItemsSet || _state.value.screen !is Screen.Picking) return false
        if (sessionId != id) return false
        // Sin suspensión entre el chequeo y este cambio de pantalla → no hay doble carga
        // aunque el poll y el botón "Ya terminé" respondan a la vez.
        go(Screen.Loading("Cargando tus fotos…"))
        loadPickedItems(id)
        return true
    }

    private suspend fun loadPickedItems(id: String) {
        val items = api.listAllMediaItems(id)
        itemsFetchedAt = TimeSource.Monotonic.markNow()
        // Lo que ya conservaste o mandaste al Archive nunca vuelve a aparecer.
        val fresh = items
            .filterNot { store.isDecided(it.id, it.mediaFile.filename, it.createTime) }
            .distinctBy { it.id }
        history.clear()
        _state.update {
            it.copy(
                queue = fresh,
                canUndo = false,
                keptThisRound = 0,
                archivedThisRound = 0,
                skippedAlreadyDecided = items.size - fresh.size,
            )
        }
        if (fresh.isEmpty()) {
            showMessage("Todas las fotos elegidas ya las habías decidido antes.")
            endPickerSession()
            go(Screen.Home)
        } else {
            go(Screen.Swipe)
        }
    }

    private suspend fun endPickerSession() {
        val job = pollJob
        pollJob = null
        // Puede llamarse desde dentro del propio poll: no nos auto-cancelamos.
        if (job != null && job != currentCoroutineContext()[Job]) job.cancel()
        sessionId?.let { api.deleteSession(it) }
        sessionId = null
        itemsFetchedAt = null
    }

    // ---------- Swipe ----------

    fun decide(verdict: Verdict) {
        val item = _state.value.queue.firstOrNull() ?: return
        store.record(
            Decision(
                id = item.id,
                verdict = verdict,
                filename = item.mediaFile.filename,
                createTime = item.createTime,
                mimeType = item.mediaFile.mimeType,
                isVideo = item.isVideo,
            ),
        )
        history.addLast(item)
        _state.update {
            it.copy(
                queue = it.queue.drop(1),
                canUndo = true,
                keptThisRound = it.keptThisRound + if (verdict == Verdict.KEEP) 1 else 0,
                archivedThisRound = it.archivedThisRound + if (verdict == Verdict.ARCHIVE) 1 else 0,
            )
        }
        refreshExpiringUrlsIfNeeded()
    }

    fun undo() {
        val item = history.removeLastOrNull() ?: return
        val verdict = store.decisions.value[item.id]?.verdict
        store.remove(item.id)
        _state.update {
            it.copy(
                queue = listOf(item) + it.queue,
                canUndo = history.isNotEmpty(),
                keptThisRound = it.keptThisRound - if (verdict == Verdict.KEEP) 1 else 0,
                archivedThisRound = it.archivedThisRound - if (verdict == Verdict.ARCHIVE) 1 else 0,
            )
        }
    }

    /** Los baseUrl caducan a los ~60 min y el token a la hora: renovamos antes de que fallen. */
    private fun refreshExpiringUrlsIfNeeded() {
        val id = sessionId ?: return
        val fetchedAt = itemsFetchedAt ?: return
        val tokenAge = tokenObtainedAt?.elapsedNow() ?: Duration.INFINITE
        if (fetchedAt.elapsedNow() < URL_MAX_AGE && tokenAge < TOKEN_MAX_AGE) return
        itemsFetchedAt = TimeSource.Monotonic.markNow() // evita refrescos en paralelo
        viewModelScope.launch {
            try {
                currentToken(forceRefresh = tokenAge >= TOKEN_MAX_AGE)
                val fresh = api.listAllMediaItems(id).associateBy { it.id }
                _state.update { s -> s.copy(queue = s.queue.map { fresh[it.id] ?: it }) }
                val refreshedHistory = history.map { fresh[it.id] ?: it }
                history.clear()
                history.addAll(refreshedHistory)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showMessage("La sesión del picker expiró. Si las fotos no cargan, elige de nuevo.")
            }
        }
    }

    // ---------- Navegación / Archive ----------

    fun goHome() = launchSafely {
        endPickerSession()
        history.clear()
        _state.update { it.copy(queue = emptyList(), canUndo = false) }
        go(Screen.Home)
    }

    fun openArchive() = go(Screen.Archive)

    fun openKept() = go(Screen.Kept)

    fun backFromList() = go(Screen.Home)

    /** Quita la decisión: la foto podrá volver a aparecer si la eliges en el picker. */
    fun forgetDecision(id: String) = store.remove(id)

    fun clearArchived() = store.clearArchived()

    fun forgetAllDecisions() = store.clearAll()

    fun consumeMessage() = _state.update { it.copy(message = null) }

    // ---------- Helpers ----------

    private fun go(screen: Screen) = _state.update { it.copy(screen = screen) }

    private fun showMessage(text: String) = _state.update { it.copy(message = text) }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: AuthCancelledException) {
                if (_state.value.accessToken == null) go(Screen.Login)
            } catch (e: Exception) {
                showMessage(e.message ?: e.toString())
                when {
                    _state.value.accessToken == null -> go(Screen.Login)
                    _state.value.screen is Screen.Loading -> go(Screen.Home)
                }
            }
        }
    }

    override fun onCleared() {
        api.close()
    }

    private companion object {
        val TOKEN_MAX_AGE = 45.minutes
        val URL_MAX_AGE = 50.minutes
    }
}
