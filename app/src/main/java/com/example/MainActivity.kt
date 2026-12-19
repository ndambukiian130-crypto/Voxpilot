package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.service.PilotBus
import com.example.ui.PilotApp
import com.example.ui.theme.VoxPilotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
        PilotBus.update { it.copy(isAppInForeground = true) }
    }

    override fun onPause() {
        PilotBus.update { it.copy(isAppInForeground = false) }
        super.onPause()
    }
}
