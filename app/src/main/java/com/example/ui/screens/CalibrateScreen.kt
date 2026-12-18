package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.ModelTraining
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.adapter.AdapterRegistry
import com.example.adapter.BoardAdapter
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.ui.CalibrationUiState
import com.example.ui.components.CalibrationOverlay
import com.example.ui.theme.BrassPrimary
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MonoFontFamily

@Composable
fun CalibrateScreen(
    state: CalibrationUiState,
    onSelectAdapter: (BoardAdapter) -> Unit,
    onImportScreenshot: () -> Unit,
    onUseLiveFrame: () -> Unit,
    onAutoDetect: () -> Unit,
    onBoundsChanged: (BoardBounds) -> Unit,
    onOrientationChanged: (BoardOrientation) -> Unit,
    onThresholdChanged: (Float) -> Unit,
    onLearnTemplates: () -> Unit,
    onClearTemplates: () -> Unit,
    onSaveCalibration: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Board Calibration", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "Align the 8×8 grid once per app and learn piece silhouettes from a starting board for high-confidence recognition.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // App Adapter Selector
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdapterRegistry.supportedAdapters.forEach { adapter ->
                        FilterChip(
                            selected = state.selectedAdapter.id == adapter.id,
                            onClick = { onSelectAdapter(adapter) },
                            label = { Text(if (adapter.id == "chess_com") "Chess.com" else "Checkmate!") },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("adapter_chip_${adapter.id}")
                        )
                    }
                }
            }

            // Source Screenshot Buttons
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = onImportScreenshot,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("calibrate_import_button")
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Photo")
                    }
                    OutlinedButton(
                        onClick = onUseLiveFrame,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("calibrate_live_frame_button")
                    ) {
                        Icon(Icons.Outlined.ScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Live Frame")
                    }
                }
            }

            // Status Banner
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.isProcessing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.GridOn, contentDescription = null, tint = BrassPrimary, modifier = Modifier.size(18.dp))
                        }
                        Text(state.statusMessage, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // Screenshot Preview with 8x8 Grid Overlay
            item {
                if (state.previewBitmap != null) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CalibrationOverlay(
                            bitmap = state.previewBitmap,
                            bounds = state.detectedBounds,
                            squareResults = state.lastResult?.squareResults.orEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 420.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CenterFocusStrong,
                                contentDescription = null,
                                tint = BrassPrimary.copy(alpha = 0.7f),
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "No screenshot loaded yet",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Take a screenshot of a starting computer game in ${state.selectedAdapter.displayName}, then tap Import Photo or Live Frame.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // Grid Bounds Fine-Tuning Sliders
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Board Boundary Fine-Tune", style = MaterialTheme.typography.titleMedium)
                            OutlinedButton(
                                onClick = onAutoDetect,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Auto-Detect")
                            }
                        }

                        BoundSlider("Left", state.detectedBounds.left) {
                            onBoundsChanged(state.detectedBounds.copy(left = it))
                        }
                        BoundSlider("Top", state.detectedBounds.top) {
                            onBoundsChanged(state.detectedBounds.copy(top = it))
                        }
                        BoundSlider("Right", state.detectedBounds.right) {
                            onBoundsChanged(state.detectedBounds.copy(right = it))
                        }
                        BoundSlider("Bottom", state.detectedBounds.bottom) {
                            onBoundsChanged(state.detectedBounds.copy(bottom = it))
                        }
                    }
                }
            }

            // Orientation & Confidence Threshold
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Orientation & Confidence Gate", style = MaterialTheme.typography.titleMedium)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BoardOrientation.entries.forEach { orient ->
                                FilterChip(
                                    selected = state.preferredOrientation == orient,
                                    onClick = { onOrientationChanged(orient) },
                                    label = {
                                        Text(
                                            when (orient) {
                                                BoardOrientation.AUTO -> "Auto"
                                                BoardOrientation.WHITE_BOTTOM -> "White ↓"
                                                BoardOrientation.BLACK_BOTTOM -> "Black ↓"
                                            }
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                )
                            }
                        }

                        BoundSlider(
                            label = "Min Confidence",
                            value = state.confidenceThreshold,
                            range = 0.50f..0.92f
                        ) { onThresholdChanged(it) }
                    }
                }
            }

            // Piece Template Learning Card
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Piece Templates", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${state.savedTemplateCount}/12 saved",
                                fontFamily = MonoFontFamily,
                                color = if (state.savedTemplateCount >= 10) EmeraldOk else BrassPrimary
                            )
                        }
                        Text(
                            text = "Open a fresh starting position, align the grid tightly, and tap Learn Templates to teach BoardPilot the exact piece graphics of ${state.selectedAdapter.displayName}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onLearnTemplates,
                                enabled = state.previewBitmap != null && !state.isProcessing,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("learn_templates_button")
                            ) {
                                Icon(Icons.Outlined.ModelTraining, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Learn Templates")
                            }
                            OutlinedButton(
                                onClick = onClearTemplates,
                                enabled = state.savedTemplateCount > 0,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear templates", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // Save Calibration Button
            item {
                Button(
                    onClick = onSaveCalibration,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("save_calibration_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Calibration for ${state.selectedAdapter.displayName}")
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun BoundSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${(value * 100).toInt()}%", fontFamily = MonoFontFamily, style = MaterialTheme.typography.bodySmall)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range
        )
    }
}
