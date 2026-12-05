package com.lpecom.gemglasses.agent

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.annotation.RequiresPermission
import com.lpecom.gemglasses.audio.BluetoothAudioRouter
import com.lpecom.gemglasses.audio.MicStreamer
import com.lpecom.gemglasses.audio.SpeakerSink
import com.lpecom.gemglasses.gemini.SessionConfig
import com.lpecom.gemglasses.gemini.SessionEvent
import com.lpecom.gemglasses.gemini.SessionKeeper
import com.lpecom.gemglasses.gemini.ToolRegistry
import com.lpecom.gemglasses.glasses.GlassesCameraSource
import com.lpecom.gemglasses.glasses.GlassesManager
import com.lpecom.gemglasses.local.LocalGemmaSession
import com.lpecom.gemglasses.service.AgentForegroundService
import com.lpecom.gemglasses.settings.AiEngine
import com.lpecom.gemglasses.settings.SettingsRepository
import com.lpecom.gemglasses.shelf.AssistantOverlayManager
import com.lpecom.gemglasses.shelf.PickFilesActivity
import com.lpecom.gemglasses.shelf.ScreenCaptureService
import com.lpecom.gemglasses.shelf.ScreenSharePermissionActivity
import com.lpecom.gemglasses.state.ConversationStore
import com.lpecom.gemglasses.state.TranscriptEntry
import com.lpecom.gemglasses.tools.VisionBridge
import com.lpecom.gemglasses.tools.VisionController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Coarse lifecycle of the assistant, surfaced to the UI. */
enum class AgentStatus { IDLE, CONNECTING, LISTENING, RECONNECTING, ERROR }

/**
 * The conductor. Owns the running assistant session: it routes Bluetooth audio,
 * opens playback, starts the [SessionKeeper], pumps the mic into the socket,
 * and reacts to every [SessionEvent] — playing audio, updating the transcript,
 * flushing on barge-in, and dispatching tool calls. It also serves vision
 * bursts requested by the `capturar_visao` tool.
 */
