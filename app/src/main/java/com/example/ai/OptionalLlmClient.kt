package com.example.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional, BYO free-tier API key fallback using standard HttpURLConnection.
 * Zero Firebase, zero extra Gradle libraries, never logs the user's API key.
 * When apiKey is blank (default $0 offline mode), no network call is ever made.
 */
object OptionalLlmClient {

    private const val ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"

    suspend fun planStepFromScreen(
        apiKey: String,
        goal: String,
        currentPackage: String,
        screenElements: String,
        history: List<String>,
        requireConfirm: Boolean,
    ): ScreenStepDecision? = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return@withContext null

        val prompt = buildString {
            appendLine("You are VoxPilot, an Android Accessibility agent. Reply ONLY with raw JSON.")
            appendLine("Fields: action (OPEN_APP|CLICK|LONG_PRESS|TYPE_TEXT|SCROLL_DOWN|SCROLL_UP|BACK|HOME|WAIT|ASK_CONFIRM|DONE|FAIL), targetIndex (int), targetPackage (string), textToType (string), spokenMessage (short TTS string), reason (string).")
            appendLine("Require confirm before delete/send/pay/uninstall: $requireConfirm")
            appendLine("GOAL: $goal")
            appendLine("CURRENT PACKAGE: $currentPackage")
            if (history.isNotEmpty()) {
                appendLine("RECENT STEPS: ${history.takeLast(5).joinToString(" -> ")}")
            }
            appendLine("SCREEN:\n$screenElements")
        }

        val bodyJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject().put("responseMimeType", "application/json").put("temperature", 0.1)
            )
        }

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", cleanKey)
            }
            conn.outputStream.use { it.write(bodyJson.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) return@withContext null

            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val text = JSONObject(raw)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
                .orEmpty()

            if (text.isBlank()) return@withContext null
            val decision = JSONObject(text)
            ScreenStepDecision(
                action = runCatching {
                    ScreenActionKind.valueOf(decision.optString("action", "FAIL"))
                }.getOrDefault(ScreenActionKind.FAIL),
                targetIndex = decision.optInt("targetIndex", -1),
                targetPackage = decision.optString("targetPackage", ""),
                textToType = decision.optString("textToType", ""),
                spokenMessage = decision.optString("spokenMessage", ""),
                reason = decision.optString("reason", ""),
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
