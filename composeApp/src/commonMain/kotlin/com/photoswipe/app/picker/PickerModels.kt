package com.photoswipe.app.picker

import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

// Modelos de la Google Photos Picker API
// https://developers.google.com/photos/picker/reference/rest

@Serializable
data class PickingSession(
    val id: String,
    val pickerUri: String = "",
    val pollingConfig: PollingConfig? = null,
    val expireTime: String? = null,
    val mediaItemsSet: Boolean = false,
)

@Serializable
data class PollingConfig(
    val pollInterval: String? = null,
    val timeoutIn: String? = null,
)

@Serializable
data class PickedMediaItem(
    val id: String,
    val createTime: String? = null,
    /** "PHOTO" o "VIDEO" */
    val type: String? = null,
    val mediaFile: MediaFile,
) {
    val isVideo: Boolean get() = type == "VIDEO"
}

@Serializable
data class MediaFile(
    /** Válido ~60 min. Requiere header Authorization para descargarse. */
    val baseUrl: String,
    val mimeType: String? = null,
    val filename: String? = null,
    val mediaFileMetadata: MediaFileMetadata? = null,
)

@Serializable
data class MediaFileMetadata(
    val width: Int? = null,
    val height: Int? = null,
    val cameraMake: String? = null,
    val cameraModel: String? = null,
)

@Serializable
data class ListMediaItemsResponse(
    val mediaItems: List<PickedMediaItem> = emptyList(),
    val nextPageToken: String? = null,
)

@Serializable
internal data class CreateSessionRequest(val pickingConfig: PickingConfig)

@Serializable
internal data class PickingConfig(
    /** int64 → la API lo serializa como string */
    val maxItemCount: String,
)

/** Convierte duraciones de Google ("5s", "1.5s", "1800s") a [Duration]. */
internal fun parseGoogleDuration(value: String?): Duration? {
    val seconds = value?.removeSuffix("s")?.toDoubleOrNull() ?: return null
    return (seconds * 1000).toLong().milliseconds
}
