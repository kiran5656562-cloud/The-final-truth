package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.chess.BoardOrientation
import com.example.chess.BoardState
import com.example.chess.Move
import com.example.chess.PieceColor
import com.example.chess.Square
import com.example.ui.theme.BoardDarkSquare
import com.example.ui.theme.BoardHighlightLastMove
import com.example.ui.theme.BoardHighlightSelected
import com.example.ui.theme.BoardLightSquare
import com.example.ui.theme.BrassPrimary
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ChessBoardCanvas(
    board: BoardState,
    orientation: BoardOrientation,
    modifier: Modifier = Modifier,
    selectedSquare: Square? = null,
    lastMove: Move? = null,
    bestMoveUci: String? = null,
    legalTargets: Set<Square> = emptySet(),
    interactive: Boolean = true,
    onSquareTap: ((Square) -> Unit)? = null,
    contentDesc: String = "Chessboard"
) {
    val parsedArrow = remember(bestMoveUci) {
        bestMoveUci?.let { Move.parseUci(it) }?.let { it.first to it.second }
    }
    val borderColor = MaterialTheme.colorScheme.outline

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(BoardDarkSquare)
            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
            .semantics { contentDescription = contentDesc }
            .testTag("chess_board_canvas")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(interactive, orientation, onSquareTap) {
                    if (interactive && onSquareTap != null) {
                        detectTapGestures { offset ->
                            val sqW = size.width / 8f
                            val sqH = size.height / 8f
                            val col = (offset.x / sqW).toInt().coerceIn(0, 7)
                            val row = (offset.y / sqH).toInt().coerceIn(0, 7)
                            val file = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - col else col
                            val rank = if (orientation == BoardOrientation.BLACK_BOTTOM) row else 7 - row
                            onSquareTap(Square(file, rank))
                        }
                    }
                }
        ) {
            val sqSize = size.width / 8f
            val coordPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                textSize = sqSize * 0.21f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val piecePaintFill = android.graphics.Paint().apply {
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = sqSize * 0.78f
            }
            val piecePaintStroke = android.graphics.Paint().apply {
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = sqSize * 0.78f
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = sqSize * 0.045f
            }

            // Squares & highlights
            for (row in 0..7) {
                for (col in 0..7) {
                    val file = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - col else col
                    val rank = if (orientation == BoardOrientation.BLACK_BOTTOM) row else 7 - row
                    val sq = Square(file, rank)
                    val topLeft = Offset(col * sqSize, row * sqSize)

                    val baseColor = if (sq.isLight) BoardLightSquare else BoardDarkSquare
                    drawRect(color = baseColor, topLeft = topLeft, size = Size(sqSize, sqSize))

                    if (lastMove != null && (lastMove.from == sq || lastMove.to == sq)) {
                        drawRect(color = BoardHighlightLastMove, topLeft = topLeft, size = Size(sqSize, sqSize))
                    }
                    if (selectedSquare == sq) {
                        drawRect(color = BoardHighlightSelected, topLeft = topLeft, size = Size(sqSize, sqSize))
                    }

                    // Coordinates on edges
                    if (col == 0) {
                        coordPaint.color = if (sq.isLight) 0xFF4F6B36.toInt() else 0xFFE9E9CE.toInt()
                        drawContext.canvas.nativeCanvas.drawText(
                            (rank + 1).toString(),
                            topLeft.x + sqSize * 0.07f,
                            topLeft.y + sqSize * 0.24f,
                            coordPaint
                        )
                    }
                    if (row == 7) {
                        coordPaint.color = if (sq.isLight) 0xFF4F6B36.toInt() else 0xFFE9E9CE.toInt()
                        drawContext.canvas.nativeCanvas.drawText(
                            ('a' + file).toString(),
                            topLeft.x + sqSize * 0.76f,
                            topLeft.y + sqSize * 0.92f,
                            coordPaint
                        )
                    }

                    // Legal move indicator dot
                    if (sq in legalTargets) {
                        val center = Offset(topLeft.x + sqSize / 2f, topLeft.y + sqSize / 2f)
                        if (board.pieceAt(sq) != null) {
                            drawCircle(
                                color = Color(0x66000000),
                                radius = sqSize * 0.42f,
                                center = center,
                                style = Stroke(width = sqSize * 0.09f)
                            )
                        } else {
                            drawCircle(
                                color = Color(0x55000000),
                                radius = sqSize * 0.16f,
                                center = center
                            )
                        }
                    }

                    // Piece glyph with crisp outline for strong contrast on every square
                    val piece = board.pieceAt(sq)
                    if (piece != null) {
                        val cx = topLeft.x + sqSize / 2f
                        val fontMetrics = piecePaintFill.fontMetrics
                        val baseline = topLeft.y + sqSize / 2f - (fontMetrics.ascent + fontMetrics.descent) / 2f
                        val glyph = piece.unicodeGlyph
                        if (piece.color == PieceColor.WHITE) {
                            piecePaintStroke.color = android.graphics.Color.rgb(28, 30, 34)
                            piecePaintFill.color = android.graphics.Color.rgb(252, 250, 244)
                            // Render solid glyph outline first using filled dark silhouette behind bright glyph
                            val filledGlyph = glyphForSolidFill(piece.type)
                            piecePaintFill.color = android.graphics.Color.rgb(252, 250, 244)
                            drawContext.canvas.nativeCanvas.drawText(filledGlyph, cx, baseline, piecePaintFill)
                            piecePaintStroke.color = android.graphics.Color.rgb(24, 26, 30)
                            drawContext.canvas.nativeCanvas.drawText(glyph, cx, baseline, piecePaintStroke)
                        } else {
                            piecePaintStroke.color = android.graphics.Color.argb(95, 255, 255, 255)
                            drawContext.canvas.nativeCanvas.drawText(glyph, cx, baseline, piecePaintStroke)
                            piecePaintFill.color = android.graphics.Color.rgb(22, 24, 28)
                            drawContext.canvas.nativeCanvas.drawText(glyph, cx, baseline, piecePaintFill)
                        }
                    }
                }
            }

            // Best-move arrow in Tournament Brass
            if (parsedArrow != null) {
                drawBestMoveArrow(
                    from = parsedArrow.first,
                    to = parsedArrow.second,
                    orientation = orientation,
                    sqSize = sqSize,
                    color = BrassPrimary.copy(alpha = 0.88f)
                )
            }
        }
    }
}

