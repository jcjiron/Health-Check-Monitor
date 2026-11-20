package com.photoswipe.app

import androidx.compose.ui.window.ComposeUIViewController
import com.photoswipe.app.auth.IosAuthProvider

private val authProvider by lazy { IosAuthProvider() }

@Suppress("FunctionName", "unused") // Se llama desde Swift: MainViewControllerKt.MainViewController()
fun MainViewController() = ComposeUIViewController { App(authProvider) }
