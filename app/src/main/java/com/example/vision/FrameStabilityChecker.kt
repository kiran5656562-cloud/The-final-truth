package com.example.vision

import com.example.adapter.BoardBounds
import kotlin.math.abs

/**
 * Compares consecutive frames inside the chessboard region to confirm that piece-sliding
 * animations and modal transitions have finished before recognizing the board.
 */
class FrameStabilityChecker(
    private val meanDeltaThreshold: Float = 3.2f,
    private val requiredStableSamples: Int = 2
) {
    private var previousSample: FloatArray? = null
    private var stableStreak: Int = 0

    fun reset() {
        previousSample = null
        stableStreak = 0
    }

    /**
     * Returns true when the current frame is visually stable across [requiredStableSamples] checks.
     */
    fun update(buffer: ImageBuffer, bounds: BoardBounds): Boolean {
        val current = sampleGrid(buffer, bounds)
        val prev = previousSample
        previousSample = current

        if (prev == null || prev.size != current.size) {
            stableStreak = 0
            return false
        }

        var sumDiff = 0f
        for (i in current.indices) {
            sumDiff += abs(current[i] - prev[i])
        }
        val meanDelta = sumDiff / current.size

        if (meanDelta <= meanDeltaThreshold) {
            stableStreak++
        } else {
            stableStreak = 0
        }
        return stableStreak >= requiredStableSamples
    }

    private fun sampleGrid(buffer: ImageBuffer, bounds: BoardBounds): FloatArray {
        val grid = 24
        val out = FloatArray(grid * grid)
        var idx = 0
        for (gy in 0 until grid) {
            val ny = bounds.top + (gy + 0.5f) / grid * bounds.height
            val py = (ny * buffer.height).toInt().coerceIn(0, buffer.height - 1)
            for (gx in 0 until grid) {
                val nx = bounds.left + (gx + 0.5f) / grid * bounds.width
                val px = (nx * buffer.width).toInt().coerceIn(0, buffer.width - 1)
                out[idx++] = colorLuma(buffer.getPixel(px, py))
            }
        }
        return out
    }
}
