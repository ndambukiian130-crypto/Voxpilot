package com.example.platform

import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

data class SpeechSnapshot(
    val isAvailable: Boolean = true,
    val isListening: Boolean = false,
    val isRecordingAudioFallback: Boolean = false,
    val rmsDb: Float = 0f,
    val detectedAudioEnergy: Boolean = false,
    val partialText: String = "",
    val errorText: String? = null,
    val lastErrorCode: Int? = null,
    val continuousMode: Boolean = false,
    val shouldOfferSystemDialog: Boolean = false,
)

class VoiceSpeechManager(
    context: Context,
    private val onFinalTranscript: (String) -> Unit,
    private val onAudioClipCaptured: ((ByteArray, String) -> Unit)? = null,
) : TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "VoiceSpeechManager"
        private const val RESTART_DELAY_MS = 650L
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
    private var speechRate = 1.0f
    private var continuousEnabled = false
    private var manuallyStopped = false
    private var consecutiveErrors = 0

    // Audio recorder fallback when Android SpeechRecognizer service is missing/broken
    private var mediaRecorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var peakAmplitude = 0
    private var recordingStartedAtMs = 0L
    private var peakRmsSeen = 0f

    private val _state = MutableStateFlow(
        SpeechSnapshot(isAvailable = SpeechRecognizer.isRecognitionAvailable(appContext))
    )
    val state: StateFlow<SpeechSnapshot> = _state.asStateFlow()

    init {
        mainHandler.post {
            tts = TextToSpeech(appContext, this)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            tts?.setSpeechRate(speechRate)
            ttsReady = true
            pendingSpeech?.let {
                speakInternal(it)
                pendingSpeech = null
            }
        }
    }

    fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(0.6f, 1.8f)
        mainHandler.post {
            if (ttsReady) tts?.setSpeechRate(speechRate)
        }
    }

    fun setContinuousMode(enabled: Boolean) {
        continuousEnabled = enabled
        _state.value = _state.value.copy(continuousMode = enabled)
        if (!enabled) {
            manuallyStopped = true
            mainHandler.removeCallbacks(restartRunnable)
        }
    }

    fun speak(message: String) {
        val cleaned = message.trim()
        if (cleaned.isEmpty()) return
        mainHandler.post {
            if (ttsReady) {
                speakInternal(cleaned)
            } else {
                pendingSpeech = cleaned
            }
        }
    }

    private fun speakInternal(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vox_${System.nanoTime()}")
    }

    fun stopSpeaking() {
        mainHandler.post { runCatching { tts?.stop() } }
    }

    private val restartRunnable = Runnable {
        if (continuousEnabled && !manuallyStopped && !_state.value.isListening) {
            startListeningInternal()
        }
    }

    fun startListening() {
        manuallyStopped = false
        consecutiveErrors = 0
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.post {
            stopSpeaking()
            stopAudioFallbackInternal(deliver = false)
            startListeningInternal()
        }
    }

    private fun startListeningInternal() {
        val available = SpeechRecognizer.isRecognitionAvailable(appContext)
        if (!available) {
            Log.w(TAG, "SpeechRecognizer not available; switching to audio capture fallback.")
            if (onAudioClipCaptured != null) {
                startAudioFallbackInternal()
                return
            }
            _state.value = _state.value.copy(
                isAvailable = false,
                isListening = false,
                shouldOfferSystemDialog = true,
                errorText = "No speech service found on this device. Tap Voice Clip or System Voice below."
            )
            return
        }

        // Always start from a clean recognizer if previous session errored or hung
        runCatching { recognizer?.cancel() }
        if (recognizer == null) {
            runCatching {
                recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).also { sr ->
                    sr.setRecognitionListener(listener)
                }
            }.onFailure { err ->
                Log.e(TAG, "Failed to create SpeechRecognizer", err)
                if (onAudioClipCaptured != null) {
                    startAudioFallbackInternal()
                    return
                }
                _state.value = _state.value.copy(
                    isAvailable = false,
                    isListening = false,
                    shouldOfferSystemDialog = true,
                    errorText = "Speech service failed to start. Try System Voice or Voice Clip."
                )
                return
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 400L)
        }

        peakRmsSeen = 0f
        _state.value = _state.value.copy(
            isAvailable = true,
            isListening = true,
            isRecordingAudioFallback = false,
            rmsDb = 0f,
            partialText = "",
            errorText = null,
            lastErrorCode = null,
            shouldOfferSystemDialog = false,
        )

        runCatching {
            recognizer?.startListening(intent)
        }.onFailure { err ->
            Log.e(TAG, "startListening failed", err)
            recreateRecognizer()
            if (onAudioClipCaptured != null) {
                startAudioFallbackInternal()
            } else {
                _state.value = _state.value.copy(
                    isListening = false,
                    shouldOfferSystemDialog = true,
                    errorText = err.localizedMessage ?: "Could not start microphone."
                )
            }
        }
    }

    fun startAudioFallback() {
        manuallyStopped = false
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.post {
            stopSpeaking()
            runCatching { recognizer?.cancel() }
            startAudioFallbackInternal()
        }
    }

    private fun startAudioFallbackInternal() {
        stopAudioFallbackInternal(deliver = false)
        try {
            val outFile = File(appContext.cacheDir, "vox_cmd_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            peakAmplitude = 0
            recordingStartedAtMs = System.currentTimeMillis()
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(48000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            recordingFile = outFile
            _state.value = _state.value.copy(
                isListening = true,
                isRecordingAudioFallback = true,
                detectedAudioEnergy = false,
                partialText = "Recording voice… tap Stop when done",
                errorText = null,
                shouldOfferSystemDialog = false,
                rmsDb = 0.08f,
            )
            // Poll real amplitude for live orb bounce and silence detection
            mainHandler.post(amplitudePollRunnable)
        } catch (e: Exception) {
            Log.e(TAG, "MediaRecorder fallback failed", e)
            _state.value = _state.value.copy(
                isListening = false,
                isRecordingAudioFallback = false,
                shouldOfferSystemDialog = true,
                errorText = "Microphone recording unavailable: ${e.localizedMessage ?: "Check mic permission."}"
            )
        }
    }

    private val amplitudePollRunnable = object : Runnable {
        override fun run() {
            val rec = mediaRecorder ?: return
            if (!_state.value.isRecordingAudioFallback) return
            val amp = runCatching { rec.maxAmplitude }.getOrDefault(0)
            if (amp > peakAmplitude) peakAmplitude = amp
            val norm = (amp / 14000f).coerceIn(0.05f, 1f)
            _state.value = _state.value.copy(
                rmsDb = norm,
                detectedAudioEnergy = peakAmplitude > 450,
                partialText = if (peakAmplitude > 450) {
                    "Hearing your voice… tap Stop to run"
                } else {
                    "Waiting for mic audio… speak clearly"
                },
            )
            mainHandler.postDelayed(this, 100L)
        }
    }

    fun stopListening() {
        manuallyStopped = true
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.post {
            if (_state.value.isRecordingAudioFallback) {
                stopAudioFallbackInternal(deliver = true)
            } else {
                runCatching { recognizer?.stopListening() }
                _state.value = _state.value.copy(isListening = false, rmsDb = 0f)
            }
        }
    }

    private fun stopAudioFallbackInternal(deliver: Boolean) {
        mainHandler.removeCallbacks(amplitudePollRunnable)
        val rec = mediaRecorder
        val file = recordingFile
        mediaRecorder = null
        recordingFile = null

        var bytes: ByteArray? = null
        if (rec != null) {
            runCatching {
                rec.stop()
            }.onFailure {
                Log.w(TAG, "Recorder stop warning", it)
            }
            runCatching { rec.release() }
        }

        if (deliver && file != null && file.exists()) {
            runCatching {
                bytes = file.readBytes()
            }
        }
        runCatching { file?.delete() }

        val durationMs = System.currentTimeMillis() - recordingStartedAtMs
        val recordedPeak = peakAmplitude
        peakAmplitude = 0

        _state.value = _state.value.copy(
            isListening = false,
            isRecordingAudioFallback = false,
            detectedAudioEnergy = false,
            rmsDb = 0f,
            partialText = "",
        )

        val captured = bytes
        if (deliver && captured != null) {
            when {
                durationMs < 500L || captured.size <= 512 -> {
                    _state.value = _state.value.copy(
                        errorText = "Recording was too short. Tap Voice Clip, speak your command, then tap Stop."
                    )
                }
                recordedPeak < 250 -> {
                    _state.value = _state.value.copy(
                        shouldOfferSystemDialog = true,
                        errorText = "No mic audio reached the app. If you're testing inside the browser preview, your phone mic isn't forwarded to the cloud emulator—export the APK onto your phone to speak, or type a command below."
                    )
                }
                else -> {
                    onAudioClipCaptured?.invoke(captured, "audio/mp4")
                }
            }
        }
    }

    private fun recreateRecognizer() {
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    fun clearError() {
        _state.value = _state.value.copy(errorText = null, lastErrorCode = null)
    }

    fun release() {
        manuallyStopped = true
        mainHandler.removeCallbacksAndMessages(null)
        stopAudioFallbackInternal(deliver = false)
        recreateRecognizer()
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        ttsReady = false
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            consecutiveErrors = 0
            _state.value = _state.value.copy(
                isListening = true,
                errorText = null,
                lastErrorCode = null,
                partialText = "",
            )
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            if (normalized > peakRmsSeen) peakRmsSeen = normalized
            _state.value = _state.value.copy(rmsDb = normalized)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _state.value = _state.value.copy(isListening = false, rmsDb = 0f)
        }

        override fun onError(error: Int) {
            Log.w(TAG, "SpeechRecognizer error code=$error (continuous=$continuousEnabled peakRms=$peakRmsSeen)")
            consecutiveErrors += 1
            val shouldRecreate = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_SERVER
            if (shouldRecreate) {
                recreateRecognizer()
            }

            val receivedNoAudio = peakRmsSeen < 0.05f
            val message = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    if (receivedNoAudio) {
                        "No mic audio reached the app. Browser preview emulators don't forward your phone mic—install the APK on your phone to speak, or type a command below."
                    } else if (error == SpeechRecognizer.ERROR_NO_MATCH) {
                        "Didn't catch that. Tap the mic to speak again."
                    } else {
                        "Listening timed out before speech started."
                    }
                }
                SpeechRecognizer.ERROR_AUDIO -> "No microphone audio received. Install the APK on a real phone to speak, or type below."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "Network error in speech service. Try Voice Clip or type below."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    "Microphone permission denied. Allow mic access to talk."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    "Speech service was busy and has been reset. Tap to retry."
                SpeechRecognizer.ERROR_CLIENT ->
                    "Device speech engine reset. Tap Voice Clip or System Voice below."
                SpeechRecognizer.ERROR_SERVER ->
                    "Speech server unavailable. Try Voice Clip or System Voice below."
                else -> "Voice listener stopped (code $error). Try Voice Clip below."
            }

            val offerFallback = error in listOf(
                SpeechRecognizer.ERROR_CLIENT,
                SpeechRecognizer.ERROR_SERVER,
                SpeechRecognizer.ERROR_AUDIO,
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            )

            _state.value = _state.value.copy(
                isListening = false,
                rmsDb = 0f,
                errorText = if (continuousEnabled && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) null else message,
                lastErrorCode = error,
                shouldOfferSystemDialog = offerFallback,
            )

            // Keep listening automatically in continuous hidden pilot mode on normal silence/no-match
            if (continuousEnabled && !manuallyStopped && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && consecutiveErrors < 20) {
                val delay = if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    RESTART_DELAY_MS
                } else {
                    1800L
                }
                mainHandler.postDelayed(restartRunnable, delay)
            }
        }

        override fun onResults(results: Bundle?) {
            consecutiveErrors = 0
            val best = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            _state.value = _state.value.copy(
                isListening = false,
                rmsDb = 0f,
                partialText = best,
                errorText = null,
                lastErrorCode = null,
            )
            if (best.isNotEmpty()) {
                onFinalTranscript(best)
            }
            if (continuousEnabled && !manuallyStopped) {
                mainHandler.postDelayed(restartRunnable, 900L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val snippet = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            if (snippet.isNotBlank()) {
                _state.value = _state.value.copy(partialText = snippet)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
