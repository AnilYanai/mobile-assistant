package com.lpecom.gemglasses.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lpecom.gemglasses.agent.AgentController
import com.lpecom.gemglasses.agent.AgentStatus
import com.lpecom.gemglasses.auth.GoogleAuthManager
import com.lpecom.gemglasses.auth.GoogleUser
import com.lpecom.gemglasses.glasses.GlassesDevice
import com.lpecom.gemglasses.glasses.GlassesManager
import com.lpecom.gemglasses.glasses.RegistrationState
import com.lpecom.gemglasses.local.LaptopAgentClient
import com.lpecom.gemglasses.local.LocalModelCatalog
import com.lpecom.gemglasses.local.LocalModelFile
import com.lpecom.gemglasses.service.AgentForegroundService
import com.lpecom.gemglasses.settings.AgentPreferences
import com.lpecom.gemglasses.settings.AiEngine
import com.lpecom.gemglasses.settings.SettingsRepository
import com.lpecom.gemglasses.shelf.ShelfOverlayManager
import com.lpecom.gemglasses.state.ChatThread
import com.lpecom.gemglasses.state.CitedPlace
import com.lpecom.gemglasses.state.ConversationStore
import com.lpecom.gemglasses.state.TranscriptEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Bridges the Compose UI to the [AgentController] and shared state. Holds no
 * business logic — it starts/stops the session (and the foreground service that
 * keeps it alive) and re-exposes flows the screens observe.
 */
@HiltViewModel
class AgentViewModel @Inject constructor(
    application: Application,
    private val controller: AgentController,
    private val glassesManager: GlassesManager,
    private val conversation: ConversationStore,
    private val settings: SettingsRepository,
    private val shelfOverlay: ShelfOverlayManager,
    private val auth: GoogleAuthManager,
    private val modelCatalog: LocalModelCatalog,
    private val laptopClient: LaptopAgentClient,
) : AndroidViewModel(application) {

    private val _availableModels = MutableStateFlow<List<LocalModelFile>>(emptyList())
    val availableModels: StateFlow<List<LocalModelFile>> = _availableModels

    private val _laptopHealth = MutableStateFlow<Boolean?>(null)
    val laptopHealth: StateFlow<Boolean?> = _laptopHealth

    init {
        refreshLocalModels()
    }

    val status: StateFlow<AgentStatus> = controller.status
    val speakerOn: StateFlow<Boolean> = controller.speakerOn
    val isScreenSharing: StateFlow<Boolean> = controller.isScreenSharing
    val googleUser: StateFlow<GoogleUser?> = auth.user
    val authError: StateFlow<String?> = auth.authError
    val consentIntent: StateFlow<Intent?> = auth.consentRecoveryIntent

    val registration: StateFlow<RegistrationState> =
        glassesManager.registrationState.stateInDefault(RegistrationState.UNKNOWN)

    val devices: StateFlow<List<GlassesDevice>> =
        glassesManager.devices.stateInDefault(emptyList())

    val transcript: StateFlow<List<TranscriptEntry>> =
        conversation.entries.stateInDefault(emptyList())

    val threads: StateFlow<List<ChatThread>> =
        conversation.threads.stateInDefault(emptyList())

    val activeThreadId: StateFlow<String> =
        conversation.activeThreadId.stateInDefault("")

    val places: StateFlow<List<CitedPlace>> =
        conversation.places.stateInDefault(emptyList())

    val preferences: StateFlow<AgentPreferences> =
        settings.preferences.stateInDefault(AgentPreferences.DEFAULT)

    /** Starts the assistant. Caller must have RECORD_AUDIO granted. */
    fun startSession() {
        val app = getApplication<Application>()
        conversation.prepareForSession()
        AgentForegroundService.start(app)
        controller.start()
    }

    fun startNewChat() = conversation.startNewThread()
    fun selectChat(id: String) = conversation.selectThread(id)
    fun deleteChat(id: String) = conversation.deleteThread(id)
    fun deleteAllChats() = conversation.deleteAllThreads()

    fun stopSession() {
        controller.stop()
        AgentForegroundService.stop(getApplication())
    }

    fun registerGlasses() = glassesManager.startRegistration()

    fun toggleSpeaker() = controller.toggleSpeaker()
    fun toggleScreenShare() = controller.toggleScreenShare()

    fun setLanguage(code: String) = viewModelScope.launch { settings.setLanguage(code) }
    fun setVoice(voice: String) = viewModelScope.launch { settings.setVoice(voice) }
    fun setApiKey(key: String) = viewModelScope.launch { settings.setApiKey(key) }
    fun setExtensionEnabled(toolName: String, enabled: Boolean) = viewModelScope.launch {
        settings.setToolEnabled(toolName, enabled)
    }

    fun setAiEngine(engine: AiEngine) = viewModelScope.launch { settings.setAiEngine(engine) }
    fun setLocalModelPath(path: String) = viewModelScope.launch { settings.setLocalModelPath(path) }
    fun setLaptopServerUrl(url: String) = viewModelScope.launch {
        _laptopHealth.value = null
        settings.setLaptopServerUrl(url)
    }

    fun refreshLocalModels() = viewModelScope.launch {
        _availableModels.value = modelCatalog.scanAvailableModels()
    }

    fun importLocalModel(uri: Uri) = viewModelScope.launch {
        val imported = modelCatalog.importFromUri(uri) ?: return@launch
        settings.setLocalModelPath(imported.path)
        _availableModels.value = modelCatalog.scanAvailableModels()
    }

    fun testLaptopConnection() = viewModelScope.launch {
        _laptopHealth.value = laptopClient.checkHealth(settings.snapshot().laptopServerUrl)
    }

    fun googleSignInIntent(): Intent = auth.signInIntent()
    fun onGoogleSignInResult(data: Intent?) = auth.handleSignInResult(data)
    fun signOutGoogle() = auth.signOut()
    fun clearConsentIntent() = auth.clearConsentIntent()

    fun toggleVoiceGender() = viewModelScope.launch {
        val current = settings.snapshot().voiceName
        val isGirl = current in setOf("Aoede", "Kore", "Leda", "Zephyr")
        settings.setVoice(if (isGirl) "Puck" else "Aoede")
    }

    fun testShelf() {
        viewModelScope.launch {
            val f1 = shelfOverlay.prepareFile("Quarterly_Tax_Report.pdf", null)
            val f2 = shelfOverlay.prepareFile("Resume_Sample.pdf", null)
            shelfOverlay.showFiles(listOf(f1, f2), append = false)
        }
    }

    fun mountPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch { shelfOverlay.mountContentUris(uris) }
    }

    private fun <T> kotlinx.coroutines.flow.Flow<T>.stateInDefault(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)
}
