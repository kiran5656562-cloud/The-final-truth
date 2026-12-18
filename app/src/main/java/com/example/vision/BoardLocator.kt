package com.example.vision

import com.example.adapter.BoardAdapter
import com.example.adapter.BoardBounds
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class BoardLocateResult(
    val bounds: BoardBounds,
    val score: Float
)

/**
 * Automatically locates a square 8x8 chessboard anywhere in a screen frame regardless of
 * board theme colors, position, or scale.
 *
 * Uses a fast downscaled working buffer combining:
 * 1. Checkerboard alternating parity Fisher discriminant ratio across all 64 cells
 * 2. Periodic horizontal & vertical edge-energy alignment along the 9 grid lines
 * 3. Local edge refinement to snap tightly onto board boundaries
 */
class BoardLocator {

    fun locate(buffer: ImageBuffer, adapter: BoardAdapter? = null): BoardLocateResult? {
        val workW = min(220, buffer.width)
        val scale = buffer.width.toFloat() / workW
        val workH = max(1, (buffer.height / scale).toInt())

        val rgb = IntArray(workW * workH)
        val luma = FloatArray(workW * workH)
        for (y in 0 until workH) {
            val sy = (y * scale).toInt().coerceIn(0, buffer.height - 1)
            val rowOff = y * workW
            for (x in 0 until workW) {
                val sx = (x * scale).toInt().coerceIn(0, buffer.width - 1)
                val p = buffer.getPixel(sx, sy)
                rgb[rowOff + x] = p
                luma[rowOff + x] = colorLuma(p)
            }
        }

        val gradX = FloatArray(workW)
        val gradY = FloatArray(workH)
        for (y in 1 until workH - 1) {
            val rowOff = y * workW
            var rowSum = 0f
            for (x in 1 until workW - 1) {
                val dx = abs(luma[rowOff + x + 1] - luma[rowOff + x - 1])
                val dy = abs(luma[rowOff + workW + x] - luma[rowOff - workW + x])
                gradX[x] += dx
                rowSum += dy
            }
            gradY[y] = rowSum / workW
        }
        for (x in 0 until workW) gradX[x] /= workH

        val minSize = (min(workW, workH) * 0.42f).toInt().coerceAtLeast(48)
        val maxSize = min(workW, workH)
        val bandTop = ((adapter?.expectedVerticalBand?.start ?: 0.0f) * workH * 0.5f).toInt()
        val bandBottom = min(workH, ((adapter?.expectedVerticalBand?.endInclusive ?: 1.0f) * workH + workH * 0.12f).toInt())

        var bestScore = -1f
        var bestX = 0
        var bestY = 0
        var bestSize = maxSize

        // Coarse search across sizes (step 8% of width) and positions
        val sizeStep = max(6, (maxSize - minSize) / 10)
        var size = maxSize
        while (size >= minSize) {
            val xStep = if (size >= workW - 8) max(1, workW - size) else max(4, (workW - size) / 6)
            val yStep = max(6, workH / 28)

            var y = bandTop.coerceIn(0, (workH - size).coerceAtLeast(0))
            val yMax = (bandBottom - size).coerceIn(0, (workH - size).coerceAtLeast(0))
            while (y <= yMax) {
                var x = 0
                val xMax = (workW - size).coerceAtLeast(0)
                while (x <= xMax) {
                    val s = scoreCandidate(rgb, luma, gradX, gradY, workW, workH, x, y, size)
                    if (s > bestScore) {
                        bestScore = s
                        bestX = x
                        bestY = y
                        bestSize = size
                    }
                    if (xMax == 0) break
                    x += xStep
                }
                if (y == yMax) break
                y = min(y + yStep, yMax)
            }
            size -= sizeStep
        }

        // Local refinement around best candidate
        var rx = bestX
        var ry = bestY
        var rSize = bestSize
        val refineSteps = intArrayOf(6, 3, 1)
        for (step in refineSteps) {
            var improved = true
            var guard = 0
            while (improved && guard < 8) {
                improved = false
                guard++
                for (ds in intArrayOf(-step, 0, step)) {
                    val ns = (rSize + ds).coerceIn(minSize, maxSize)
                    for (dy in intArrayOf(-step, 0, step)) {
                        val ny = (ry + dy).coerceIn(0, workH - ns)
                        for (dx in intArrayOf(-step, 0, step)) {
                            val nx = (rx + dx).coerceIn(0, workW - ns)
                            if (nx == rx && ny == ry && ns == rSize) continue
                            val s = scoreCandidate(rgb, luma, gradX, gradY, workW, workH, nx, ny, ns)
                            if (s > bestScore + 0.002f) {
                                bestScore = s
                                rx = nx
                                ry = ny
                                rSize = ns
                                improved = true
                            }
                        }
                    }
                }
            }
        }

        if (bestScore < 0.35f) return null

        val bounds = BoardBounds(
            left = (rx.toFloat() / workW).coerceIn(0f, 1f),
            top = (ry.toFloat() / workH).coerceIn(0f, 1f),
            right = ((rx + rSize).toFloat() / workW).coerceIn(0f, 1f),
            bottom = ((ry + rSize).toFloat() / workH).coerceIn(0f, 1f)
        ).clamp()

        return BoardLocateResult(bounds, bestScore.coerceIn(0f, 1f))
    }

