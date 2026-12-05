package com.lpecom.gemglasses.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lpecom.gemglasses.R

private data class ExtensionSpec(
    val toolName: String,
    val title: String,
    val description: String,
    val iconRes: Int,
)

private val EXTENSIONS = listOf(
    ExtensionSpec(
        toolName = "shelf_fetch_document",
        title = "Floating Document Shelf",
        description = "Mount PDFs, images & docs as sleek draggable pills over any app.",
        iconRes = R.drawable.ic_pdf_doc,
    ),
    ExtensionSpec(
        toolName = "list_local_files",
        title = "Local Storage Search",
        description = "Search Downloads, Documents, Pictures & Screenshots on your phone.",
        iconRes = R.drawable.ic_folder,
    ),
    ExtensionSpec(
        toolName = "shelf_open_file_picker",
        title = "Drive & System Picker",
        description = "Open Android's Google Drive & file picker by voice.",
        iconRes = R.drawable.ic_extension,
    ),
    ExtensionSpec(
        toolName = "buscar_lugares",
        title = "Google Maps Places",
        description = "Find real nearby restaurants, cafes & pharmacies.",
        iconRes = R.drawable.ic_gemini_sparkle,
    ),
    ExtensionSpec(
        toolName = "iniciar_navegacao",
        title = "GPS Navigation",
        description = "Launch turn-by-turn directions in Google Maps.",
        iconRes = R.drawable.ic_screen_share,
    ),
    ExtensionSpec(
        toolName = "enviar_mensagem",
        title = "SMS Message Draft",
        description = "Prepare text messages for manual confirmation.",
        iconRes = R.drawable.ic_chat,
    ),
)

/**
 * Dedicated Extensions tab where the user enables/disables Gemini Live tools
 * (including the Floating Document Shelf) and launches Shelf actions.
 */
@Composable
fun ExtensionsScreen(
    modifier: Modifier = Modifier,
    viewModel: AgentViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    val filePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> viewModel.mountPickedUris(uris) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Extensions",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Manage tools registered with Gemini Live. Changes apply on your next session start.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(EXTENSIONS, key = { it.toolName }) { ext ->
            val enabled = ext.toolName !in prefs.disabledTools
            ExtensionCard(
                spec = ext,
                enabled = enabled,
                onToggle = { viewModel.setExtensionEnabled(ext.toolName, it) },
                extraActions = if (ext.toolName == "shelf_fetch_document") {
                    {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_folder),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Pick Files")
                            }
                            OutlinedButton(
                                onClick = viewModel::testShelf,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Test Shelf")
                            }
                        }
                    }
                } else null,
            )
        }

        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF0F172A),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
            ) {
                Text(
                    text = "Developer Note: Add new extensions by implementing AgentTool and binding @IntoSet in ToolsModule.kt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ExtensionCard(
    spec: ExtensionSpec,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    extraActions: (@Composable () -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF131826),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) Color(0xFF283550) else Color(0xFF1E293B),
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    painter = painterResource(spec.iconRes),
                    contentDescription = null,
                    tint = if (enabled) Color(0xFF8AB4F8) else Color(0xFF64748B),
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) Color.White else Color(0xFF94A3B8),
                    )
                    Text(
                        text = spec.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8),
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                )
            }
            extraActions?.invoke()
        }
    }
}