private fun glyphForSolidFill(type: com.example.chess.PieceType): String = when (type) {
    com.example.chess.PieceType.KING -> "♚"
    com.example.chess.PieceType.QUEEN -> "♛"
    com.example.chess.PieceType.ROOK -> "♜"
    com.example.chess.PieceType.BISHOP -> "♝"
    com.example.chess.PieceType.KNIGHT -> "♞"
    com.example.chess.PieceType.PAWN -> "♟"
}

private fun DrawScope.drawBestMoveArrow(
    from: Square,
    to: Square,
    orientation: BoardOrientation,
    sqSize: Float,
    color: Color
) {
    val startCol = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - from.file else from.file
    val startRow = if (orientation == BoardOrientation.BLACK_BOTTOM) from.rank else 7 - from.rank
    val endCol = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - to.file else to.file
    val endRow = if (orientation == BoardOrientation.BLACK_BOTTOM) to.rank else 7 - to.rank

    val start = Offset((startCol + 0.5f) * sqSize, (startRow + 0.5f) * sqSize)
    val end = Offset((endCol + 0.5f) * sqSize, (endRow + 0.5f) * sqSize)
    val angle = atan2(end.y - start.y, end.x - start.x)
    val headLen = sqSize * 0.34f
    val shaftEnd = Offset(
        end.x - headLen * 0.65f * cos(angle),
        end.y - headLen * 0.65f * sin(angle)
    )

    drawLine(
        color = color,
        start = start,
        end = shaftEnd,
        strokeWidth = sqSize * 0.16f,
        cap = StrokeCap.Round
    )

    val p1 = Offset(
        end.x - headLen * cos(angle - 0.52f),
        end.y - headLen * sin(angle - 0.52f)
    )
    val p2 = Offset(
        end.x - headLen * cos(angle + 0.52f),
        end.y - headLen * sin(angle + 0.52f)
    )
    val path = Path().apply {
        moveTo(end.x, end.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        close()
    }
    drawPath(path = path, color = color)
}
