package com.photoswipe.app.auth

/**
 * Único scope que necesita la app. Desde marzo de 2025 Google eliminó los scopes de la
 * Library API que daban acceso a TODA la biblioteca; la forma oficial de que una app lea
 * tus fotos es la Google Photos Picker API (tú eliges las fotos en la UI de Google).
 */
const val PHOTOS_PICKER_SCOPE = "https://www.googleapis.com/auth/photospicker.mediaitems.readonly"

/** Implementado por plataforma: Android (Google Identity Services) e iOS (OAuth + PKCE). */
interface AuthProvider {
    /**
     * Devuelve un access token válido para [PHOTOS_PICKER_SCOPE].
     *
     * @param interactive si es `false` nunca muestra UI: devuelve `null` si hace falta login.
     * @param forceRefresh descarta el token en caché (p. ej. tras un 401) y pide uno nuevo.
     */
    suspend fun getAccessToken(interactive: Boolean, forceRefresh: Boolean = false): String?

    suspend fun signOut()
}

class AuthCancelledException : Exception("Inicio de sesión cancelado")
