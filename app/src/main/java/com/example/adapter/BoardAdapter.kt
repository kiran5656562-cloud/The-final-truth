package com.example.adapter

import com.example.chess.BoardOrientation
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square

/**
 * Resolution-independent normalized chessboard bounding box (0f..1f).
 */
data class BoardBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.01f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.01f)
    val squareWidth: Float get() = width / 8f
    val squareHeight: Float get() = height / 8f

    fun isValid(): Boolean =
        left in 0f..0.95f &&
            top in 0f..0.95f &&
            right in 0.05f..1f &&
            bottom in 0.05f..1f &&
            (right - left) >= 0.35f &&
            (bottom - top) >= 0.20f

    fun clamp(): BoardBounds {
        val l = left.coerceIn(0f, 0.85f)
        val t = top.coerceIn(0f, 0.85f)
        val r = right.coerceIn(l + 0.15f, 1f)
        val b = bottom.coerceIn(t + 0.15f, 1f)
        return BoardBounds(l, t, r, b)
    }

    /**
     * Converts a chess [Square] to exact screen pixel coordinates (center of square).
     */
    fun squareCenterPx(
        square: Square,
        orientation: BoardOrientation,
        screenWidth: Int,
        screenHeight: Int
    ): Pair<Float, Float> {
        val col = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - square.file else square.file
        val row = if (orientation == BoardOrientation.BLACK_BOTTOM) square.rank else 7 - square.rank
        val nx = left + (col + 0.5f) * squareWidth
        val ny = top + (row + 0.5f) * squareHeight
        return (nx * screenWidth) to (ny * screenHeight)
    }

    fun squareRectNormalized(
        square: Square,
        orientation: BoardOrientation
    ): FloatArray {
        val col = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - square.file else square.file
        val row = if (orientation == BoardOrientation.BLACK_BOTTOM) square.rank else 7 - square.rank
        val l = left + col * squareWidth
        val t = top + row * squareHeight
        return floatArrayOf(l, t, l + squareWidth, t + squareHeight)
    }
}

data class AdapterCalibration(
    val packageName: String,
    val bounds: BoardBounds? = null,
    val preferredOrientation: BoardOrientation = BoardOrientation.AUTO,
    val confidenceThreshold: Float = 0.72f,
    val settleDelayMs: Long? = null
)

/**
 * Contract for app-specific recognition, animation timing, and promotion UI mapping.
 */
interface BoardAdapter {
    val id: String
    val packageName: String
    val displayName: String
    val isExternalChessApp: Boolean

    /** Vertical band (fraction of screen height) where the board typically lives. */
    val expectedVerticalBand: ClosedFloatingPointRange<Float>

    /** Inner border fraction trimmed from each square before piece analysis to ignore grid lines/coords. */
    val squareCropInsetFraction: Float

    /** Minimum wait after tapping before verifying move completion / animation settle. */
    val animationSettleDelayMs: Long

    /** Delay between source tap and destination tap. */
    val interTapDelayMs: Long

    /** Minimum color distance threshold used to separate piece pixels from background square color. */
    val foregroundColorDistance: Float

    /**
     * Maps a promotion choice to screen tap coordinates (x, y) in pixels after moving a pawn
     * onto the promotion rank.
     */
    fun mapPromotionTapPx(
        destination: Square,
        promotion: PieceType,
        side: PieceColor,
        orientation: BoardOrientation,
        bounds: BoardBounds,
        screenWidth: Int,
        screenHeight: Int
    ): Pair<Float, Float>
}

/**
 * Adapter for the official Chess.com Android app (com.chess).
 * Accounts for Chess.com's full-width board framing, corner rank/file coordinates,
 * crisp piece animations, and vertical 4-piece promotion picker stacked from the target square.
 */
class ChessComAdapter : BoardAdapter {
    override val id: String = "chess_com"
    override val packageName: String = "com.chess"
    override val displayName: String = "Chess.com"
    override val isExternalChessApp: Boolean = true
    override val expectedVerticalBand: ClosedFloatingPointRange<Float> = 0.14f..0.86f
    override val squareCropInsetFraction: Float = 0.12f
    override val animationSettleDelayMs: Long = 420L
    override val interTapDelayMs: Long = 135L
    override val foregroundColorDistance: Float = 36f

