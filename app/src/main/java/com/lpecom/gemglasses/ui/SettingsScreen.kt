package com.lpecom.gemglasses.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lpecom.gemglasses.R
import com.lpecom.gemglasses.settings.AiEngine

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: AgentViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val googleUser by viewModel.googleUser.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val consentIntent by viewModel.consentIntent.collectAsStateWithLifecycle()
    val availableModels by viewModel.availableModels.collectAsStateWithLifecycle()
    val laptopHealth by viewModel.laptopHealth.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()

    val modelPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importLocalModel(uri) }

    val signInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result -> viewModel.onGoogleSignInResult(result.data) }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.clearConsentIntent() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Text("Settings & Tools", style = MaterialTheme.typography.titleLarge)

        Setting(title = "AI Engine Mode") {
            FilterChip(
                selected = prefs.aiEngine == AiEngine.GEMINI_LIVE,
                onClick = { viewModel.setAiEngine(AiEngine.GEMINI_LIVE) },
                label = { Text("Cloud: Gemini Live") },
            )
            FilterChip(
                selected = prefs.aiEngine == AiEngine.ON_DEVICE_GEMMA,
                onClick = { viewModel.setAiEngine(AiEngine.ON_DEVICE_GEMMA) },
                label = { Text("Offline: Gemma + Laptop") },
            )
        }

        if (prefs.aiEngine == AiEngine.ON_DEVICE_GEMMA) {
            Setting(title = "Offline Gemma Model Switch") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF131826),
                    border = BorderStroke(1.dp, Color(0xFF283145)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (availableModels.isEmpty()) {
                            Text(
                                text = "No .task or .bin model found. Copy-paste a MediaPipe Gemma model (e.g. gemma3-1b-it-int4.task) into Downloads or import one below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFCD34D),
                            )
                        } else {
                            availableModels.forEach { model ->
                                val selected = prefs.localModelPath == model.path ||
                                    (prefs.localModelPath.isBlank() && availableModels.firstOrNull()?.path == model.path)
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.setLocalModelPath(model.path) },
                                    label = { Text("${model.name} (${model.sizeMb} MB)") },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Import Model File")
                            }
                            OutlinedButton(onClick = viewModel::refreshLocalModels) {
                                Text("Scan")
                            }
                        }

                        OutlinedTextField(
                            value = prefs.laptopServerUrl,
                            onValueChange = viewModel::setLaptopServerUrl,
                            label = { Text("Laptop qwen_agent URL (Optional)") },
                            placeholder = { Text("https://192.168.1.2:8080") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(onClick = viewModel::testLaptopConnection) {
                                Text("Test Laptop")
                            }
                            laptopHealth?.let { ok ->
                                Text(
                                    text = if (ok) "Connected" else "Unreachable",
                                    color = if (ok) Color(0xFF81C995) else Color(0xFFFCA5A5),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        Setting(title = "Gemini Live API Key") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = prefs.apiKey,
                    onValueChange = viewModel::setApiKey,
                    label = { Text("Paste Gemini API Key") },
                    placeholder = { Text("AIza... or AQ...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://aistudio.google.com/apikey"),
                            )
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_key),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Get Free Key")
                    }
                    OutlinedButton(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clipText = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                            if (!clipText.isNullOrEmpty()) viewModel.setApiKey(clipText)
                        },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_paste),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Paste")
                    }
                }
                Text(
                    "Free at aistudio.google.com — each friend can generate their own free key in 15 seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Setting(title = "Response Language") {
            LANGUAGES.forEach { (code, label) ->
                FilterChip(
                    selected = prefs.languageCode == code,
                    onClick = { viewModel.setLanguage(code) },
                    label = { Text(label) },
                )
            }
        }

        Setting(title = "Assistant Voice (Girl / Boy)") {
            VOICES.forEach { (id, label) ->
                FilterChip(
                    selected = prefs.voiceName == id,
                    onClick = { viewModel.setVoice(id) },
                    label = { Text(label) },
                )
            }
        }

        Setting(title = "Google Drive Voice Search (Optional OAuth)") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF131826),
                border = BorderStroke(1.dp, Color(0xFF283145)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (googleUser != null) {
                        Text(
                            text = googleUser?.displayName.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        Text(
                            text = "${googleUser?.email} • Google Drive linked",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF81C995),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.signOutGoogle()
                                    signInLauncher.launch(viewModel.googleSignInIntent())
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Switch Account")
                            }
                            OutlinedButton(onClick = viewModel::signOutGoogle) {
                                Text("Sign Out")
                            }
                        }
                    } else {
                        Text(
                            text = "Optional: link your Google Drive for hands-free Drive search (requires Cloud OAuth Client ID).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = { signInLauncher.launch(viewModel.googleSignInIntent()) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Link Google Drive (OAuth)")
                        }
                    }

                    consentIntent?.let { intent ->
                        Button(
                            onClick = { consentLauncher.launch(intent) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                        ) {
                            Text("Grant Drive Consent")
                        }
                    }

                    authError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFCA5A5),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Setting(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

private val LANGUAGES = listOf(
    "en-US" to "English",
    "pt-BR" to "Português",
    "es-ES" to "Español",
)

private val VOICES = listOf(
    "Aoede" to "Aoede (Girl)",
    "Kore" to "Kore (Girl)",
    "Leda" to "Leda (Girl)",
    "Zephyr" to "Zephyr (Girl)",
    "Puck" to "Puck (Boy)",
    "Charon" to "Charon (Boy)",
    "Fenrir" to "Fenrir (Boy)",
)
