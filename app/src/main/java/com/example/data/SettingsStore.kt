package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.PilotSettings
import com.example.model.PreferredWhatsApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.pilotDataStore: DataStore<Preferences> by preferencesDataStore(name = "voxpilot_prefs")

class SettingsStore(private val context: Context) {

    private object Keys {
        val SPOKEN_FEEDBACK = booleanPreferencesKey("spoken_feedback")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val CONFIRM_BEFORE = booleanPreferencesKey("confirm_before")
        val AUTO_SAFE = booleanPreferencesKey("auto_safe")
        val PREFERRED_WA = stringPreferencesKey("preferred_wa")
        val CONTINUOUS_HIDDEN = booleanPreferencesKey("continuous_hidden_listening")
        val OPTIONAL_API_KEY = stringPreferencesKey("optional_llm_api_key")
    }

    val settings: Flow<PilotSettings> = context.pilotDataStore.data.map { prefs ->
        val waRaw = prefs[Keys.PREFERRED_WA] ?: PreferredWhatsApp.BUSINESS.name
        val wa = runCatching { PreferredWhatsApp.valueOf(waRaw) }
            .getOrDefault(PreferredWhatsApp.BUSINESS)
        PilotSettings(
            spokenFeedbackEnabled = prefs[Keys.SPOKEN_FEEDBACK] ?: true,
            ttsSpeechRate = (prefs[Keys.TTS_RATE] ?: 1.0f).coerceIn(0.6f, 1.8f),
            confirmBeforeExecuting = prefs[Keys.CONFIRM_BEFORE] ?: true,
            autoLaunchSafeIntents = prefs[Keys.AUTO_SAFE] ?: false,
            preferredWhatsApp = wa,
            continuousHiddenListening = prefs[Keys.CONTINUOUS_HIDDEN] ?: true,
            optionalApiKey = prefs[Keys.OPTIONAL_API_KEY].orEmpty(),
        )
    }

    suspend fun setSpokenFeedback(enabled: Boolean) {
        context.pilotDataStore.edit { it[Keys.SPOKEN_FEEDBACK] = enabled }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.pilotDataStore.edit { it[Keys.TTS_RATE] = rate.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setConfirmBefore(enabled: Boolean) {
        context.pilotDataStore.edit { it[Keys.CONFIRM_BEFORE] = enabled }
    }

    suspend fun setAutoLaunchSafe(enabled: Boolean) {
        context.pilotDataStore.edit { it[Keys.AUTO_SAFE] = enabled }
    }

    suspend fun setPreferredWhatsApp(preferred: PreferredWhatsApp) {
        context.pilotDataStore.edit { it[Keys.PREFERRED_WA] = preferred.name }
    }

    suspend fun setContinuousHiddenListening(enabled: Boolean) {
        context.pilotDataStore.edit { it[Keys.CONTINUOUS_HIDDEN] = enabled }
    }

    suspend fun setOptionalApiKey(apiKey: String) {
        context.pilotDataStore.edit { it[Keys.OPTIONAL_API_KEY] = apiKey.trim() }
    }
}
