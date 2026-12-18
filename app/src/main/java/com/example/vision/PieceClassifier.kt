package com.example.vision

import com.example.adapter.BoardAdapter
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.chess.Piece
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class BoardPalette(
    val lightRgb: Int,
    val darkRgb: Int
)

/**
 * Classifies all 64 chessboard squares on-device:
 * - Dynamically clusters light & dark square background colors (supports any board theme)
 * - Detects empty vs occupied squares + move highlight tints
 * - Distinguishes White vs Black pieces by interior foreground luminance relative to board contrast
 * - Matches piece type using:
 *   1. User-calibrated 16x16 piece signatures (when captured from the app's starting board)
 *   2. Structural Staunton silhouette heuristics (uncalibrated fallback with honest confidence)
 */
class PieceClassifier {

    /**
     * Learns the actual light & dark background RGB colors directly from the 4 corners
     * of each of the 64 squares using median clustering to resist pieces and highlights.
     */
    fun estimatePalette(buffer: ImageBuffer, bounds: BoardBounds): BoardPalette {
        val lightRs = ArrayList<Int>(128)
        val lightGs = ArrayList<Int>(128)
        val lightBs = ArrayList<Int>(128)
        val darkRs = ArrayList<Int>(128)
        val darkGs = ArrayList<Int>(128)
        val darkBs = ArrayList<Int>(128)

        val corners = arrayOf(
            0.09f to 0.09f,
            0.91f to 0.09f,
            0.09f to 0.91f,
            0.91f to 0.91f
        )

        for (row in 0..7) {
            for (col in 0..7) {
                val isLightGrid = (row + col) % 2 == 0
                for ((ox, oy) in corners) {
                    val nx = bounds.left + (col + ox) * bounds.squareWidth
                    val ny = bounds.top + (row + oy) * bounds.squareHeight
                    val px = (nx * buffer.width).toInt().coerceIn(0, buffer.width - 1)
                    val py = (ny * buffer.height).toInt().coerceIn(0, buffer.height - 1)
                    val p = buffer.getPixel(px, py)
                    if (isLightGrid) {
                        lightRs.add(argbRed(p)); lightGs.add(argbGreen(p)); lightBs.add(argbBlue(p))
                    } else {
                        darkRs.add(argbRed(p)); darkGs.add(argbGreen(p)); darkBs.add(argbBlue(p))
                    }
                }
            }
        }

        val rgbA = packRgb(median(lightRs), median(lightGs), median(lightBs))
        val rgbB = packRgb(median(darkRs), median(darkGs), median(darkBs))
        return if (colorLuma(rgbA) >= colorLuma(rgbB)) {
            BoardPalette(lightRgb = rgbA, darkRgb = rgbB)
        } else {
            BoardPalette(lightRgb = rgbB, darkRgb = rgbA)
        }
    }

