package com.photoswipe.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.photoswipe.app.auth.AndroidAuthProvider

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Debe registrarse antes de que la Activity llegue a STARTED.
        AndroidAuthProvider.attach(this)
        setContent { App(AndroidAuthProvider) }
    }
}
