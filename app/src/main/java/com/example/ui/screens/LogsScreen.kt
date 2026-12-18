package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.chess.PieceColor
import com.example.data.AutomationPreferences
import com.example.service.ActivityLogEntry
import com.example.service.LogCategory
import com.example.ui.theme.BrassPrimary
import com.example.ui.theme.CrimsonStop
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SlateCyan
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogsScreen(
    logs: List<ActivityLogEntry>,
    prefs: AutomationPreferences,
    engineBackendName: String,
    isNativeStockfish: Boolean,
    onUpdatePrefs: (AutomationPreferences) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf<LogCategory?>(null) }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val filtered = remember(logs, selectedFilter) {
        if (selectedFilter == null) logs else logs.filter { it.category == selectedFilter }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text("Engine & Activity Log", style = MaterialTheme.typography.headlineSmall)
            }

            // Engine Settings Card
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
                            Icon(Icons.Outlined.Memory, contentDescription = null, tint = BrassPrimary, modifier = Modifier.size(18.dp))
                            Text("UCI Engine Configuration", style = MaterialTheme.typography.titleMedium)
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = engineBackendName,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isNativeStockfish) EmeraldOk else SlateCyan
                                )
                                Text(
                                    text = if (isNativeStockfish) {
                                        "Native Stockfish binary loaded locally via UCI stdin/stdout."
                                    } else {
                                        "No bundled libstockfish.so found; running local pure-Kotlin alpha-beta UCI engine. See README_STOCKFISH.md to bundle native Stockfish."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Play as side toggle
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PieceColor.entries.forEach { color ->
                                FilterChip(
                                    selected = prefs.playAs == color,
                                    onClick = { onUpdatePrefs(prefs.copy(playAs = color)) },
                                    label = { Text("Play as ${color.displayName}") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                )
                            }
                        }

                        // Skill Level
                        Column {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Thinking Strength (UCI Skill)", style = MaterialTheme.typography.bodySmall)
                                Text("${prefs.engineConfig.skillLevel} / 20", fontFamily = MonoFontFamily, style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(
                                value = prefs.engineConfig.skillLevel.toFloat(),
                                onValueChange = {
                                    onUpdatePrefs(prefs.copy(engineConfig = prefs.engineConfig.copy(skillLevel = it.toInt())))
                                },
                                valueRange = 0f..20f,
                                steps = 19
                            )
                        }

                        // Move time
                        Column {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Move Time Budget", style = MaterialTheme.typography.bodySmall)
                                Text("${prefs.engineConfig.moveTimeMs} ms", fontFamily = MonoFontFamily, style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(
                                value = prefs.engineConfig.moveTimeMs.toFloat(),
                                onValueChange = {
                                    val snapped = ((it / 200f).toInt() * 200L).coerceIn(200L, 6000L)
                                    onUpdatePrefs(prefs.copy(engineConfig = prefs.engineConfig.copy(moveTimeMs = snapped)))
                                },
                                valueRange = 200f..6000f
                            )
                        }

                        // Extra settle delay
                        Column {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Extra Animation Wait", style = MaterialTheme.typography.bodySmall)
                                Text("+${prefs.settleDelayBonusMs} ms", fontFamily = MonoFontFamily, style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(
                                value = prefs.settleDelayBonusMs.toFloat(),
                                onValueChange = {
                                    val snapped = ((it / 50f).toInt() * 50L).coerceIn(0L, 800L)
                                    onUpdatePrefs(prefs.copy(settleDelayBonusMs = snapped))
                                },
                                valueRange = 0f..800f
                            )
                        }

                        // Retry failed tap once
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Retry Failed Tap Once", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Re-taps once only if board verification confirms no change.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = prefs.retryFailedTapOnce,
                                onCheckedChange = { onUpdatePrefs(prefs.copy(retryFailedTapOnce = it)) }
                            )
                        }
                    }
                }
            }

            // Privacy & Fair Play Card
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.PrivacyTip, contentDescription = null, tint = EmeraldOk, modifier = Modifier.size(18.dp))
                            Text("Privacy & Fair-Play Boundaries", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "• Built strictly for computer opponents and private test boards — never ranked human matches.\n" +
                                "• Zero INTERNET permission: screenshots, positions, and moves never leave your device.\n" +
                                "• Screen capture requires explicit MediaProjection consent and shows a persistent STOP notification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Activity Log Header & Filters
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Activity Log (${filtered.size})", style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = onClearLogs, modifier = Modifier.testTag("clear_logs_button")) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear logs")
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedFilter == null,
                            onClick = { selectedFilter = null },
                            label = { Text("All") },
                            modifier = Modifier.height(48.dp)
                        )
                        LogCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedFilter == cat,
                                onClick = { selectedFilter = cat },
                                label = { Text(cat.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No activity entries match this filter yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                items(filtered, key = { it.id }) { entry ->
                    val tagColor = when (entry.category) {
                        LogCategory.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                        LogCategory.VISION -> SlateCyan
                        LogCategory.ENGINE -> BrassPrimary
                        LogCategory.TAP -> EmeraldOk
                        LogCategory.ERROR -> CrimsonStop
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = timeFormat.format(Date(entry.timestampMs)),
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = entry.category.name,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelSmall,
                                color = tagColor
                            )
                            Text(
                                text = entry.message,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
