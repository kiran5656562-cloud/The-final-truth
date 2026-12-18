package com.example

import com.example.adapter.AdapterRegistry
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.chess.BoardState
import com.example.chess.BoardTransition
import com.example.chess.ChessRules
import com.example.chess.EmbeddedUciEngine
import com.example.chess.EngineConfig
import com.example.chess.FenCodec
import com.example.chess.GameStatus
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.vision.ArrayImageBuffer
import com.example.vision.BoardLocator
import com.example.vision.PieceClassifier
import com.example.vision.colorDistance
import com.example.vision.packRgb
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessCoreAndVisionTest {

    @Test
    fun fenRoundTripStartingPosition() {
        val board = BoardState.starting()
        assertEquals(BoardState.STARTING_FEN, board.toFen())
        assertEquals(20, ChessRules.generateLegalMoves(board).size)
    }

    @Test
    fun detectsCastlingEnPassantAndPromotion() {
        // Castling both sides available
        val castleFen = "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1"
        val castleBoard = FenCodec.parse(castleFen).getOrThrow()
        val castleMoves = ChessRules.generateLegalMoves(castleBoard).map { it.uci }.toSet()
        assertTrue("e1g1" in castleMoves)
        assertTrue("e1c1" in castleMoves)

        // En passant available
        val epFen = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1"
        val epBoard = FenCodec.parse(epFen).getOrThrow()
        val epMove = ChessRules.findLegalMove(epBoard, "e5d6")
        assertNotNull(epMove)
        assertTrue(epMove!!.isEnPassant)

        // Promotion generates 4 pieces
        val promoFen = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        val promoBoard = FenCodec.parse(promoFen).getOrThrow()
        val promoMoves = ChessRules.generateLegalMoves(promoBoard).filter { it.from == Square.fromAlgebraic("a7") }
        assertEquals(4, promoMoves.size)
    }

    @Test
    fun detectsFoolsMateCheckmate() {
        var b = BoardState.starting()
        for (uci in listOf("f2f3", "e7e5", "g2g4", "d8h4")) {
            val m = ChessRules.findLegalMove(b, uci)!!
            b = ChessRules.applyMove(b, m)
        }
        val status = ChessRules.evaluateGameStatus(b)
        assertEquals(GameStatus.Checkmate(PieceColor.BLACK), status)
    }

    @Test
    fun inferTransitionValidatesLegalAndRejectsInvalidChanges() {
        val start = BoardState.starting()
        val e4 = ChessRules.applyMove(start, ChessRules.findLegalMove(start, "e2e4")!!)
        val validDiff = ChessRules.inferTransition(start, e4.copySquares())
        assertTrue(validDiff is BoardTransition.ValidMove)
        assertEquals("e4", (validDiff as BoardTransition.ValidMove).san)

        // Corrupt board with impossible teleport
        val corrupted = start.withSquare(Square.fromAlgebraic("e5")!!, start.pieceAt(Square.fromAlgebraic("a1")!!))
        val invalidDiff = ChessRules.inferTransition(start, corrupted.copySquares())
        assertTrue(invalidDiff is BoardTransition.Invalid)
    }

    @Test
    fun embeddedEngineFindsMateInOne() = runTest {
        val engine = EmbeddedUciEngine()
        // White queen on h5 + bishop on c4 can play Qxf7#
        val fen = "r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4"
        val board = FenCodec.parse(fen).getOrThrow()
        val res = engine.analyze(board, EngineConfig(skillLevel = 20, moveTimeMs = 1500L, maxDepth = 4))
        assertTrue(res.isSuccess)
        assertEquals("h5f7", res.getOrThrow().bestMoveUci)
    }

    @Test
    fun boardLocatorFindsBoardsOfDifferentColorsAndPositions() {
        val locator = BoardLocator()

        // Test 1: Chess.com-like green/cream board centered in portrait phone frame
        val greenFrame = buildSyntheticBoardFrame(
            width = 360,
            height = 720,
            boardX = 18,
            boardY = 180,
            boardSize = 324,
            lightRgb = packRgb(235, 236, 208),
            darkRgb = packRgb(115, 149, 82),
            bgRgb = packRgb(38, 37, 34)
        )
        val foundGreen = locator.locate(greenFrame, AdapterRegistry.chessCom)
        assertNotNull("Expected locator to find green/cream board", foundGreen)
        assertEquals(0.05f, foundGreen!!.bounds.left, 0.08f)
        assertEquals(0.25f, foundGreen.bounds.top, 0.08f)

        // Test 2: Checkmate!-like wood/brown smaller board shifted lower
        val woodFrame = buildSyntheticBoardFrame(
            width = 360,
            height = 720,
            boardX = 36,
            boardY = 230,
            boardSize = 288,
            lightRgb = packRgb(240, 217, 181),
            darkRgb = packRgb(181, 136, 99),
            bgRgb = packRgb(20, 24, 30)
        )
        val foundWood = locator.locate(woodFrame, AdapterRegistry.splendChess)
        assertNotNull("Expected locator to find wood/brown board", foundWood)
        assertEquals(0.10f, foundWood!!.bounds.left, 0.09f)
        assertEquals(0.319f, foundWood.bounds.top, 0.09f)
    }

    @Test
    fun pieceClassifierExtractsAccurateBoardPalette() {
        val light = packRgb(240, 217, 181)
        val dark = packRgb(181, 136, 99)
        val frame = buildSyntheticBoardFrame(320, 320, 0, 0, 320, light, dark, packRgb(0, 0, 0))
        val palette = PieceClassifier().estimatePalette(frame, BoardBounds(0f, 0f, 1f, 1f))
        assertTrue(colorDistance(palette.lightRgb, light) < 5f)
        assertTrue(colorDistance(palette.darkRgb, dark) < 5f)
    }

    @Test
    fun adaptersMapCoordinatesAndPromotionsProperly() {
        val bounds = BoardBounds(0f, 0.25f, 1f, 0.75f)
        val (ax, ay) = bounds.squareCenterPx(Square.fromAlgebraic("a1")!!, BoardOrientation.WHITE_BOTTOM, 1000, 2000)
        assertEquals(62.5f, ax, 1f)
        assertEquals(1437.5f, ay, 1f)

        val (bx, by) = bounds.squareCenterPx(Square.fromAlgebraic("a1")!!, BoardOrientation.BLACK_BOTTOM, 1000, 2000)
        assertEquals(937.5f, bx, 1f)
        assertEquals(562.5f, by, 1f)

        val qTapChessCom = AdapterRegistry.chessCom.mapPromotionTapPx(
            Square.fromAlgebraic("e8")!!, PieceType.QUEEN, PieceColor.WHITE,
            BoardOrientation.WHITE_BOTTOM, bounds, 1000, 2000
        )
        val nTapChessCom = AdapterRegistry.chessCom.mapPromotionTapPx(
            Square.fromAlgebraic("e8")!!, PieceType.KNIGHT, PieceColor.WHITE,
            BoardOrientation.WHITE_BOTTOM, bounds, 1000, 2000
        )
        // Vertical stack on Chess.com: knight sits one square below queen
        assertEquals(qTapChessCom.first, nTapChessCom.first, 1f)
        assertTrue(nTapChessCom.second > qTapChessCom.second)

        val qTapSplend = AdapterRegistry.splendChess.mapPromotionTapPx(
            Square.fromAlgebraic("e8")!!, PieceType.QUEEN, PieceColor.WHITE,
            BoardOrientation.WHITE_BOTTOM, bounds, 1000, 2000
        )
        val rTapSplend = AdapterRegistry.splendChess.mapPromotionTapPx(
            Square.fromAlgebraic("e8")!!, PieceType.ROOK, PieceColor.WHITE,
            BoardOrientation.WHITE_BOTTOM, bounds, 1000, 2000
        )
        // Horizontal dialog on Checkmate!: rook sits to the right of queen at same Y
        assertEquals(qTapSplend.second, rTapSplend.second, 1f)
        assertTrue(rTapSplend.first > qTapSplend.first)
    }

    private fun buildSyntheticBoardFrame(
        width: Int,
        height: Int,
        boardX: Int,
        boardY: Int,
        boardSize: Int,
        lightRgb: Int,
        darkRgb: Int,
        bgRgb: Int
    ): ArrayImageBuffer {
        val pixels = IntArray(width * height) { bgRgb }
        val sq = boardSize / 8f
        for (y in boardY until (boardY + boardSize).coerceAtMost(height)) {
            val r = ((y - boardY) / sq).toInt().coerceIn(0, 7)
            for (x in boardX until (boardX + boardSize).coerceAtMost(width)) {
                val c = ((x - boardX) / sq).toInt().coerceIn(0, 7)
                pixels[y * width + x] = if ((r + c) % 2 == 0) lightRgb else darkRgb
            }
        }
        return ArrayImageBuffer(width, height, pixels)
    }
}
