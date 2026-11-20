package com.photoswipe.app.auth

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Login en Android con Google Identity Services (AuthorizationClient).
 *
 * No necesita client ID en el código: Google identifica la app por su package name + huella
 * SHA-1 del certificado, que registras como cliente OAuth "Android" en Google Cloud Console.
 */
object AndroidAuthProvider : AuthProvider {

    private var activity: ComponentActivity? = null
    private var launcher: ActivityResultLauncher<IntentSenderRequest>? = null
    private var pending: CompletableDeferred<String?>? = null
    private var cachedToken: String? = null

    fun attach(activity: ComponentActivity) {
        this.activity = activity
        launcher = activity.registerForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult(),
        ) { result ->
            val deferred = pending ?: return@registerForActivityResult
            pending = null
            val data = result.data
            if (result.resultCode != Activity.RESULT_OK || data == null) {
                deferred.completeExceptionally(AuthCancelledException())
                return@registerForActivityResult
            }
            try {
                val auth = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
                deferred.complete(auth.accessToken)
            } catch (e: Exception) {
                deferred.completeExceptionally(e)
            }
        }
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                if (this@AndroidAuthProvider.activity === activity) {
                    this@AndroidAuthProvider.activity = null
                    launcher = null
                }
            }
        })
    }

    override suspend fun getAccessToken(interactive: Boolean, forceRefresh: Boolean): String? =
        withContext(Dispatchers.Main) {
            if (!forceRefresh) cachedToken?.let { return@withContext it }
            val act = activity ?: error("La app no está en primer plano")

            // Si forzamos, invalidamos el token en caché de Google Play Services para recibir uno nuevo.
            cachedToken?.let { old ->
                withContext(Dispatchers.IO) { runCatching { GoogleAuthUtil.clearToken(act, old) } }
            }
            cachedToken = null

            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(PHOTOS_PICKER_SCOPE)))
                .build()
            val result = Identity.getAuthorizationClient(act).authorize(request).await()

            val token = if (result.hasResolution()) {
                // Hace falta elegir cuenta / dar consentimiento.
                if (!interactive) return@withContext null
                val intentSender = result.pendingIntent?.intentSender ?: error("Sin intent de autorización")
                val deferred = CompletableDeferred<String?>()
                pending = deferred
                (launcher ?: error("Launcher no registrado"))
                    .launch(IntentSenderRequest.Builder(intentSender).build())
                deferred.await()
            } else {
                result.accessToken
            }
            cachedToken = token
            token
        }

    override suspend fun signOut() {
        val act = activity
        val token = cachedToken
        cachedToken = null
        if (act != null && token != null) {
            withContext(Dispatchers.IO) { runCatching { GoogleAuthUtil.clearToken(act, token) } }
        }
    }
}
