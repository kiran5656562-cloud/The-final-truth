package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.adapter.AdapterRegistry
import com.example.service.AutomationPhase
import com.example.service.AutomationSnapshot
import com.example.ui.components.ChessBoardCanvas
import com.example.ui.theme.BrassContainer
import com.example.ui.theme.BrassPrimary
import com.example.ui.theme.CrimsonStop
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SlateCyan

@Composable
fun ControlScreen(
    state: AutomationSnapshot,
    captureReady: Boolean,
    accessibilityReady: Boolean,
    notificationsGranted: Boolean,
    chessComInstalled: Boolean,
    checkmateInstalled: Boolean,
    onRequestMediaProjection: () -> Unit,
    onStopCapture: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestNotifications: () -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEmergencyStop: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onOpenBoard: () -> Unit,
    onOpenCalibrate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isActive = state.phase !in setOf(
        AutomationPhase.IDLE,
        AutomationPhase.PAUSED,
        AutomationPhase.EMERGENCY_STOPPED,
        AutomationPhase.ERROR
    )
    val isPaused = state.phase == AutomationPhase.PAUSED

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Automation Command Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(
                        1.dp,
                        when {
                            state.phase == AutomationPhase.EMERGENCY_STOPPED || state.phase == AutomationPhase.ERROR ->
                                CrimsonStop.copy(alpha = 0.55f)
                            isActive -> EmeraldOk.copy(alpha = 0.55f)
                            else -> MaterialTheme.colorScheme.outline
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        BrassPrimary.copy(alpha = 0.08f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "BOARDPILOT",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BrassPrimary
                                )
                                Text(
                                    text = state.phase.label,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = state.engineBackendName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusPulseDot(
                                active = isActive,
                                error = state.phase == AutomationPhase.ERROR || state.phase == AutomationPhase.EMERGENCY_STOPPED,
                                paused = isPaused
                            )
                        }

                        if (state.lastError != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = "Safety warning",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = state.lastError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }

                        // Primary Controls Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (!isActive && !isPaused) {
                                Button(
                                    onClick = onStart,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("start_automation_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Start Auto Play", style = MaterialTheme.typography.labelLarge)
                                }
                            } else if (isActive) {
                                FilledTonalButton(
                                    onClick = onPause,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("pause_automation_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pause")
                                }
                            } else {
                                Button(
                                    onClick = onResume,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("resume_automation_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Resume")
                                }
                            }

                            Button(
                                onClick = onEmergencyStop,
                                modifier = Modifier
                                    .weight(0.85f)
                                    .height(50.dp)
                                    .testTag("emergency_stop_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CrimsonStop,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = stringResource(R.string.cd_emergency_stop), modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("STOP", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Permissions Readiness Card
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = BrassPrimary, modifier = Modifier.size(18.dp))
                            Text("Permissions & Privacy", style = MaterialTheme.typography.titleMedium)
                        }

                        PermissionRow(
                            icon = Icons.Outlined.ScreenShare,
                            title = "Screen Capture (MediaProjection)",
                            detail = if (captureReady) "Active • Processing strictly on-device" else "Required to read the chessboard when you press Start.",
                            granted = captureReady,
                            actionLabel = if (captureReady) "Stop" else "Grant",
                            testTag = "grant_capture_button",
                            onAction = if (captureReady) onStopCapture else onRequestMediaProjection
                        )

                        PermissionRow(
                            icon = Icons.Outlined.AccessibilityNew,
                            title = "Move Executor (Accessibility)",
                            detail = if (accessibilityReady) "Enabled • Scoped to Chess.com & Checkmate!" else "Required to detect supported apps and perform authorized taps.",
                            granted = accessibilityReady,
                            actionLabel = if (accessibilityReady) "Settings" else "Enable",
                            testTag = "enable_accessibility_button",
                            onAction = onOpenAccessibilitySettings
                        )

                        PermissionRow(
                            icon = Icons.Outlined.NotificationsActive,
                            title = "Persistent Status Indicator",
                            detail = if (notificationsGranted) "Enabled • Shows live Pause / STOP controls" else "Keeps a visible notification whenever capture is active.",
                            granted = notificationsGranted,
                            actionLabel = if (notificationsGranted) "OK" else "Allow",
                            testTag = "allow_notifications_button",
                            onAction = onRequestNotifications
                        )
                    }
                }
            }

            // Supported App Launchers
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppLauncherCard(
                        title = "Chess.com",
                        pkg = AdapterRegistry.chessCom.packageName,
                        installed = chessComInstalled,
                        detected = state.detectedPackage == AdapterRegistry.chessCom.packageName,
                        onOpen = { onLaunchApp(AdapterRegistry.chessCom.packageName) },
                        modifier = Modifier.weight(1f)
                    )
                    AppLauncherCard(
                        title = "Checkmate!",
                        pkg = AdapterRegistry.splendChess.packageName,
                        installed = checkmateInstalled,
                        detected = state.detectedPackage == AdapterRegistry.splendChess.packageName,
                        onOpen = { onLaunchApp(AdapterRegistry.splendChess.packageName) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Live Recognition Telemetry
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Recognition Telemetry", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = state.detectedAdapterName,
                                style = MaterialTheme.typography.labelMedium,
                                color = SlateCyan
                            )
                        }

                        // Confidence bar
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = state.recognitionStatus,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${(state.confidence * 100).toInt()}%",
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        state.confidence >= 0.75f -> EmeraldOk
                                        state.confidence >= 0.45f -> BrassPrimary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            LinearProgressIndicator(
                                progress = { state.confidence.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = if (state.isBoardReliable) EmeraldOk else BrassPrimary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        }

                        // 2x2 KPI metrics
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TelemetryTile(
                                label = "TURN",
                                value = state.board.sideToMove.displayName,
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryTile(
                                label = "LAST MOVE",
                                value = state.lastRecognizedMoveSan,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TelemetryTile(
                                label = "BEST MOVE",
                                value = state.engineAnalysis?.bestMoveSan ?: "—",
                                accent = BrassPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryTile(
                                label = "EVALUATION",
                                value = state.engineAnalysis?.formatEval(state.board.sideToMove) ?: "—",
                                accent = SlateCyan,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Active FEN box
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("DETECTED FEN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        text = state.detectedFen,
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("FEN", state.detectedFen))
                                        Toast.makeText(context, "FEN copied", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.testTag("copy_fen_button")
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy FEN", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Compact Live Board Preview
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Board State Preview", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (state.usedCalibratedTemplates) "Using calibrated templates" else "Uncalibrated heuristic mode",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenCalibrate,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Calibrate")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ChessBoardCanvas(
                                board = state.board,
                                orientation = state.detectedOrientation,
                                bestMoveUci = state.engineAnalysis?.bestMoveUci,
                                interactive = false,
                                contentDesc = stringResource(R.string.cd_board_preview),
                                modifier = Modifier.size(144.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Moves played: ${state.totalAutomatedMoves}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = MonoFontFamily
                                )
                                Text(
                                    text = "Orientation: ${state.detectedOrientation.displayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilledTonalButton(
                                    onClick = onOpenBoard,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("inspect_board_button")
                                ) {
                                    Text("Inspect / Correct")
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun StatusPulseDot(active: Boolean, error: Boolean, paused: Boolean) {
    val color = when {
        error -> CrimsonStop
        active -> EmeraldOk
        paused -> BrassPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .border(1.5.dp, color, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    detail: String,
    granted: Boolean,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) EmeraldOk else BrassPrimary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(
                onClick = onAction,
                modifier = Modifier
                    .height(48.dp)
                    .testTag(testTag),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun AppLauncherCard(
    title: String,
    pkg: String,
    installed: Boolean,
    detected: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (detected) BrassContainer else MaterialTheme.colorScheme.surfaceContainer
        ),
        border = BorderStroke(
            1.dp,
            if (detected) BrassPrimary else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (detected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (detected) EmeraldOk else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                text = if (installed) pkg else "Not installed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            OutlinedButton(
                onClick = onOpen,
                enabled = installed,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (installed) "Open" else "Missing")
            }
        }
    }
}

@Composable
private fun TelemetryTile(
    label: String,
    value: String,
    accent: Color? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium,
                color = accent ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
