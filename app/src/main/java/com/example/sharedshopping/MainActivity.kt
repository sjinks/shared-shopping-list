package com.example.sharedshopping

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay

private const val REFRESH_INTERVAL_MS = 8_000L
private const val REFRESH_RETRY_INTERVAL_MS = 30_000L

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<String?>(null)
    private fun receive(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            incoming =
                runCatching {
                    intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(MAX_IMPORT_TEXT_LENGTH + 1)
                }.getOrDefault("")
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent {
            val model: ShoppingModel = viewModel()
            MaterialTheme(colorScheme = shoppingColors(isSystemInDarkTheme())) {
                ShoppingScreen(model, incoming) {
                    incoming = null
                }
            }
            LaunchedEffect(model) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        model.refresh()
                        delay(
                            if (model.syncState.value == SyncState.OFFLINE ||
                                model.syncState.value == SyncState.FAILED
                            ) {
                                REFRESH_RETRY_INTERVAL_MS
                            } else {
                                REFRESH_INTERVAL_MS
                            }
                        )
                    }
                }
            }
        }
    }
}