    fun classifySquare(
        buffer: ImageBuffer,
        bounds: BoardBounds,
        square: Square,
        orientation: BoardOrientation,
        palette: BoardPalette,
        adapter: BoardAdapter,
        templates: Map<Char, PieceSignature>
    ): SquareRecognitionResult {
        val col = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - square.file else square.file
        val row = if (orientation == BoardOrientation.BLACK_BOTTOM) square.rank else 7 - square.rank

        val expectedBg = if (square.isLight) palette.lightRgb else palette.darkRgb
        val rawSqLeft = bounds.left + col * bounds.squareWidth
        val rawSqTop = bounds.top + row * bounds.squareHeight

        // Estimate this square's own corner background (handles yellow/green last-move highlights!)
        val cornerPixels = arrayOf(
            sampleNorm(buffer, rawSqLeft + 0.08f * bounds.squareWidth, rawSqTop + 0.08f * bounds.squareHeight),
            sampleNorm(buffer, rawSqLeft + 0.92f * bounds.squareWidth, rawSqTop + 0.08f * bounds.squareHeight),
            sampleNorm(buffer, rawSqLeft + 0.08f * bounds.squareWidth, rawSqTop + 0.92f * bounds.squareHeight),
            sampleNorm(buffer, rawSqLeft + 0.92f * bounds.squareWidth, rawSqTop + 0.92f * bounds.squareHeight)
        )
        val localBg = packRgb(
            median(cornerPixels.map { argbRed(it) }),
            median(cornerPixels.map { argbGreen(it) }),
            median(cornerPixels.map { argbBlue(it) })
        )
        val isHighlighted = colorDistance(localBg, expectedBg) > 22f

        val inset = adapter.squareCropInsetFraction.coerceIn(0.06f, 0.22f)
        val cropL = rawSqLeft + inset * bounds.squareWidth
        val cropT = rawSqTop + inset * bounds.squareHeight
        val cropW = bounds.squareWidth * (1f - 2f * inset)
        val cropH = bounds.squareHeight * (1f - 2f * inset)

        val grid = 16
        val mask = FloatArray(grid * grid)
        val fgLumas = ArrayList<Float>(160)
        val interiorLumas = ArrayList<Float>(80)
        var fgCount = 0
        var centerFg = 0

        val bgDistThreshold = adapter.foregroundColorDistance.coerceIn(22f, 65f)
        val rowCounts = FloatArray(8)
        val colCounts = FloatArray(8)

        var minGx = grid; var maxGx = -1; var minGy = grid; var maxGy = -1

        for (gy in 0 until grid) {
            val ny = cropT + (gy + 0.5f) / grid * cropH
            val py = (ny * buffer.height).toInt().coerceIn(0, buffer.height - 1)
            for (gx in 0 until grid) {
                val nx = cropL + (gx + 0.5f) / grid * cropW
                val px = (nx * buffer.width).toInt().coerceIn(0, buffer.width - 1)
                val p = buffer.getPixel(px, py)
                val distLocal = colorDistance(p, localBg)
                val distExpected = colorDistance(p, expectedBg)
                val isFg = if (isHighlighted) {
                    distLocal > bgDistThreshold * 0.85f
                } else {
                    distLocal > bgDistThreshold && distExpected > bgDistThreshold * 0.85f
                }
                if (isFg) {
                    mask[gy * grid + gx] = 1f
                    fgCount++
                    val lum = colorLuma(p)
                    fgLumas.add(lum)
                    rowCounts[gy / 2] += 1f
                    colCounts[gx / 2] += 1f
                    if (gx in 4..11 && gy in 4..11) {
                        centerFg++
                        interiorLumas.add(lum)
                    }
                    if (gx < minGx) minGx = gx
                    if (gx > maxGx) maxGx = gx
                    if (gy < minGy) minGy = gy
                    if (gy > maxGy) maxGy = gy
                }
            }
        }

        val fgRatio = fgCount / (grid * grid).toFloat()
        val centerRatio = centerFg / 64f

        // Empty square check
        if (fgRatio < 0.09f || centerRatio < 0.14f) {
            val emptyConf = if (fgRatio < 0.04f) 0.99f else (1f - fgRatio * 4f).coerceIn(0.75f, 0.97f)
            return SquareRecognitionResult(
                square = square,
                piece = null,
                confidence = emptyConf,
                isEmpty = true,
                isHighlighted = isHighlighted,
                fgRatio = fgRatio,
                meanFgLuma = 0f
            )
        }

        // Normalize profiles
        val normRow = FloatArray(8) { rowCounts[it] / 32f }
        val normCol = FloatArray(8) { colCounts[it] / 32f }
        val boxW = (maxGx - minGx + 1).coerceAtLeast(1)
        val boxH = (maxGy - minGy + 1).coerceAtLeast(1)
        val aspect = boxH.toFloat() / boxW.toFloat()

        // Horizontal symmetry across the 16x16 mask
        var symMatches = 0
        var symTotal = 0
        for (gy in 0 until grid) {
            for (gx in 0 until 8) {
                val a = mask[gy * grid + gx]
                val b = mask[gy * grid + (15 - gx)]
                if (a > 0.5f || b > 0.5f) {
                    symTotal++
                    if (a == b) symMatches++
                }
            }
        }
        val symmetry = if (symTotal > 0) symMatches.toFloat() / symTotal else 0.5f

        // Piece color: use upper-quartile luminance of interior pixels to resist dark outlines on white pieces
        val sortedLuma = (if (interiorLumas.size >= 10) interiorLumas else fgLumas).sorted()
        val q70 = sortedLuma[(sortedLuma.size * 0.70f).toInt().coerceIn(0, sortedLuma.lastIndex)]
        val q50 = sortedLuma[sortedLuma.size / 2]
        val pieceLuma = (q70 * 0.65f + q50 * 0.35f) / 255f

        val candidateSig = PieceSignature(
            pieceFenChar = '?',
            mask16 = mask,
            rowProfile = normRow,
            colProfile = normCol,
            aspectRatio = aspect,
            fillRatio = fgRatio,
            symmetry = symmetry,
            meanFgLuma = pieceLuma
        )

        // Classify using calibrated templates first if available
        if (templates.isNotEmpty()) {
            val match = matchAgainstTemplates(candidateSig, templates)
            if (match != null) {
                return SquareRecognitionResult(
                    square = square,
                    piece = match.first,
                    confidence = match.second,
                    isEmpty = false,
                    isHighlighted = isHighlighted,
                    fgRatio = fgRatio,
                    meanFgLuma = pieceLuma
                )
            }
        }

        // Uncalibrated geometric fallback
        val detectedColor = if (pieceLuma >= 0.56f) PieceColor.WHITE else PieceColor.BLACK
        val colorCertainty = (abs(pieceLuma - 0.56f) / 0.25f).coerceIn(0.45f, 1f)
        val (detectedType, typeConf) = classifyPieceTypeHeuristic(candidateSig)
        val combinedConf = (colorCertainty * 0.45f + typeConf * 0.55f).coerceIn(0.25f, 0.89f)

        return SquareRecognitionResult(
            square = square,
            piece = Piece(detectedColor, detectedType),
            confidence = combinedConf,
            isEmpty = false,
            isHighlighted = isHighlighted,
            fgRatio = fgRatio,
            meanFgLuma = pieceLuma
        )
    }

