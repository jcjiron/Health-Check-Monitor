@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.photoswipe.app.auth

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.NSBundle
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault
import platform.UIKit.UIApplication
import platform.UIKit.UIWindow
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Login en iOS: OAuth 2.0 "installed app" + PKCE usando ASWebAuthenticationSession
 * (la hoja de Safari del sistema). Sin SDKs extra ni CocoaPods.
 *
 * El client ID (tipo "iOS" en Google Cloud Console) se lee de Info.plist → `GIDClientID`,
 * que a su vez sale de `iosApp/Configuration/Config.xcconfig`.
 */
class IosAuthProvider : AuthProvider {

    private val clientId: String =
        (NSBundle.mainBundle.objectForInfoDictionaryKey("GIDClientID") as? String).orEmpty()

    /** "123-abc.apps.googleusercontent.com" → "com.googleusercontent.apps.123-abc" */
    private val redirectScheme: String =
        "com.googleusercontent.apps." + clientId.removeSuffix(".apps.googleusercontent.com")
    private val redirectUri = "$redirectScheme:/oauth2redirect"

    // TODO: para producción guarda el refresh token en el Keychain en vez de NSUserDefaults.
    private val defaults = NSUserDefaults.standardUserDefaults
    private var refreshToken: String?
        get() = defaults.stringForKey(KEY_REFRESH)
        set(value) = if (value == null) defaults.removeObjectForKey(KEY_REFRESH) else defaults.setObject(value, KEY_REFRESH)

    private val http = HttpClient {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    private var cachedToken: String? = null
    private var activeSession: ASWebAuthenticationSession? = null
    private val presentationProvider = PresentationProvider()

    override suspend fun getAccessToken(interactive: Boolean, forceRefresh: Boolean): String? {
        if (!forceRefresh) cachedToken?.let { return it }
        check(clientId.isNotBlank() && !clientId.startsWith("TU_")) {
            "Falta configurar GOOGLE_IOS_CLIENT_ID en iosApp/Configuration/Config.xcconfig"
        }

        // 1) Intento silencioso con el refresh token guardado.
        refreshToken?.let { rt ->
            val refreshed = runCatching { requestToken("grant_type" to "refresh_token", "refresh_token" to rt) }
            refreshed.getOrNull()?.let { return it.also { cachedToken = it } }
        }
        if (!interactive) return null

        // 2) Login interactivo con PKCE.
        val verifier = randomUrlSafe(48)
        val challenge = base64Url(sha256(verifier.encodeToByteArray()))
        val state = randomUrlSafe(16)
        val authUrl = URLBuilder("https://accounts.google.com/o/oauth2/v2/auth").apply {
            parameters.append("client_id", clientId)
            parameters.append("redirect_uri", redirectUri)
            parameters.append("response_type", "code")
            parameters.append("scope", PHOTOS_PICKER_SCOPE)
            parameters.append("code_challenge", challenge)
            parameters.append("code_challenge_method", "S256")
            parameters.append("state", state)
        }.buildString()

        val callback = Url(openAuthSession(authUrl))
        callback.parameters["error"]?.let { error("Google devolvió error: $it") }
        check(callback.parameters["state"] == state) { "Respuesta OAuth inválida (state)" }
        val code = callback.parameters["code"] ?: error("Google no devolvió código de autorización")

        val token = requestToken(
            "grant_type" to "authorization_code",
            "code" to code,
            "code_verifier" to verifier,
            "redirect_uri" to redirectUri,
        )
        cachedToken = token
        return token
    }

    override suspend fun signOut() {
        cachedToken = null
        refreshToken = null
    }

    private suspend fun requestToken(vararg params: Pair<String, String>): String {
        val response = http.submitForm(
            url = "https://oauth2.googleapis.com/token",
            formParameters = parameters {
                append("client_id", clientId)
                params.forEach { (k, v) -> append(k, v) }
            },
        )
        if (!response.status.isSuccess()) {
            if (params.any { it.first == "grant_type" && it.second == "refresh_token" }) refreshToken = null
            error("Error obteniendo token (${response.status.value}): ${response.bodyAsText().take(200)}")
        }
        val body: TokenResponse = response.body()
        body.refreshToken?.let { refreshToken = it }
        return body.accessToken
    }

    private suspend fun openAuthSession(url: String): String = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val session = ASWebAuthenticationSession(
                NSURL.URLWithString(url)!!,
                redirectScheme,
            ) { callbackUrl, error ->
                activeSession = null
                when {
                    callbackUrl != null -> cont.resume(callbackUrl.absoluteString.orEmpty())
                    // 1 = ASWebAuthenticationSessionErrorCodeCanceledLogin
                    error?.code == 1L -> cont.resumeWithException(AuthCancelledException())
                    else -> cont.resumeWithException(Exception(error?.localizedDescription ?: "Error de login"))
                }
            }
            session.presentationContextProvider = presentationProvider
            session.prefersEphemeralWebBrowserSession = false
            activeSession = session
            cont.invokeOnCancellation { session.cancel() }
            if (!session.start()) {
                activeSession = null
                cont.resumeWithException(Exception("No se pudo abrir la ventana de login"))
            }
        }
    }

    @Serializable
    private data class TokenResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("expires_in") val expiresIn: Long? = null,
        @SerialName("refresh_token") val refreshToken: String? = null,
    )

    private companion object {
        const val KEY_REFRESH = "google_refresh_token"
    }
}

private class PresentationProvider : NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {
    override fun presentationAnchorForWebAuthenticationSession(
        session: ASWebAuthenticationSession,
    ): ASPresentationAnchor = UIApplication.sharedApplication.keyWindow ?: UIWindow()
}

@OptIn(ExperimentalForeignApi::class)
private fun sha256(input: ByteArray): ByteArray {
    val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
    input.usePinned { inPin ->
        digest.usePinned { outPin ->
            CC_SHA256(inPin.addressOf(0), input.size.convert(), outPin.addressOf(0))
        }
    }
    return digest.toByteArray()
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun randomUrlSafe(byteCount: Int): String {
    val bytes = ByteArray(byteCount)
    bytes.usePinned { pin ->
        val status = SecRandomCopyBytes(kSecRandomDefault, byteCount.convert(), pin.addressOf(0))
        check(status == 0) { "SecRandomCopyBytes falló" }
    }
    return base64Url(bytes)
}

@OptIn(ExperimentalEncodingApi::class)
private fun base64Url(bytes: ByteArray): String =
    Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(bytes)
