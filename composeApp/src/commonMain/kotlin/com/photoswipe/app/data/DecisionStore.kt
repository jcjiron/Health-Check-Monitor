package com.photoswipe.app.data

import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Verdict { KEEP, ARCHIVE }

/**
 * Lo que decidiste sobre una foto. Se guarda solo metadata (no la imagen): los `baseUrl`
 * de Google caducan en ~60 min, así que no sirven para mostrarlas después.
 */
@Serializable
data class Decision(
    val id: String,
    val verdict: Verdict,
    val filename: String? = null,
    val createTime: String? = null,
    val mimeType: String? = null,
    val isVideo: Boolean = false,
) {
    /** Huella secundaria por si Google devolviera otro id para la misma foto en otra sesión. */
    val fingerprint: String? get() = fingerprintOf(filename, createTime)
}

fun fingerprintOf(filename: String?, createTime: String?): String? =
    if (filename != null && createTime != null) "$filename|$createTime" else null

/**
 * Persistencia local (SharedPreferences en Android / NSUserDefaults en iOS) de las decisiones.
 * Las fotos marcadas con [Verdict.ARCHIVE] forman tu lista "Archive".
 * Además sirve para no volver a mostrarte fotos que ya decidiste.
 */
class DecisionStore(private val settings: Settings = Settings()) {

    private val json = Json { ignoreUnknownKeys = true }

    private val _decisions = MutableStateFlow(load())

    /** id → decisión, en orden de decisión. */
    val decisions: StateFlow<Map<String, Decision>> = _decisions.asStateFlow()

    /** `true` si ya decidiste esta foto (por id o por nombre+fecha): no se vuelve a mostrar. */
    fun isDecided(id: String, filename: String?, createTime: String?): Boolean {
        val map = _decisions.value
        if (id in map) return true
        val fp = fingerprintOf(filename, createTime) ?: return false
        return map.values.any { it.fingerprint == fp }
    }

    fun record(decision: Decision) = mutate { it[decision.id] = decision }

    fun remove(id: String) = mutate { it.remove(id) }

    /** Úsalo cuando ya borraste a mano las fotos del Archive en Google Photos. */
    fun clearArchived() = mutate { map -> map.values.removeAll { it.verdict == Verdict.ARCHIVE } }

    fun clearAll() = mutate { it.clear() }

    private fun mutate(block: (LinkedHashMap<String, Decision>) -> Unit) {
        _decisions.update { current -> LinkedHashMap(current).also(block) }
        settings.putString(KEY, json.encodeToString(_decisions.value.values.toList()))
    }

    private fun load(): Map<String, Decision> {
        val raw = settings.getStringOrNull(KEY) ?: return emptyMap()
        val list = runCatching { json.decodeFromString<List<Decision>>(raw) }.getOrDefault(emptyList())
        return list.associateByTo(LinkedHashMap()) { it.id }
    }

    private companion object {
        const val KEY = "decisions_v1"
    }
}