    private fun matchAgainstTemplates(
        sig: PieceSignature,
        templates: Map<Char, PieceSignature>
    ): Pair<Piece, Float>? {
        var bestChar: Char? = null
        var bestScore = -1f
        var secondScore = -1f

        for ((ch, tpl) in templates) {
            val score = similarity(sig, tpl)
            if (score > bestScore) {
                secondScore = bestScore
                bestScore = score
                bestChar = ch
            } else if (score > secondScore) {
                secondScore = score
            }
        }

        val piece = bestChar?.let { Piece.fromFenChar(it) } ?: return null
        val margin = (bestScore - secondScore).coerceAtLeast(0f)
        val confidence = (bestScore * 0.78f + min(margin * 2.2f, 0.22f)).coerceIn(0.15f, 0.99f)
        return piece to confidence
    }

    private fun similarity(a: PieceSignature, b: PieceSignature): Float {
        // IoU on 16x16 silhouette mask
        var inter = 0f
        var union = 0f
        for (i in 0 until 256) {
            val av = a.mask16[i]
            val bv = b.mask16[i]
            inter += min(av, bv)
            union += max(av, bv)
        }
        val iou = if (union > 0f) inter / union else 0f

        // L1 similarity on horizontal & vertical mass profiles
        var rowDiff = 0f
        var colDiff = 0f
        for (i in 0..7) {
            rowDiff += abs(a.rowProfile[i] - b.rowProfile[i])
            colDiff += abs(a.colProfile[i] - b.colProfile[i])
        }
        val rowSim = (1f - rowDiff / 4f).coerceIn(0f, 1f)
        val colSim = (1f - colDiff / 4f).coerceIn(0f, 1f)

        // Luminance match separates white vs black piece sets cleanly
        val lumaSim = (1f - abs(a.meanFgLuma - b.meanFgLuma) * 2.4f).coerceIn(0f, 1f)
        val fillSim = (1f - abs(a.fillRatio - b.fillRatio) * 3.0f).coerceIn(0f, 1f)

        return (0.44f * iou + 0.14f * rowSim + 0.10f * colSim + 0.24f * lumaSim + 0.08f * fillSim)
    }

