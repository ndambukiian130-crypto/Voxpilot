package com.example.data

import com.example.model.CommandLog
import com.example.model.PilotSettings
import com.example.model.PreferredWhatsApp
import com.example.model.VoiceRoutine
import kotlinx.coroutines.flow.Flow

class PilotRepository(
    private val routineDao: RoutineDao,
    private val commandLogDao: CommandLogDao,
    private val settingsStore: SettingsStore,
) {
    val routines: Flow<List<VoiceRoutine>> = routineDao.observeAll()
    val logs: Flow<List<CommandLog>> = commandLogDao.observeAll()
    val settings: Flow<PilotSettings> = settingsStore.settings

    suspend fun ensureStarterRoutines() {
        if (routineDao.count() == 0) {
            routineDao.insertAll(
                listOf(
                    VoiceRoutine(
                        title = "WhatsApp Business Chat Cleanup",
                        phrase = "Open WhatsApp Business and guide me to delete messages from a pinned chat",
                        category = "Messaging",
                        isPinned = true,
                    ),
                    VoiceRoutine(
                        title = "Open Wi-Fi Settings",
                        phrase = "Open Wi-Fi settings",
                        category = "System",
                        isPinned = true,
                    ),
                    VoiceRoutine(
                        title = "10-Minute Focus Timer",
                        phrase = "Set a timer for 10 minutes",
                        category = "Clock",
                    ),
                    VoiceRoutine(
                        title = "Morning Alarm 7:00 AM",
                        phrase = "Set an alarm for 7 AM",
                        category = "Clock",
                    ),
                    VoiceRoutine(
                        title = "Launch Camera",
                        phrase = "Open camera",
                        category = "Apps",
                    ),
                )
            )
        }
    }

    suspend fun saveRoutine(routine: VoiceRoutine) {
        if (routine.id == 0) {
            routineDao.insert(routine)
        } else {
            routineDao.update(routine)
        }
    }

    suspend fun deleteRoutine(id: Int) = routineDao.deleteById(id)
    suspend fun markRoutineUsed(id: Int) = routineDao.incrementUseCount(id)

    suspend fun addLog(log: CommandLog) = commandLogDao.insert(log)
    suspend fun deleteLog(id: Int) = commandLogDao.deleteById(id)
    suspend fun clearLogs() = commandLogDao.clearAll()

    suspend fun setSpokenFeedback(enabled: Boolean) = settingsStore.setSpokenFeedback(enabled)
    suspend fun setSpeechRate(rate: Float) = settingsStore.setSpeechRate(rate)
    suspend fun setConfirmBefore(enabled: Boolean) = settingsStore.setConfirmBefore(enabled)
    suspend fun setAutoLaunchSafe(enabled: Boolean) = settingsStore.setAutoLaunchSafe(enabled)
    suspend fun setPreferredWhatsApp(preferred: PreferredWhatsApp) =
        settingsStore.setPreferredWhatsApp(preferred)
    suspend fun setContinuousHiddenListening(enabled: Boolean) =
        settingsStore.setContinuousHiddenListening(enabled)
    suspend fun setOptionalApiKey(apiKey: String) =
        settingsStore.setOptionalApiKey(apiKey)
}
