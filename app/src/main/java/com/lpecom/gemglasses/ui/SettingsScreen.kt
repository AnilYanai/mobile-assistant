package com.lpecom.gemglasses.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: AgentViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val googleUser by viewModel.googleUser.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val consentIntent by viewModel.consentIntent.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()

    val signInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onGoogleSignInResult(result.data)
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.clearConsentIntent()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text("Settings & Accounts", style = MaterialTheme.typography.titleLarge)

        Setting(title = "Google Account (OAuth 2.0)") {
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
                            text = "${googleUser?.email} • Gemini + Google Drive connected",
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
                            OutlinedButton(
                                onClick = viewModel::signOutGoogle,
                            ) {
                                Text("Sign Out")
                            }
                        }
                    } else {
                        Text(
                            text = "Sign in with any authorized Google account to use Gemini Live and your own Google Drive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { signInLauncher.launch(viewModel.googleSignInIntent()) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Sign in with Google")
                        }
                    }

                    consentIntent?.let { intent ->
                        Button(
                            onClick = { consentLauncher.launch(intent) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                        ) {
                            Text("Grant Gemini & Drive Consent")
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

        Setting(title = "Gemini API Key (Optional Fallback)") {
            OutlinedTextField(
                value = prefs.apiKey,
                onValueChange = viewModel::setApiKey,
                label = { Text("Paste Gemini API Key") },
                placeholder = { Text("AIza... or AQ...") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Text(
                "Used only if not signed in via Google OAuth.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Setting(title = "Floating Shelf Tool Test") {
            Button(
                onClick = viewModel::testShelf,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                ),
            ) {
                Text("Test Floating Draggable Shelf Now")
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

        Text(
            "Privacy: Chats stay on device. OAuth connects straight to Google Gemini Live & Drive.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