    private fun classifyPieceTypeHeuristic(sig: PieceSignature): Pair<PieceType, Float> {
        val topMass = sig.rowProfile[0] + sig.rowProfile[1]
        val upperMid = sig.rowProfile[2] + sig.rowProfile[3]
        val lowerMid = sig.rowProfile[4] + sig.rowProfile[5]
        val baseMass = sig.rowProfile[6] + sig.rowProfile[7]
        val total = (topMass + upperMid + lowerMid + baseMass).coerceAtLeast(0.01f)
        val topRatio = topMass / total
        val baseRatio = baseMass / total

        return when {
            // Compact low height -> Pawn
            sig.fillRatio < 0.34f && topRatio < 0.14f -> PieceType.PAWN to 0.72f
            // Strongly asymmetric head/neck -> Knight
            sig.symmetry < 0.70f -> PieceType.KNIGHT to 0.70f
            // Flat broad top & heavy square body -> Rook
            topRatio > 0.22f && baseRatio > 0.25f && sig.fillRatio in 0.36f..0.54f -> PieceType.ROOK to 0.64f
            // Very high fill & wide crown -> Queen
            sig.fillRatio >= 0.50f && topRatio > 0.19f -> PieceType.QUEEN to 0.62f
            // Tall peak & heavy base -> King
            topRatio in 0.14f..0.22f && sig.fillRatio >= 0.44f && sig.aspectRatio >= 1.10f -> PieceType.KING to 0.60f
            // Tapered silhouette -> Bishop
            else -> PieceType.BISHOP to 0.56f
        }
    }

    /**
     * Extracts and averages all 12 piece prototypes directly from a starting-position screenshot.
     * Averaging duplicate starting pieces (8 pawns, 2 rooks, 2 knights, 2 bishops) produces
     * resilient, theme-specific templates that adapt to Chess.com, Checkmate!, or any custom board.
     */
    fun learnTemplatesFromStartingBoard(
        buffer: ImageBuffer,
        bounds: BoardBounds,
        orientation: BoardOrientation,
        adapter: BoardAdapter
    ): Map<Char, PieceSignature> {
        val palette = estimatePalette(buffer, bounds)
        val buckets = mutableMapOf<Char, MutableList<PieceSignature>>()

        val startingLayout = mapOf(
            // Rank 1 (White)
            Square(0, 0) to 'R', Square(1, 0) to 'N', Square(2, 0) to 'B', Square(3, 0) to 'Q',
            Square(4, 0) to 'K', Square(5, 0) to 'B', Square(6, 0) to 'N', Square(7, 0) to 'R',
            // Rank 8 (Black)
            Square(0, 7) to 'r', Square(1, 7) to 'n', Square(2, 7) to 'b', Square(3, 7) to 'q',
            Square(4, 7) to 'k', Square(5, 7) to 'b', Square(6, 7) to 'n', Square(7, 7) to 'r'
        )

        val fullMap = startingLayout.toMutableMap()
        for (f in 0..7) {
            fullMap[Square(f, 1)] = 'P'
            fullMap[Square(f, 6)] = 'p'
        }

        for ((sq, fenChar) in fullMap) {
            val sig = extractSignature(buffer, bounds, sq, orientation, palette, adapter) ?: continue
            buckets.getOrPut(fenChar) { mutableListOf() }.add(sig)
        }

        val averaged = mutableMapOf<Char, PieceSignature>()
        for ((ch, list) in buckets) {
            if (list.isEmpty()) continue
            val avgMask = FloatArray(256)
            val avgRow = FloatArray(8)
            val avgCol = FloatArray(8)
            var avgAspect = 0f; var avgFill = 0f; var avgSym = 0f; var avgLuma = 0f
            for (s in list) {
                for (i in 0 until 256) avgMask[i] += s.mask16[i]
                for (i in 0..7) {
                    avgRow[i] += s.rowProfile[i]
                    avgCol[i] += s.colProfile[i]
                }
                avgAspect += s.aspectRatio
                avgFill += s.fillRatio
                avgSym += s.symmetry
                avgLuma += s.meanFgLuma
            }
            val n = list.size.toFloat()
            for (i in 0 until 256) avgMask[i] /= n
            for (i in 0..7) {
                avgRow[i] /= n
                avgCol[i] /= n
            }
            averaged[ch] = PieceSignature(
                pieceFenChar = ch,
                mask16 = avgMask,
                rowProfile = avgRow,
                colProfile = avgCol,
                aspectRatio = avgAspect / n,
                fillRatio = avgFill / n,
                symmetry = avgSym / n,
                meanFgLuma = avgLuma / n
            )
        }
        return averaged
    }

