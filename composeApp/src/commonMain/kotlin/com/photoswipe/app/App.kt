package com.photoswipe.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import com.photoswipe.app.auth.AuthProvider
import com.photoswipe.app.data.Verdict
import com.photoswipe.app.ui.DecisionListScreen
import com.photoswipe.app.ui.HomeScreen
import com.photoswipe.app.ui.LoadingScreen
import com.photoswipe.app.ui.LoginScreen
import com.photoswipe.app.ui.PhotoSwipeTheme
import com.photoswipe.app.ui.PickingScreen
import com.photoswipe.app.ui.SwipeScreen

@Composable
fun App(authProvider: AuthProvider) {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory()) }
            .crossfade(true)
            .build()
    }

    PhotoSwipeTheme {
        val vm = viewModel { AppViewModel(authProvider) }
        val state by vm.state.collectAsStateWithLifecycle()
        val decisions by vm.decisions.collectAsStateWithLifecycle()
        val snackbar = remember { SnackbarHostState() }

        LaunchedEffect(state.message) {
            state.message?.let {
                snackbar.showSnackbar(it)
                vm.consumeMessage()
            }
        }

        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (val screen = state.screen) {
                    is Screen.Loading -> LoadingScreen(screen.message)
                    Screen.Login -> LoginScreen(onSignIn = vm::signIn)
                    Screen.Home -> HomeScreen(
                        keptTotal = decisions.values.count { it.verdict == Verdict.KEEP },
                        archivedTotal = decisions.values.count { it.verdict == Verdict.ARCHIVE },
                        onPick = vm::startPicking,
                        onArchive = vm::openArchive,
                        onKept = vm::openKept,
                        onSignOut = vm::signOut,
                    )
                    is Screen.Picking -> PickingScreen(
                        pickerUri = screen.pickerUri,
                        onCheckNow = vm::checkPickingNow,
                        onCancel = vm::cancelPicking,
                    )
                    Screen.Swipe -> SwipeScreen(
                        state = state,
                        onDecide = vm::decide,
                        onUndo = vm::undo,
                        onPickMore = vm::startPicking,
                        onOpenArchive = vm::openArchive,
                        onHome = vm::goHome,
                    )
                    Screen.Archive -> DecisionListScreen(
                        title = "Archive",
                        explanation = ARCHIVE_EXPLANATION,
                        archived = decisions.values.filter { it.verdict == Verdict.ARCHIVE }.reversed(),
                        onBack = vm::backFromList,
                        onRestore = vm::forgetDecision,
                        onClearAll = vm::clearArchived,
                    )
                    Screen.Kept -> DecisionListScreen(
                        title = "Conservadas",
                        explanation = KEPT_EXPLANATION,
                        archived = decisions.values.filter { it.verdict == Verdict.KEEP }.reversed(),
                        onBack = vm::backFromList,
                        onRestore = vm::forgetDecision,
                        onClearAll = null,
                    )
                }
            }
        }
    }
}

private const val ARCHIVE_EXPLANATION =
    "Estas fotos ya no te volverán a aparecer. Google no permite que apps de terceros muevan " +
        "fotos existentes a un álbum ni las borren, así que el Archive vive en esta app. Para " +
        "borrarlas: copia la lista, busca cada nombre de archivo en Google Photos y elimínalas. " +
        "Cuando termines, vacía la lista aquí (seguirán sin aparecer si ya no existen)."

private const val KEPT_EXPLANATION =
    "Fotos que decidiste conservar: ya no te volverán a aparecer al deslizar. " +
        "\"Olvidar\" quita la decisión por si quieres volver a evaluarla."
