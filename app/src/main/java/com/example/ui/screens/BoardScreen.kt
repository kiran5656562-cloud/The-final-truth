package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FlipCameraAndroid
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chess.ChessRules
import com.example.chess.GameStatus
import com.example.chess.Piece
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.ui.BoardEditorUiState
import com.example.ui.components.ChessBoardCanvas
import com.example.ui.theme.BrassPrimary
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SlateCyan

@Composable
fun BoardScreen(
    state: BoardEditorUiState,
    onSetPracticeMode: (Boolean) -> Unit,
    onSquareTap: (com.example.chess.Square) -> Unit,
    onSelectBrush: (Piece?) -> Unit,
    onFlip: () -> Unit,
    onToggleTurn: () -> Unit,
    onReset: () -> Unit,
    onSyncRecognized: () -> Unit,
    onCommitCorrection: () -> Unit,
    onApplyFen: (String) -> Boolean,
    onAnalyze: () -> Unit,
    onPickScreenshot: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var fenInput by remember { mutableStateOf(state.board.toFen()) }
    LaunchedEffect(state.board) {
        fenInput = state.board.toFen()
    }

    val legalTargets = remember(state.board, state.selectedSquare, state.isPracticeMode) {
        if (!state.isPracticeMode || state.selectedSquare == null) {
            emptySet()
        } else {
            ChessRules.generateLegalMoves(state.board)
                .filter { it.from == state.selectedSquare }
                .map { it.to }
                .toSet()
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Interactive Board", style = MaterialTheme.typography.headlineSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !state.isPracticeMode,
                            onClick = { onSetPracticeMode(false) },
                            label = { Text("Edit") },
                            modifier = Modifier.height(48.dp)
                        )
                        FilterChip(
                            selected = state.isPracticeMode,
                            onClick = { onSetPracticeMode(true) },
                            label = { Text("Play Engine") },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
            }

            if (state.statusBanner != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = state.statusBanner,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            item {
                ChessBoardCanvas(
                    board = state.board,
                    orientation = state.orientation,
                    selectedSquare = state.selectedSquare,
                    lastMove = state.lastMove,
                    bestMoveUci = state.analysis?.bestMoveUci,
                    legalTargets = legalTargets,
                    interactive = true,
                    onSquareTap = onSquareTap,
                    contentDesc = "Interactive chessboard editor and practice board",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Status bar & game result
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val statusLabel = when (val g = state.gameStatus) {
                        GameStatus.Ongoing -> "${state.board.sideToMove.displayName} to move"
                        is GameStatus.Check -> "${g.side.displayName} is in check!"
                        is GameStatus.Checkmate -> "Checkmate! ${g.winner.displayName} wins"
                        GameStatus.Stalemate -> "Stalemate — Draw"
                        GameStatus.DrawFiftyMoveRule -> "Draw (50-move rule)"
                        GameStatus.DrawInsufficientMaterial -> "Draw (Insufficient material)"
                        GameStatus.DrawRepetition -> "Draw (Threefold repetition)"
                    }
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (state.gameStatus is GameStatus.Checkmate) BrassPrimary else EmeraldOk
                    )
                    Row {
                        IconButton(onClick = onFlip) {
                            Icon(Icons.Outlined.FlipCameraAndroid, contentDescription = "Flip board")
                        }
                        IconButton(onClick = onReset) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Reset board")
                        }
                        IconButton(onClick = onSyncRecognized) {
                            Icon(Icons.Outlined.Sync, contentDescription = "Sync from recognized screen")
                        }
                    }
                }
            }

            // Piece Brush Palette (Edit Mode only)
            if (!state.isPracticeMode) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Tap a piece, then tap squares to correct:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = state.selectedBrush == null,
                                    onClick = { onSelectBrush(null) },
                                    label = { Icon(Icons.Outlined.Backspace, contentDescription = "Erase square", modifier = Modifier.size(18.dp)) },
                                    modifier = Modifier.height(48.dp)
                                )
                                for (p in Piece.ALL_PIECES) {
                                    FilterChip(
                                        selected = state.selectedBrush == p,
                                        onClick = { onSelectBrush(p) },
                                        label = { Text(p.unicodeGlyph, fontSize = 20.sp) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onToggleTurn,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Text("Turn: ${state.board.sideToMove.displayName}")
                                }
                                Button(
                                    onClick = onCommitCorrection,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("apply_manual_correction_button")
                                ) {
                                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Save Fix")
                                }
                            }
                        }
                    }
                }
            }

            // Engine Analysis & Screenshot Recognition Actions
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onAnalyze,
                        enabled = !state.isAnalyzing,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("analyze_position_button")
                    ) {
                        if (state.isAnalyzing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Icon(Icons.Outlined.Psychology, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Analyze Position")
                    }
                    FilledTonalButton(
                        onClick = onPickScreenshot,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("import_screenshot_board_button")
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Image")
                    }
                }
            }

            // Analysis Result Card
            if (state.analysis != null) {
                item {
                    val info = state.analysis
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, BrassPrimary.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Best: ${info.bestMoveSan} (${info.bestMoveUci})", fontFamily = MonoFontFamily, fontWeight = FontWeight.Bold, color = BrassPrimary)
                                Text(info.formatEval(state.board.sideToMove), fontFamily = MonoFontFamily, fontWeight = FontWeight.Bold, color = SlateCyan)
                            }
                            Text(
                                text = "Depth ${info.depth} • ${info.nodes} nodes (${info.nps} nps) • ${info.elapsedMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "PV: ${info.pv.joinToString(" ")}",
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            // FEN Import / Copy
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = fenInput,
                            onValueChange = { fenInput = it },
                            label = { Text("FEN Position") },
                            singleLine = false,
                            maxLines = 2,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fen_input_field"),
                            trailingIcon = {
                                IconButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("FEN", fenInput))
                                    Toast.makeText(context, "FEN copied", Toast.LENGTH_SHORT).show()
                                }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy FEN", modifier = Modifier.size(18.dp))
                                }
                            }
                        )
                        OutlinedButton(
                            onClick = { onApplyFen(fenInput) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("load_fen_button")
                        ) {
                            Text("Load FEN")
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
