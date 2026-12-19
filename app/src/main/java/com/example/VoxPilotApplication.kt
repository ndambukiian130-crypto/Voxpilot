package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log

/**
 * Zero-Firebase Application entry point for VoxPilot.
 * Initializes only local notification channels so foreground and
 * accessibility services run cleanly with zero external SDK setup.
 */
class VoxPilotApplication : Application() {

    companion object {
        private const val TAG = "VoxPilotApp"
        const val AGENT_CHANNEL_ID = "voxpilot_agent_channel"
    }

    override fun onCreate() {
        super.onCreate()
        createAgentNotificationChannel()
        Log.i(TAG, "VoxPilot started (offline-first, zero-Firebase mode).")
    }

    private fun createAgentNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                AGENT_CHANNEL_ID,
                "VoxPilot Hidden Pilot",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Keeps VoxPilot listening and operating apps hands-free in the background"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
