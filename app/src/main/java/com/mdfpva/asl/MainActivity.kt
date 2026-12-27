package com.mdfpva.asl

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mdfpva.asl.presentation.AslApp
import com.mdfpva.asl.presentation.theme.AslTheme

class MainActivity : ComponentActivity() {
    private val aslApplication: AslApplication
        get() = application as AslApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestTerminalFromIntent(intent)
        setContent {
            AslTheme {
                AslApp(
                    container = aslApplication.container,
                    terminalNavigationRequest = aslApplication.terminalNavigationRequest,
                    onTerminalNavigationHandled = aslApplication::consumeTerminalNavigationRequest,
                )
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestTerminalFromIntent(intent)
    }

    private fun requestTerminalFromIntent(intent: android.content.Intent?) {
        aslApplication.requestTerminalNavigation(
            intent?.getStringExtra(EXTRA_OPEN_TERMINAL_DISTRO),
        )
    }

    companion object {
        const val EXTRA_OPEN_TERMINAL_DISTRO = "com.mdfpva.asl.extra.OPEN_TERMINAL_DISTRO"
    }
}