    override fun mapPromotionTapPx(
        destination: Square,
        promotion: PieceType,
        side: PieceColor,
        orientation: BoardOrientation,
        bounds: BoardBounds,
        screenWidth: Int,
        screenHeight: Int
    ): Pair<Float, Float> {
        // Chess.com stacks Queen, Knight, Rook, Bishop vertically inward from the destination square.
        val order = listOf(PieceType.QUEEN, PieceType.KNIGHT, PieceType.ROOK, PieceType.BISHOP)
        val slot = order.indexOf(promotion).coerceAtLeast(0)
        val col = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - destination.file else destination.file
        val destRow = if (orientation == BoardOrientation.BLACK_BOTTOM) destination.rank else 7 - destination.rank
        val direction = if (destRow <= 3) 1 else -1
        val targetRow = (destRow + slot * direction).coerceIn(0, 7)

        val nx = bounds.left + (col + 0.5f) * bounds.squareWidth
        val ny = bounds.top + (targetRow + 0.5f) * bounds.squareHeight
        return (nx * screenWidth) to (ny * screenHeight)
    }
}

/**
 * Adapter for Checkmate! by Splend Apps (com.splendapps.checkmate).
 * Accounts for Checkmate!'s padded wooden/slate frame, slightly different square inset,
 * calmer move animations, and centered horizontal promotion dialog.
 */
class SplendChessAdapter : BoardAdapter {
    override val id: String = "splend_checkmate"
    override val packageName: String = "com.splendapps.checkmate"
    override val displayName: String = "Checkmate! (Splend Apps)"
    override val isExternalChessApp: Boolean = true
    override val expectedVerticalBand: ClosedFloatingPointRange<Float> = 0.16f..0.88f
    override val squareCropInsetFraction: Float = 0.14f
    override val animationSettleDelayMs: Long = 520L
    override val interTapDelayMs: Long = 165L
    override val foregroundColorDistance: Float = 40f

    override fun mapPromotionTapPx(
        destination: Square,
        promotion: PieceType,
        side: PieceColor,
        orientation: BoardOrientation,
        bounds: BoardBounds,
        screenWidth: Int,
        screenHeight: Int
    ): Pair<Float, Float> {
        // Checkmate! displays a centered horizontal modal dialog: Queen, Rook, Bishop, Knight.
        val order = listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)
        val slot = order.indexOf(promotion).coerceAtLeast(0)
        val dialogWidth = bounds.width * 0.80f
        val startX = bounds.left + (bounds.width - dialogWidth) * 0.5f
        val nx = startX + (slot + 0.5f) * (dialogWidth / 4f)
        val ny = bounds.top + bounds.height * 0.50f
        return (nx * screenWidth) to (ny * screenHeight)
    }
}

/**
 * Adapter for private test boards, local calibration screenshots, or BoardPilot's own test board.
 */
class GenericBoardAdapter(
    override val packageName: String = "com.aistudio.boardpilot.kqvtmr"
) : BoardAdapter {
    override val id: String = "generic_board"
    override val displayName: String = "Test / Calibration Board"
    override val isExternalChessApp: Boolean = false
    override val expectedVerticalBand: ClosedFloatingPointRange<Float> = 0.0f..1.0f
    override val squareCropInsetFraction: Float = 0.10f
    override val animationSettleDelayMs: Long = 280L
    override val interTapDelayMs: Long = 120L
    override val foregroundColorDistance: Float = 34f

    override fun mapPromotionTapPx(
        destination: Square,
        promotion: PieceType,
        side: PieceColor,
        orientation: BoardOrientation,
        bounds: BoardBounds,
        screenWidth: Int,
        screenHeight: Int
    ): Pair<Float, Float> {
        return bounds.squareCenterPx(destination, orientation, screenWidth, screenHeight)
    }
}

object AdapterRegistry {
    val chessCom: BoardAdapter = ChessComAdapter()
    val splendChess: BoardAdapter = SplendChessAdapter()
    val generic: BoardAdapter = GenericBoardAdapter()

    val supportedAdapters: List<BoardAdapter> = listOf(chessCom, splendChess)
    val allAdapters: List<BoardAdapter> = listOf(chessCom, splendChess, generic)

    fun resolve(packageName: String?): BoardAdapter = when (packageName) {
        chessCom.packageName -> chessCom
        splendChess.packageName -> splendChess
        else -> generic
    }

    fun isSupportedExternalApp(packageName: String?): Boolean =
        packageName == chessCom.packageName || packageName == splendChess.packageName

    fun byId(id: String): BoardAdapter =
        allAdapters.firstOrNull { it.id == id } ?: chessCom
}
