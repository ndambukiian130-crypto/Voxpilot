package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.data.configureAppCheck
import com.example.ui.PilotApp
import com.example.ui.theme.VoxPilotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or ViewModel creation.
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        setContent {
            VoxPilotTheme {
                PilotApp()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.example.service.PilotBus.update { it.copy(isAppInForeground = true) }
    }

    override fun onPause() {
        com.example.service.PilotBus.update { it.copy(isAppInForeground = false) }
        super.onPause()
    }
}
