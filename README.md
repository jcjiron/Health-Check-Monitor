# PhotoSwipe 📸

App **Kotlin Multiplataforma** (Android + iOS, UI 100% en Compose Multiplatform) que se conecta a tu Google Photos y te deja decidir foto por foto con swipe estilo Tinder:

- **→ derecha / ♥** = conservar
- **← izquierda / ✕** = mandar al **Archive**
- **↺** = deshacer la última

Lo que ya decidiste (conservada o Archive) **no vuelve a aparecer nunca**, aunque la vuelvas a elegir en el picker.

```
composeApp/
  src/commonMain/   ← casi todo: UI, swipe, cliente de la Picker API, persistencia
  src/androidMain/  ← login con Google Identity Services + MainActivity
  src/iosMain/      ← login OAuth + PKCE (ASWebAuthenticationSession) + MainViewController
iosApp/             ← proyecto Xcode mínimo (solo incrusta la UI de Kotlin)
```

---

## ⚠️ Lo que Google permite (y lo que no)

Desde **marzo de 2025** Google cerró la Library API para apps de terceros:

| Quería | ¿Se puede? | Cómo lo resuelve la app |
|---|---|---|
| Leer toda tu biblioteca automáticamente | ❌ | Usa la **Google Photos Picker API**: se abre Google Photos y tú eliges las fotos (hasta 2000 por ronda; puedes seleccionar días/álbumes completos). |
| Mover fotos existentes a un álbum "archive" / "conservadas" | ❌ (solo se pueden añadir a álbumes fotos **subidas por la propia app**) | El **Archive** y las **Conservadas** viven dentro de la app (guardadas en el teléfono). |
| Borrar fotos | ❌ (no existe API de borrado) | En la pantalla Archive: **Copiar lista** (nombre de archivo + fecha) → buscas en Google Photos y borras → **Vaciar lista**. |

---

## 🔑 Configurar las credenciales de Google (una sola vez)

En <https://console.cloud.google.com>:

1. **Crea un proyecto** (o usa uno existente).
2. **APIs y servicios → Biblioteca** → busca **"Photos Picker API"** → **Habilitar**.
3. **Pantalla de consentimiento OAuth** (Google Auth Platform):
   - Tipo de usuario: **Externo**.
   - En **Acceso a datos / Scopes** agrega: `https://www.googleapis.com/auth/photospicker.mediaitems.readonly`
   - En **Público / Usuarios de prueba** agrega tu cuenta de Gmail (mientras la app esté en modo "Testing" solo esos usuarios pueden entrar).

### iOS (tu caso principal)

4. **Credenciales → Crear credenciales → ID de cliente de OAuth → Tipo: iOS**
   - Bundle ID: `com.photoswipe.app` (o el que pongas en `BUNDLE_ID`).
5. Copia el **Client ID** (`123…-abc….apps.googleusercontent.com`) y pégalo en
   **`iosApp/Configuration/Config.xcconfig`**:
   ```
   GOOGLE_IOS_CLIENT_ID=123456789-abcdef.apps.googleusercontent.com
   TEAM_ID=TU_TEAM_ID_DE_APPLE   # vacío funciona en el simulador
   ```
   Eso es todo: el esquema de redirección (`com.googleusercontent.apps.…`) se calcula solo.

### Android

4. **Credenciales → Crear credenciales → ID de cliente de OAuth → Tipo: Android**
   - Nombre del paquete: `com.photoswipe.app`
   - Huella SHA-1: ejecuta `./gradlew :composeApp:signingReport` y copia el `SHA1` de la variante `debug`.
5. No hay que pegar nada en el código: Google reconoce la app por paquete + SHA-1.

---

## ▶️ Ejecutar

**Requisitos:** Android Studio (con el plugin *Kotlin Multiplatform*) y, para iOS, una Mac con Xcode 16+.

- **iPhone:** abre `iosApp/iosApp.xcodeproj` en Xcode → elige tu iPhone o un simulador → ▶️.
  (También puedes lanzarlo desde Android Studio con la configuración `iosApp`.) La primera compilación tarda unos minutos porque Gradle compila el framework de Kotlin.
- **Android:** abre la carpeta en Android Studio → configuración `composeApp` → ▶️, o `./gradlew :composeApp:installDebug`.

## 🔄 Flujo de uso

1. **Conectar con Google Photos** → login de Google.
2. **Elegir fotos** → se abre Google Photos, seleccionas y tocas **Listo** → regresas a la app (detecta la selección sola, o toca "Ya terminé").
3. Desliza. Las que ya habías decidido antes se saltan automáticamente.
4. **Ver Archive** → copia la lista, bórralas en Google Photos y vacía la lista.
   **Ver conservadas** → lista de las que guardaste; "Olvidar" permite volver a evaluarla.

## Notas técnicas

- Las URLs de las fotos de la Picker API caducan a los ~60 min y necesitan el header `Authorization`; la app renueva token y URLs automáticamente durante sesiones largas.
- Las decisiones se guardan con [multiplatform-settings](https://github.com/russhwolf/multiplatform-settings) (SharedPreferences / NSUserDefaults), por ID de Google y, como respaldo, por nombre de archivo + fecha.
- En iOS el refresh token se guarda en `NSUserDefaults`; para publicar la app conviene moverlo al Keychain (hay un `TODO` en `IosAuthProvider.kt`).
- Stack: Kotlin 2.2.21 · Compose Multiplatform 1.9.3 · Ktor 3.3 · Coil 3.3 · AGP 8.11.