    private fun extractSignature(
        buffer: ImageBuffer,
        bounds: BoardBounds,
        square: Square,
        orientation: BoardOrientation,
        palette: BoardPalette,
        adapter: BoardAdapter
    ): PieceSignature? {
        val col = if (orientation == BoardOrientation.BLACK_BOTTOM) 7 - square.file else square.file
        val row = if (orientation == BoardOrientation.BLACK_BOTTOM) square.rank else 7 - square.rank
        val expectedBg = if (square.isLight) palette.lightRgb else palette.darkRgb

        val rawSqLeft = bounds.left + col * bounds.squareWidth
        val rawSqTop = bounds.top + row * bounds.squareHeight
        val inset = adapter.squareCropInsetFraction.coerceIn(0.06f, 0.22f)
        val cropL = rawSqLeft + inset * bounds.squareWidth
        val cropT = rawSqTop + inset * bounds.squareHeight
        val cropW = bounds.squareWidth * (1f - 2f * inset)
        val cropH = bounds.squareHeight * (1f - 2f * inset)

        val grid = 16
        val mask = FloatArray(256)
        val rowCounts = FloatArray(8)
        val colCounts = FloatArray(8)
        val lumas = ArrayList<Float>(128)
        var fg = 0
        var minGx = grid; var maxGx = -1; var minGy = grid; var maxGy = -1

        for (gy in 0 until grid) {
            val py = ((cropT + (gy + 0.5f) / grid * cropH) * buffer.height).toInt().coerceIn(0, buffer.height - 1)
            for (gx in 0 until grid) {
                val px = ((cropL + (gx + 0.5f) / grid * cropW) * buffer.width).toInt().coerceIn(0, buffer.width - 1)
                val p = buffer.getPixel(px, py)
                if (colorDistance(p, expectedBg) > adapter.foregroundColorDistance) {
                    mask[gy * grid + gx] = 1f
                    fg++
                    lumas.add(colorLuma(p))
                    rowCounts[gy / 2] += 1f
                    colCounts[gx / 2] += 1f
                    if (gx < minGx) minGx = gx
                    if (gx > maxGx) maxGx = gx
                    if (gy < minGy) minGy = gy
                    if (gy > maxGy) maxGy = gy
                }
            }
        }

        if (fg < 16) return null
        val sorted = lumas.sorted()
        val q70 = sorted[(sorted.size * 0.70f).toInt().coerceIn(0, sorted.lastIndex)]
        val q50 = sorted[sorted.size / 2]
        val symMatches = (0 until grid).sumOf { gy ->
            (0 until 8).count { gx -> mask[gy * grid + gx] == mask[gy * grid + (15 - gx)] }
        }
        val aspect = (maxGy - minGy + 1).coerceAtLeast(1).toFloat() /
            (maxGx - minGx + 1).coerceAtLeast(1).toFloat()

        return PieceSignature(
            pieceFenChar = '?',
            mask16 = mask,
            rowProfile = FloatArray(8) { rowCounts[it] / 32f },
            colProfile = FloatArray(8) { colCounts[it] / 32f },
            aspectRatio = aspect,
            fillRatio = fg / 256f,
            symmetry = symMatches / 128f,
            meanFgLuma = (q70 * 0.65f + q50 * 0.35f) / 255f
        )
    }

    private fun sampleNorm(buffer: ImageBuffer, nx: Float, ny: Float): Int {
        val px = (nx * buffer.width).toInt().coerceIn(0, buffer.width - 1)
        val py = (ny * buffer.height).toInt().coerceIn(0, buffer.height - 1)
        return buffer.getPixel(px, py)
    }

    private fun median(values: List<Int>): Int {
        if (values.isEmpty()) return 128
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }
}