    private fun scoreCandidate(
        rgb: IntArray,
        luma: FloatArray,
        gradX: FloatArray,
        gradY: FloatArray,
        w: Int,
        h: Int,
        x0: Int,
        y0: Int,
        size: Int
    ): Float {
        if (x0 < 0 || y0 < 0 || x0 + size > w || y0 + size > h || size < 32) return 0f
        val sq = size / 8f

        // Sample corners of each of the 64 cells (avoids centered piece graphics!)
        val evenL = FloatArray(32)
        val oddL = FloatArray(32)
        var ei = 0
        var oi = 0

        var evenR = 0f; var evenG = 0f; var evenB = 0f
        var oddR = 0f; var oddG = 0f; var oddB = 0f
        val offsets = floatArrayOf(0.14f, 0.86f)

        var rowAltMatches = 0
        var colAltMatches = 0
        val cellLuma = FloatArray(64)

        for (r in 0..7) {
            for (c in 0..7) {
                var sumL = 0f
                var sumR = 0f; var sumG = 0f; var sumB = 0f
                var count = 0
                for (oy in offsets) {
                    val py = (y0 + (r + oy) * sq).toInt().coerceIn(0, h - 1)
                    val rowOff = py * w
                    for (ox in offsets) {
                        val px = (x0 + (c + ox) * sq).toInt().coerceIn(0, w - 1)
                        val p = rgb[rowOff + px]
                        sumL += luma[rowOff + px]
                        sumR += argbRed(p)
                        sumG += argbGreen(p)
                        sumB += argbBlue(p)
                        count++
                    }
                }
                val mL = sumL / count
                cellLuma[r * 8 + c] = mL
                if ((r + c) % 2 == 0) {
                    evenL[ei++] = mL
                    evenR += sumR / count; evenG += sumG / count; evenB += sumB / count
                } else {
                    oddL[oi++] = mL
                    oddR += sumR / count; oddG += sumG / count; oddB += sumB / count
                }
            }
        }

        evenR /= 32f; evenG /= 32f; evenB /= 32f
        oddR /= 32f; oddG /= 32f; oddB /= 32f
        val colorDiff = sqrt(
            (evenR - oddR) * (evenR - oddR) +
                (evenG - oddG) * (evenG - oddG) +
                (evenB - oddB) * (evenB - oddB)
        )
        if (colorDiff < 16f) return 0f

        val evenMean = evenL.average().toFloat()
        val oddMean = oddL.average().toFloat()
        val evenIsBright = evenMean > oddMean

        // Count checkerboard sign consistency across adjacent horizontal & vertical neighbors
        for (r in 0..7) {
            for (c in 0..6) {
                val a = cellLuma[r * 8 + c]
                val b = cellLuma[r * 8 + c + 1]
                val expectedAGreater = ((r + c) % 2 == 0) == evenIsBright
                if ((a > b && expectedAGreater) || (b > a && !expectedAGreater)) rowAltMatches++
            }
        }
        for (r in 0..6) {
            for (c in 0..7) {
                val a = cellLuma[r * 8 + c]
                val b = cellLuma[(r + 1) * 8 + c]
                val expectedAGreater = ((r + c) % 2 == 0) == evenIsBright
                if ((a > b && expectedAGreater) || (b > a && !expectedAGreater)) colAltMatches++
            }
        }

        val altRatio = (rowAltMatches + colAltMatches) / 112f

        // Compute internal variance of each parity (lower = cleaner uniform checkerboard)
        val evenVar = evenL.map { (it - evenMean) * (it - evenMean) }.average().toFloat()
        val oddVar = oddL.map { (it - oddMean) * (it - oddMean) }.average().toFloat()
        val stdSum = sqrt(evenVar) + sqrt(oddVar) + 8f
        val contrastScore = ((colorDiff / 75f).coerceIn(0f, 1f)) *
            ((abs(evenMean - oddMean) / stdSum).coerceIn(0f, 2.5f) / 2.5f)

        // Periodic grid boundary edge alignment along the 9 internal/outer lines
        var edgeOnGrid = 0f
        var edgeMidCell = 0f
        for (i in 0..8) {
            val gx = (x0 + i * sq).toInt().coerceIn(0, w - 1)
            val gy = (y0 + i * sq).toInt().coerceIn(0, h - 1)
            edgeOnGrid += gradX[gx] + gradY[gy]
            if (i < 8) {
                val mx = (x0 + (i + 0.5f) * sq).toInt().coerceIn(0, w - 1)
                val my = (y0 + (i + 0.5f) * sq).toInt().coerceIn(0, h - 1)
                edgeMidCell += gradX[mx] + gradY[my]
            }
        }
        val avgOn = edgeOnGrid / 9f
        val avgMid = (edgeMidCell / 8f).coerceAtLeast(1f)
        val gridRatio = ((avgOn / avgMid) - 0.85f).coerceIn(0f, 1.8f) / 1.8f

        // Slight preference for full-ish centered boards to prevent picking tiny 2x2 sub-grids
        val coverageBonus = (size.toFloat() / min(w, h)).coerceIn(0.4f, 1.0f)

        return (0.46f * altRatio + 0.24f * contrastScore + 0.22f * gridRatio + 0.08f * coverageBonus)
    }
}
