package com.photoswipe.app.picker

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

class PickerApiException(val status: Int, body: String) :
    Exception("Google Photos Picker API respondió $status: ${body.take(300)}")

/**
 * Cliente de la Google Photos Picker API.
 *
 * Flujo: [createSession] → abrir `pickerUri` → [getSession] hasta `mediaItemsSet` →
 * [listAllMediaItems] → [deleteSession].
 *
 * @param token proveedor de access token; recibe `true` cuando debe forzar uno nuevo (tras un 401).
 */
class PickerApi(private val token: suspend (forceRefresh: Boolean) -> String) {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private val client = HttpClient {
        expectSuccess = false
        install(ContentNegotiation) { json(json) }
    }

    suspend fun createSession(maxItemCount: Int = MAX_ITEMS_PER_SESSION): PickingSession =
        authed { accessToken ->
            client.post("$BASE_URL/sessions") {
                bearerAuth(accessToken)
                contentType(ContentType.Application.Json)
                setBody(CreateSessionRequest(PickingConfig(maxItemCount.toString())))
            }
        }.body()

    suspend fun getSession(sessionId: String): PickingSession =
        authed { accessToken ->
            client.get("$BASE_URL/sessions/$sessionId") { bearerAuth(accessToken) }
        }.body()

    suspend fun listAllMediaItems(sessionId: String): List<PickedMediaItem> {
        val all = mutableListOf<PickedMediaItem>()
        var pageToken: String? = null
        do {
            val page: ListMediaItemsResponse = authed { accessToken ->
                client.get("$BASE_URL/mediaItems") {
                    bearerAuth(accessToken)
                    parameter("sessionId", sessionId)
                    parameter("pageSize", 100)
                    pageToken?.let { parameter("pageToken", it) }
                }
            }.body()
            all += page.mediaItems
            pageToken = page.nextPageToken?.takeIf { it.isNotBlank() }
        } while (pageToken != null)
        return all
    }

    suspend fun deleteSession(sessionId: String) {
        runCatching {
            authed { accessToken ->
                client.delete("$BASE_URL/sessions/$sessionId") { bearerAuth(accessToken) }
            }
        }
    }

    /** Revoca el token en Google (usado al cerrar sesión). */
    suspend fun revokeToken(accessToken: String) {
        runCatching {
            client.post("https://oauth2.googleapis.com/revoke") { parameter("token", accessToken) }
        }
    }

    fun close() = client.close()

    /** Ejecuta [call] con un token; si responde 401 reintenta una vez con un token nuevo. */
    private suspend fun authed(call: suspend (accessToken: String) -> HttpResponse): HttpResponse {
        var response = call(token(false))
        if (response.status == HttpStatusCode.Unauthorized) {
            response = call(token(true))
        }
        if (!response.status.isSuccess()) {
            throw PickerApiException(response.status.value, response.bodyAsText())
        }
        return response
    }

    companion object {
        const val BASE_URL = "https://photospicker.googleapis.com/v1"

        /** Máximo permitido por la Picker API por sesión. */
        const val MAX_ITEMS_PER_SESSION = 2000
    }
}
