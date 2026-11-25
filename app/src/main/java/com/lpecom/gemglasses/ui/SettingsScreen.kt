package com.lpecom.gemglasses.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text("Settings & Tools", style = MaterialTheme.typography.titleLarge)

        Setting(title = "Gemini API Key (Google AI Studio)") {
            OutlinedTextField(
                value = prefs.apiKey,
                onValueChange = viewModel::setApiKey,
                label = { Text("Paste your Gemini API Key") },
                placeholder = { Text("AIzaSy...") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Text(
                "Free at aistudio.google.com. Connects directly to Google's official Gemini Live WebSocket with zero servers.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Setting(title = "Floating Shelf Tool Test") {
            Button(
                onClick = viewModel::testShelf,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary
                )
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
            "Privacy: Transcripts stay on device. The connection uses encrypted wss:// straight to Google Gemini Live.",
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
