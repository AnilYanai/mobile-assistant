package com.lpecom.gemglasses.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lpecom.gemglasses.R
import com.lpecom.gemglasses.state.ChatThread
import com.lpecom.gemglasses.state.CitedPlace
import com.lpecom.gemglasses.state.TranscriptEntry

/**
 * Multi-conversation chat history & live transcript viewer. Allows creating
 * separate chat threads, switching between saved conversations, and deleting
 * individual conversations stored on device.
 */
@Composable
fun TranscriptScreen(
    modifier: Modifier = Modifier,
    viewModel: AgentViewModel = hiltViewModel(),
) {
    val threads by viewModel.threads.collectAsStateWithLifecycle()
    val activeId by viewModel.activeThreadId.collectAsStateWithLifecycle()
    val entries by viewModel.transcript.collectAsStateWithLifecycle()
    val places by viewModel.places.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Chats",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (threads.size > 1 || entries.isNotEmpty()) {
                        TextButton(onClick = viewModel::deleteAllChats) {
                            Text("Clear All", color = Color(0xFFFCA5A5))
                        }
                    }
                    FilledTonalButton(onClick = viewModel::startNewChat) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("New Chat")
                    }
                }
            }
        }

        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(threads, key = { it.id }) { thread ->
                    ThreadChipCard(
                        thread = thread,
                        selected = thread.id == activeId,
                        onSelect = { viewModel.selectChat(thread.id) },
                        onDelete = { viewModel.deleteChat(thread.id) },
                    )
                }
            }
        }

        item {
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
        }

        if (entries.isEmpty()) {
            item {
                Text(
                    "No messages in this chat yet. Start the assistant to talk.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }

        items(entries, key = { "${activeId}_${it.seq}" }) { entry -> TranscriptLine(entry) }

        if (places.isNotEmpty()) {
            item {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text(
                    "Cited Places (Google Maps)",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(places, key = { it.uri }) { place -> PlaceCard(place) }
        }
    }
}

@Composable
private fun ThreadChipCard(
    thread: ChatThread,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Color(0xFF172554) else Color(0xFF131826),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) Color(0xFF3B82F6) else Color(0xFF283145),
        ),
        modifier = Modifier
            .width(196.dp)
            .clickable(onClick = onSelect),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = thread.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${thread.entries.size} messages",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF94A3B8),
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = "Delete chat",
                    tint = Color(0xFF94A3B8),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun TranscriptLine(entry: TranscriptEntry) {
    val (label, weight) = when (entry.speaker) {
        TranscriptEntry.Speaker.USER -> "You" to FontWeight.SemiBold
        TranscriptEntry.Speaker.ASSISTANT -> "Gemini" to FontWeight.Normal
        TranscriptEntry.Speaker.SYSTEM -> "System" to FontWeight.Light
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(entry.text, fontWeight = weight)
    }
}

@Composable
private fun PlaceCard(place: CitedPlace) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(place.title, fontWeight = FontWeight.Medium)
            Text(
                place.uri,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
