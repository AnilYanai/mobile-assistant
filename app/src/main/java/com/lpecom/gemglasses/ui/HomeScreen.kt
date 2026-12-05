package com.lpecom.gemglasses.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lpecom.gemglasses.R
import com.lpecom.gemglasses.agent.AgentStatus
import com.lpecom.gemglasses.settings.AiEngine

private val GEMINI_BRUSH = Brush.linearGradient(
    colors = listOf(
        Color(0xFF4285F4),
        Color(0xFF9B72CB),
        Color(0xFFD96570),
    ),
)

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    viewModel: AgentViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val status by viewModel.status.collectAsStateWithLifecycle()
    val speakerOn by viewModel.speakerOn.collectAsStateWithLifecycle()
    val isScreenSharing by viewModel.isScreenSharing.collectAsStateWithLifecycle()
    val transcript by viewModel.transcript.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val googleUser by viewModel.googleUser.collectAsStateWithLifecycle()
    val running = status != AgentStatus.IDLE
    val isGirlVoice = prefs.voiceName in setOf("Aoede", "Kore", "Leda", "Zephyr")

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) viewModel.startSession() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Shelf Copilot",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = googleUser?.let { "Signed in: ${it.email}" }
                    ?: "Gemini Live Voice • Floating Document Shelf",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GeminiOrb(status = status)
            StatusBadge(status = status)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val isOffline = prefs.aiEngine == AiEngine.ON_DEVICE_GEMMA
                FilterChip(
                    selected = isOffline,
                    onClick = {
                        viewModel.setAiEngine(
                            if (isOffline) AiEngine.GEMINI_LIVE else AiEngine.ON_DEVICE_GEMMA,
                        )
                    },
                    enabled = !running,
                    label = {
                        Text(
                            text = if (isOffline) "Offline: Gemma" else "Cloud: Gemini Live",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
                FilterChip(
                    selected = isGirlVoice,
                    onClick = viewModel::toggleVoiceGender,
                    enabled = !running,
                    label = {
                        Text(
                            text = if (isGirlVoice) "${prefs.voiceName} (Girl)" else "${prefs.voiceName} (Boy)",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val latestEntry = transcript.lastOrNull()
            LivePreviewCard(
                running = running,
                latestText = latestEntry?.text,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = viewModel::toggleSpeaker,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(23.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (speakerOn) Color(0xFF1D4ED8) else Color.Transparent,
                        contentColor = if (speakerOn) Color.White else Color(0xFFE2E8F0),
                    ),
                    border = BorderStroke(1.dp, if (speakerOn) Color(0xFF3B82F6) else Color(0xFF334155)),
                ) {
                    Icon(
                        painter = painterResource(
                            if (speakerOn) R.drawable.ic_speaker_on else R.drawable.ic_speaker_off,
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (speakerOn) "Speaker" else "Earpiece")
                }

                OutlinedButton(
                    onClick = viewModel::toggleScreenShare,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(23.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isScreenSharing) Color(0xFF15803D) else Color.Transparent,
                        contentColor = if (isScreenSharing) Color.White else Color(0xFFE2E8F0),
                    ),
                    border = BorderStroke(1.dp, if (isScreenSharing) Color(0xFF22C55E) else Color(0xFF334155)),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_screen_share),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isScreenSharing) "Sharing" else "Share Screen")
                }
            }

            Button(
                onClick = {
                    if (running) {
                        viewModel.stopSession()
                    } else {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) viewModel.startSession()
                        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (running) Color(0xFFDC2626) else Color(0xFF3B82F6),
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    painter = painterResource(
                        if (running) R.drawable.ic_close else R.drawable.ic_gemini_sparkle,
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (running) "Stop Assistant" else "Start Floating Bubble",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (running) {
                OutlinedButton(
                    onClick = { (context as? Activity)?.moveTaskToBack(true) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                ) {
                    Text("Use Over Other Apps (Keep Bubble)")
                }
            }
        }
    }
}

@Composable
private fun GeminiOrb(status: AgentStatus) {
    val active = status == AgentStatus.LISTENING || status == AgentStatus.CONNECTING
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = if (active) 1.08f else 0.96f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "scale",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(136.dp)
            .scale(pulse)
            .clip(CircleShape)
            .background(Color(0xFF0F172A))
            .border(width = 3.dp, brush = GEMINI_BRUSH, shape = CircleShape),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_gemini_sparkle),
            contentDescription = null,
            tint = if (active) Color(0xFFA8C7FA) else Color(0xFF64748B),
            modifier = Modifier.size(54.dp),
        )
    }
}

@Composable
private fun StatusBadge(status: AgentStatus) {
    val (color, label) = when (status) {
        AgentStatus.IDLE -> Color(0xFF94A3B8) to "Ready"
        AgentStatus.CONNECTING -> Color(0xFFF59E0B) to "Connecting to Gemini Live…"
        AgentStatus.LISTENING -> Color(0xFF22C55E) to "Listening • Bubble Active"
        AgentStatus.RECONNECTING -> Color(0xFFF59E0B) to "Reconnecting…"
        AgentStatus.ERROR -> Color(0xFFEF4444) to "Connection Error"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            color = color,
            fontWeight = FontWeight.Medium,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun LivePreviewCard(running: Boolean, latestText: String?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF131826),
        border = BorderStroke(
            width = 1.dp,
            brush = if (running) GEMINI_BRUSH else Brush.linearGradient(
                listOf(Color(0xFF1E293B), Color(0xFF1E293B)),
            ),
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (running) "LIVE ASSISTANT BUBBLE" else "HOW IT WORKS",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF8AB4F8),
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = latestText
                    ?: if (running) {
                        "Speak naturally—ask \"Fetch my PAN card PDF\" to mount a draggable pill over any app."
                    } else {
                        "Tap Start to launch the draggable Gemini bubble, then switch to Gmail or WhatsApp and ask for any file."
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE2E8F0),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
