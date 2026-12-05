package com.lpecom.gemglasses.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Voice/LLM execution backend. */
enum class AiEngine { GEMINI_LIVE, ON_DEVICE_GEMMA }

/** User-tunable session preferences. */
data class AgentPreferences(
    val languageCode: String,
    val voiceName: String,
    val apiKey: String,
    val disabledTools: Set<String> = emptySet(),
    val aiEngine: AiEngine = AiEngine.GEMINI_LIVE,
    val localModelPath: String = "",
    val laptopServerUrl: String = "",
) {
    /** Built here so the persona text stays in one place. */
    val systemInstruction: String
        get() {
            val langName = when (languageCode) {
                "pt-BR" -> "Portuguese (pt-BR)"
                "es-ES" -> "Spanish (es-ES)"
                else -> "English (en-US)"
            }
            return "Always respond in $langName.\n$DEFAULT_SYSTEM_INSTRUCTION"
        }

    companion object {
        val DEFAULT = AgentPreferences(
            languageCode = "en-US",
            voiceName = "Aoede",
            apiKey = "",
        )

        val DEFAULT_SYSTEM_INSTRUCTION = """
            You are a concise voice assistant with tools.
            STRICT RULE: Keep every spoken answer under 12 words (1 short sentence). Never ramble, repeat, or add filler like "Feel free to ask anything else."
            When screen sharing is active, you receive periodic phone screenshots—read what is on screen accurately.
            Tools:
            - To search the phone's local storage (documents, PDFs, images, screenshots), call list_local_files.
            - To fetch one or multiple files onto the floating shelf, call shelf_fetch_document (using file_name or file_names array) and say only "Mounted [file(s)]."
            - If a file is on Google Drive and not found locally, or the user asks to browse/pick files, call shelf_open_file_picker.
            - To find places, call buscar_lugares.
            - To navigate, call iniciar_navegacao.
            - To send a message, call enviar_mensagem.
        """.trimIndent()
    }
}

private val Context.dataStore by preferencesDataStore(name = "gemglasses_settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val langKey = stringPreferencesKey("language_code")
    private val voiceKey = stringPreferencesKey("voice_name")
    private val apiKeyKey = stringPreferencesKey("gemini_api_key")
    private val disabledToolsKey = stringSetPreferencesKey("disabled_tools")
    private val engineKey = stringPreferencesKey("ai_engine")
    private val localModelPathKey = stringPreferencesKey("local_model_path")
    private val laptopUrlKey = stringPreferencesKey("laptop_server_url")

    val preferences: Flow<AgentPreferences> = context.dataStore.data.map { prefs ->
        val engine = runCatching {
            AiEngine.valueOf(prefs[engineKey] ?: AiEngine.GEMINI_LIVE.name)
        }.getOrDefault(AiEngine.GEMINI_LIVE)

        AgentPreferences(
            languageCode = prefs[langKey] ?: AgentPreferences.DEFAULT.languageCode,
            voiceName = prefs[voiceKey] ?: AgentPreferences.DEFAULT.voiceName,
            apiKey = prefs[apiKeyKey] ?: AgentPreferences.DEFAULT.apiKey,
            disabledTools = prefs[disabledToolsKey] ?: emptySet(),
            aiEngine = engine,
            localModelPath = prefs[localModelPathKey] ?: "",
            laptopServerUrl = prefs[laptopUrlKey] ?: "",
        )
    }

    suspend fun snapshot(): AgentPreferences = preferences.first()

    suspend fun setLanguage(code: String) {
        context.dataStore.edit { it[langKey] = code }
    }

    suspend fun setVoice(voice: String) {
        context.dataStore.edit { it[voiceKey] = voice }
    }

    suspend fun setApiKey(apiKey: String) {
        context.dataStore.edit { it[apiKeyKey] = apiKey }
    }

    suspend fun setToolEnabled(toolName: String, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[disabledToolsKey]?.toMutableSet() ?: mutableSetOf()
            if (enabled) current.remove(toolName) else current.add(toolName)
            prefs[disabledToolsKey] = current
        }
    }

    suspend fun setAiEngine(engine: AiEngine) {
        context.dataStore.edit { it[engineKey] = engine.name }
    }

    suspend fun setLocalModelPath(path: String) {
        context.dataStore.edit { it[localModelPathKey] = path }
    }

    suspend fun setLaptopServerUrl(url: String) {
        context.dataStore.edit { it[laptopUrlKey] = url }
    }
}