@Singleton
class AgentController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionKeeper: SessionKeeper,
    private val toolRegistry: ToolRegistry,
    private val micStreamer: MicStreamer,
    private val speaker: SpeakerSink,
    private val router: BluetoothAudioRouter,
    private val cameraSource: GlassesCameraSource,
    private val glassesManager: GlassesManager,
    private val conversation: ConversationStore,
    private val settings: SettingsRepository,
    private val visionBridge: VisionBridge,
    private val assistantOverlay: AssistantOverlayManager,
    private val localGemma: LocalGemmaSession,
) : VisionController {

    private val scope = CoroutineScope(SupervisorJob())
    private var eventJob: Job? = null
    private var micJob: Job? = null

    private val _status = MutableStateFlow(AgentStatus.IDLE)
    val status: StateFlow<AgentStatus> = _status

    val speakerOn: StateFlow<Boolean> = router.speakerOn
    val isScreenSharing: StateFlow<Boolean> = ScreenCaptureService.isSharing

    val running: Boolean get() = _status.value != AgentStatus.IDLE

    init {
        assistantOverlay.onStopClick = { stop() }
        assistantOverlay.onToggleSpeaker = { toggleSpeaker() }
        assistantOverlay.onToggleScreenShare = { toggleScreenShare() }
        assistantOverlay.onPickFiles = { PickFilesActivity.launch(context) }
    }

    fun toggleSpeaker() {
        router.setSpeakerphone(!router.speakerOn.value)
        syncOverlayControls()
    }

    fun toggleScreenShare() {
        if (ScreenCaptureService.isSharing.value) {
            ScreenCaptureService.stop(context)
        } else {
            ScreenSharePermissionActivity.launch(context)
        }
    }

    private fun syncOverlayControls() {
        assistantOverlay.setControlStates(
            speakerOn = router.speakerOn.value,
            screenSharing = ScreenCaptureService.isSharing.value,
        )
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start() {
        if (running) return
        _status.value = AgentStatus.CONNECTING
        assistantOverlay.show("Connecting…", "Starting assistant")
        syncOverlayControls()
        visionBridge.delegate = this

        scope.launch {
            ScreenCaptureService.isSharing.collect { syncOverlayControls() }
        }

        scope.launch {
            val prefs = settings.snapshot()
            if (prefs.aiEngine == AiEngine.ON_DEVICE_GEMMA) {
                localGemma.start(
                    scope = scope,
                    prefs = prefs,
                    onReady = {
                        _status.value = AgentStatus.LISTENING
                        assistantOverlay.update("Listening", "Offline Gemma Ready")
                    },
                    onError = {
                        _status.value = AgentStatus.ERROR
                        assistantOverlay.hide()
                    },
                )
            } else {
                router.routeToGlasses()
                speaker.open()
                eventJob = scope.launch { collectEvents() }
                micJob = scope.launch { pumpMic() }
                sessionKeeper.start(
                    scope,
                    SessionConfig(
                        systemInstruction = prefs.systemInstruction,
                        voiceName = prefs.voiceName,
                        languageCode = prefs.languageCode,
                        disabledTools = prefs.disabledTools,
                    ),
                )
            }
        }
    }

    fun stop() {
        if (ScreenCaptureService.isSharing.value) {
            ScreenCaptureService.stop(context)
        }
        localGemma.stop()
        sessionKeeper.stop()
        scope.coroutineContext.cancelChildren()
        eventJob = null
        micJob = null
        speaker.close()
        router.restore()
        visionBridge.delegate = null
        assistantOverlay.hide()
        AgentForegroundService.stop(context)
        _status.value = AgentStatus.IDLE
    }

    // VisionController: called by the capturar_visao tool.
    override fun startVisionBurst(durationMs: Long) {
        scope.launch {
            if (!glassesManager.ensureCameraPermission()) {
                conversation.note("Camera permission denied.")
                return@launch
            }
            conversation.note("👁️ Vision active")
            cameraSource.runBurst(durationMs) { jpeg -> sessionKeeper.sendFrame(jpeg) }
            conversation.note("Vision paused")
        }
    }

    private suspend fun collectEvents() {
        sessionKeeper.events.collect { event ->
            when (event) {
                is SessionEvent.Ready -> {
                    _status.value = AgentStatus.LISTENING
                    assistantOverlay.update("Listening", "Ask anything or say \"Fetch my PDF\"")
                }
                is SessionEvent.AudioChunk -> speaker.write(event.pcm)
                is SessionEvent.Interrupted -> speaker.flush()
                is SessionEvent.Transcript -> {
                    conversation.appendTranscript(
                        event.text,
                        if (event.fromUser) TranscriptEntry.Speaker.USER else TranscriptEntry.Speaker.ASSISTANT,
                    )
                    val fullTurnText = conversation.entries.value.lastOrNull()?.text ?: event.text
                    assistantOverlay.update(
                        if (event.fromUser) "You" else "Gemini",
                        fullTurnText,
                    )
                }
                is SessionEvent.ToolInvocation -> dispatchTools(event)
                is SessionEvent.ToolCancelled -> Log.i(TAG, "tool calls cancelled: ${event.ids}")
                is SessionEvent.GoingAway -> {
                    _status.value = AgentStatus.RECONNECTING
                    assistantOverlay.update("Reconnecting…", "Refreshing session")
                }
                is SessionEvent.TurnComplete -> Unit
                is SessionEvent.Closed -> if (event.error != null) {
                    _status.value = AgentStatus.RECONNECTING
                    assistantOverlay.update("Reconnecting…", event.error.message ?: "Network interrupted")
                }
            }
        }
    }

    private fun dispatchTools(event: SessionEvent.ToolInvocation) {
        scope.launch {
            val responses = event.calls.map { toolRegistry.dispatch(it) }
            sessionKeeper.sendToolResponses(responses)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun pumpMic() {
        micStreamer.stream().collect { chunk -> sessionKeeper.sendAudio(chunk) }
    }

    private companion object {
        const val TAG = "AgentController"
    }
}
