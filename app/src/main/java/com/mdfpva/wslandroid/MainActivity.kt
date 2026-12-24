package com.mdfpva.wslandroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mdfpva.wslandroid.presentation.WslAndroidApp
import com.mdfpva.wslandroid.presentation.theme.WslAndroidTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as WslApplication).container
        setContent {
            WslAndroidTheme {
                WslAndroidApp(container = container)
            }
        }
    }
}
