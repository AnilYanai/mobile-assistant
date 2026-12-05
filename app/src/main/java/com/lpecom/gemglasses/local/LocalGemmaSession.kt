package com.lpecom.gemglasses.local

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.lpecom.gemglasses.gemini.ToolRegistry
import com.lpecom.gemglasses.gemini.protocol.FunctionCall
import com.lpecom.gemglasses.settings.AgentPreferences
import com.lpecom.gemglasses.state.ConversationStore
import com.lpecom.gemglasses.state.TranscriptEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline on-device Gemma pipeline:
 * Android `SpeechRecognizer` -> MediaPipe `LlmInference` -> `ToolRegistry` / `LaptopAgentClient` -> Android `TextToSpeech`.
 */
@Singleton
class LocalGemmaSession @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelCatalog: LocalModelCatalog,
    private val toolRegistry: ToolRegistry,
    private val laptopClient: LaptopAgentClient,
    private val conversation: ConversationStore,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    private var llm: LlmInference? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var sessionScope: CoroutineScope? = null
    private var activePrefs: AgentPreferences = AgentPreferences.DEFAULT

    @Volatile private var active = false
    @Volatile private var isSpeaking = false
    @Volatile private var currentTurnJob: Job? = null

    private var onReadyCallback: (() -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null

    fun start(
        scope: CoroutineScope,
        prefs: AgentPreferences,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (active) return
        active = true
        sessionScope = scope
        activePrefs = prefs
        onReadyCallback = onReady
        onErrorCallback = onError

        initTts(prefs.languageCode)

        scope.launch(Dispatchers.IO) {
            val resolvedPath = resolveModelPath(prefs.localModelPath)
            if (resolvedPath == null) {
                val msg = "No offline Gemma model found. Copy a .task/.bin model to Downloads or select one in Settings."
                conversation.note(msg)
                withContext(Dispatchers.Main) {
                    onError(msg)
                }
                stop()
                return@launch
            }

            try {
                conversation.note("Loading offline model: ${File(resolvedPath).name}…")
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(resolvedPath)
                    .setMaxTokens(512)
                    .build()
                llm = LlmInference.createFromOptions(context, options)
                Log.i(TAG, "Offline Gemma loaded: $resolvedPath")
                withContext(Dispatchers.Main) {
                    if (!active) return@withContext
                    onReadyCallback?.invoke()
                    startListening()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load MediaPipe model", e)
                val msg = "Model load failed: ${e.message ?: "unsupported format"}"
                conversation.note(msg)
                withContext(Dispatchers.Main) { onError(msg) }
                stop()
            }
        }
    }

    fun stop() {
        active = false
        currentTurnJob?.cancel()
        currentTurnJob = null
        mainHandler.post {
            runCatching { speechRecognizer?.cancel(); speechRecognizer?.destroy() }
            speechRecognizer = null
            runCatching { tts?.stop(); tts?.shutdown() }
            tts = null
        }
        val modelRef = llm
        llm = null
        if (modelRef != null) {
            Thread { runCatching { modelRef.close() } }.start()
        }
        sessionScope = null
    }

    private suspend fun resolveModelPath(configuredPath: String): String? {
        if (configuredPath.isNotBlank() && File(configuredPath).exists()) {
            return configuredPath
        }
        return modelCatalog.scanAvailableModels().firstOrNull()?.path
    }

    private fun initTts(languageCode: String) {
        mainHandler.post {
            tts = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val locale = Locale.forLanguageTag(languageCode)
                    tts?.language = locale
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            isSpeaking = true
                        }

                        override fun onDone(utteranceId: String?) {
                            isSpeaking = false
                            if (active) mainHandler.post { startListening() }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            isSpeaking = false
                            if (active) mainHandler.post { startListening() }
                        }
                    })
                }
            }
        }
    }

    private fun startListening() {
        if (!active || isSpeaking) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onErrorCallback?.invoke("Speech recognition unavailable on this device.")
            return
        }

        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit

                    override fun onError(error: Int) {
                        if (!active || isSpeaking) return
                        mainHandler.postDelayed({ startListening() }, 350L)
                    }

                    override fun onResults(results: Bundle?) {
                        val spoken = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                        if (!spoken.isNullOrEmpty() && active) {
                            handleUserUtterance(spoken)
                        } else if (active && !isSpeaking) {
                            mainHandler.postDelayed({ startListening() }, 250L)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activePrefs.languageCode)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { speechRecognizer?.startListening(intent) }
    }

    private fun handleUserUtterance(userText: String) {
        conversation.appendTranscript(userText, TranscriptEntry.Speaker.USER)
        currentTurnJob?.cancel()
        currentTurnJob = sessionScope?.launch(Dispatchers.IO) {
            val reply = runAgentTurn(userText)
            if (!active) return@launch
            conversation.appendTranscript(reply, TranscriptEntry.Speaker.ASSISTANT)
            speakReply(reply)
        }
    }

    private suspend fun runAgentTurn(userText: String): String {
        val model = llm ?: return "Offline model is not loaded."
        val history = conversation.entries.value
            .filter { it.speaker != TranscriptEntry.Speaker.SYSTEM }
            .takeLast(4)
            .joinToString("\n") { entry ->
                val who = if (entry.speaker == TranscriptEntry.Speaker.USER) "User" else "Assistant"
                "$who: ${entry.text}"
            }

        val prompt = buildString {
            appendLine("You are Shelf Copilot, a concise offline voice assistant.")
            appendLine("Reply in 1 short sentence (max 15 words).")
            appendLine("If an action is needed, output ONLY ONE tag:")
            appendLine("[SHELF: filename] -> mount a PDF/image/doc on floating shelf")
            appendLine("[FILES: query] -> search local files on phone")
            appendLine("[PICKER] -> open Google Drive / phone file picker")
            appendLine("[NAV: destination] -> start GPS navigation")
            appendLine("[MAPS: query] -> search nearby places")
            appendLine("[LAPTOP: task] -> send coding, web search, or deep reasoning task to laptop server")
            appendLine()
            appendLine(history)
            appendLine("Assistant:")
        }

        val raw = runCatching { model.generateResponse(prompt)?.trim().orEmpty() }
            .getOrElse { "Error generating response." }

        return dispatchTagsIfPresent(raw)
    }

    private suspend fun dispatchTagsIfPresent(raw: String): String {
        val disabled = activePrefs.disabledTools

        TAG_SHELF.find(raw)?.let { m ->
            val fileName = m.groupValues[1].trim()
            if ("shelf_fetch_document" !in disabled && fileName.isNotEmpty()) {
                toolRegistry.dispatch(
                    FunctionCall(
                        name = "shelf_fetch_document",
                        args = buildJsonObject { put("file_name", fileName) },
                    ),
                )
                return "Mounted $fileName on your shelf."
            }
        }

        TAG_FILES.find(raw)?.let { m ->
            val q = m.groupValues[1].trim().ifEmpty { "recent" }
            if ("list_local_files" !in disabled) {
                val res = toolRegistry.dispatch(
                    FunctionCall(
                        name = "list_local_files",
                        args = buildJsonObject { put("query", q) },
                    ),
                )
                val files = res.response["files"]?.jsonArray?.take(3)
                    ?.joinToString(", ") { it.jsonPrimitive.content }
                    .orEmpty()
                return if (files.isNotEmpty()) "Found: $files." else "No matching files found."
            }
        }

        if (TAG_PICKER.containsMatchIn(raw) && "shelf_open_file_picker" !in disabled) {
            toolRegistry.dispatch(FunctionCall(name = "shelf_open_file_picker"))
            return "Opened the Drive and file picker."
        }

        TAG_NAV.find(raw)?.let { m ->
            val dest = m.groupValues[1].trim()
            if ("iniciar_navegacao" !in disabled && dest.isNotEmpty()) {
                toolRegistry.dispatch(
                    FunctionCall(
                        name = "iniciar_navegacao",
                        args = buildJsonObject { put("destino", dest) },
                    ),
                )
                return "Starting navigation to $dest."
            }
        }

        TAG_MAPS.find(raw)?.let { m ->
            val q = m.groupValues[1].trim()
            if ("buscar_lugares" !in disabled && q.isNotEmpty()) {
                val res = toolRegistry.dispatch(
                    FunctionCall(
                        name = "buscar_lugares",
                        args = buildJsonObject { put("consulta", q) },
                    ),
                )
                return res.response["resumo"]?.jsonPrimitive?.content ?: "Checked nearby places."
            }
        }

        TAG_LAPTOP.find(raw)?.let { m ->
            val task = m.groupValues[1].trim()
            if (task.isNotEmpty()) {
                conversation.note("Escalated to laptop qwen_agent…")
                return laptopClient.askLaptop(activePrefs.laptopServerUrl, task)
            }
        }

        return raw.replace(Regex("\\[[A-Z]+:.*?\\]|\\[PICKER\\]"), "").trim()
            .ifEmpty { "Done." }
    }

    private fun speakReply(text: String) {
        val engine = tts
        if (engine == null) {
            if (active) mainHandler.post { startListening() }
            return
        }
        isSpeaking = true
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }
    }

    private companion object {
        const val TAG = "LocalGemmaSession"
        val TAG_SHELF = Regex("\\[SHELF:\\s*(.+?)\\]", RegexOption.IGNORE_CASE)
        val TAG_FILES = Regex("\\[FILES:\\s*(.+?)\\]", RegexOption.IGNORE_CASE)
        val TAG_PICKER = Regex("\\[PICKER\\]", RegexOption.IGNORE_CASE)
        val TAG_NAV = Regex("\\[NAV:\\s*(.+?)\\]", RegexOption.IGNORE_CASE)
        val TAG_MAPS = Regex("\\[MAPS:\\s*(.+?)\\]", RegexOption.IGNORE_CASE)
        val TAG_LAPTOP = Regex("\\[LAPTOP:\\s*(.+?)\\]", RegexOption.IGNORE_CASE)
    }
}
