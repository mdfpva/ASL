package com.mdfpva.asl

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mdfpva.asl.presentation.AslApp
import com.mdfpva.asl.presentation.theme.AslTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AslApplication).container
        setContent {
            AslTheme {
                AslApp(container = container)
            }
        }
    }
}
