package com.example.vision

import com.example.adapter.BoardAdapter
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.chess.BoardState
import com.example.chess.Piece
import com.example.chess.PieceColor
import com.example.chess.Square

/**
 * Coordinates automatic chessboard localization, 64-square classification, orientation inference,
 * structural validation, and confidence gating.
 */
class BoardRecognizer(
    private val locator: BoardLocator = BoardLocator(),
    private val classifier: PieceClassifier = PieceClassifier()
) {

    fun recognize(
        buffer: ImageBuffer,
        adapter: BoardAdapter,
        manualBounds: BoardBounds? = null,
        preferredOrientation: BoardOrientation = BoardOrientation.AUTO,
        confidenceThreshold: Float = 0.72f,
        templates: Map<Char, PieceSignature> = emptyMap()
    ): BoardRecognitionResult {
        val startMs = System.currentTimeMillis()

        val locateResult = if (manualBounds != null && manualBounds.isValid()) {
            BoardLocateResult(manualBounds.clamp(), 1.0f)
        } else {
            locator.locate(buffer, adapter)
        }

        if (locateResult == null) {
            return BoardRecognitionResult(
                squares = arrayOfNulls(64),
                boardBounds = null,
                detectedOrientation = BoardOrientation.WHITE_BOTTOM,
                squareResults = emptyList(),
                overallConfidence = 0f,
                structuralIssues = listOf("No 8x8 chessboard detected on screen"),
                lightSquareRgb = packRgb(235, 236, 208),
                darkSquareRgb = packRgb(115, 149, 82),
                isReliable = false,
                failureReason = "Board not found. Open a game or adjust calibration bounds.",
                processingMs = System.currentTimeMillis() - startMs,
                usedCalibratedTemplates = templates.isNotEmpty(),
                boardLocatorScore = 0f
            )
        }

        val bounds = locateResult.bounds
        val palette = classifier.estimatePalette(buffer, bounds)

        // First pass with White at bottom (or preferred orientation)
        val initialOrientation = if (preferredOrientation == BoardOrientation.AUTO) {
            BoardOrientation.WHITE_BOTTOM
        } else {
            preferredOrientation
        }

        var results = classifyAllSquares(buffer, bounds, initialOrientation, palette, adapter, templates)
        var resolvedOrientation = initialOrientation

        // Infer orientation automatically from white vs black piece rank distribution when AUTO
        if (preferredOrientation == BoardOrientation.AUTO) {
            var whiteRankSum = 0f
            var whiteCount = 0
            var blackRankSum = 0f
            var blackCount = 0
            for (r in results) {
                val p = r.piece ?: continue
                if (p.color == PieceColor.WHITE) {
                    whiteRankSum += r.square.rank
                    whiteCount++
                } else {
                    blackRankSum += r.square.rank
                    blackCount++
                }
            }
            if (whiteCount >= 3 && blackCount >= 3) {
                val whiteAvgRank = whiteRankSum / whiteCount
                val blackAvgRank = blackRankSum / blackCount
                // If white pieces sit significantly higher (rank > black), board is flipped (Black Bottom)
                if (whiteAvgRank > blackAvgRank + 1.0f) {
                    resolvedOrientation = BoardOrientation.BLACK_BOTTOM
                    results = classifyAllSquares(buffer, bounds, resolvedOrientation, palette, adapter, templates)
                }
            }
        }

        val squares = arrayOfNulls<Piece>(64)
        var occupiedConfSum = 0f
        var occupiedCount = 0
        var minOccupiedConf = 1f
        var totalConfSum = 0f

        for (sqRes in results) {
            squares[sqRes.square.index] = sqRes.piece
            totalConfSum += sqRes.confidence
            if (sqRes.piece != null) {
                occupiedConfSum += sqRes.confidence
                occupiedCount++
                if (sqRes.confidence < minOccupiedConf) minOccupiedConf = sqRes.confidence
            }
        }

        val avgAll = totalConfSum / 64f
        val avgOccupied = if (occupiedCount > 0) occupiedConfSum / occupiedCount else avgAll
        val rawConfidence = (avgAll * 0.35f + avgOccupied * 0.50f + minOccupiedConf * 0.15f)
            .coerceIn(0f, 1f)

        val tempState = BoardState(squares)
        val issues = tempState.validateStructuralIntegrity()
        val finalConfidence = if (issues.isEmpty()) rawConfidence else (rawConfidence * 0.55f)

        val isReliable = issues.isEmpty() && finalConfidence >= confidenceThreshold
        val failureReason = when {
            issues.isNotEmpty() -> issues.first()
            finalConfidence < confidenceThreshold ->
                "Confidence ${(finalConfidence * 100).toInt()}% is below threshold ${(confidenceThreshold * 100).toInt()}%"
            else -> null
        }

        return BoardRecognitionResult(
            squares = squares,
            boardBounds = bounds,
            detectedOrientation = resolvedOrientation,
            squareResults = results,
            overallConfidence = finalConfidence,
            structuralIssues = issues,
            lightSquareRgb = palette.lightRgb,
            darkSquareRgb = palette.darkRgb,
            isReliable = isReliable,
            failureReason = failureReason,
            processingMs = System.currentTimeMillis() - startMs,
            usedCalibratedTemplates = templates.isNotEmpty(),
            boardLocatorScore = locateResult.score
        )
    }

    fun learnTemplates(
        buffer: ImageBuffer,
        bounds: BoardBounds,
        orientation: BoardOrientation,
        adapter: BoardAdapter
    ): Map<Char, PieceSignature> {
        return classifier.learnTemplatesFromStartingBoard(buffer, bounds, orientation, adapter)
    }

    private fun classifyAllSquares(
        buffer: ImageBuffer,
        bounds: BoardBounds,
        orientation: BoardOrientation,
        palette: BoardPalette,
        adapter: BoardAdapter,
        templates: Map<Char, PieceSignature>
    ): List<SquareRecognitionResult> {
        val list = ArrayList<SquareRecognitionResult>(64)
        for (rank in 7 downTo 0) {
            for (file in 0..7) {
                val sq = Square(file, rank)
                list.add(
                    classifier.classifySquare(buffer, bounds, sq, orientation, palette, adapter, templates)
                )
            }
        }
        return list
    }
}
