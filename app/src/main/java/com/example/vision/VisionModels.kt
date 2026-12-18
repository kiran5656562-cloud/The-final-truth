package com.example.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.chess.Piece
import com.example.chess.Square

/**
 * Lightweight pixel buffer abstraction so the computer-vision pipeline runs identically on
 * Android Bitmaps and inside local JVM unit tests.
 */
interface ImageBuffer {
    val width: Int
    val height: Int
    fun getPixel(x: Int, y: Int): Int
}

class BitmapImageBuffer(private val bitmap: Bitmap) : ImageBuffer {
    override val width: Int = bitmap.width
    override val height: Int = bitmap.height
    private val pixels: IntArray = IntArray(width * height).also {
        bitmap.getPixels(it, 0, width, 0, 0, width, height)
    }

    override fun getPixel(x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return pixels[cy * width + cx]
    }
}

class ArrayImageBuffer(
    override val width: Int,
    override val height: Int,
    private val pixels: IntArray
) : ImageBuffer {
    init {
        require(pixels.size == width * height) { "Pixel array size must match width * height" }
    }

    override fun getPixel(x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return pixels[cy * width + cx]
    }
}

fun argbRed(color: Int): Int = (color shr 16) and 0xFF
fun argbGreen(color: Int): Int = (color shr 8) and 0xFF
fun argbBlue(color: Int): Int = color and 0xFF

fun packRgb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or ((r.coerceIn(0, 255)) shl 16) or ((g.coerceIn(0, 255)) shl 8) or (b.coerceIn(0, 255))

fun colorLuma(argb: Int): Float =
    0.299f * argbRed(argb) + 0.587f * argbGreen(argb) + 0.114f * argbBlue(argb)

fun colorDistance(c1: Int, c2: Int): Float {
    val dr = (argbRed(c1) - argbRed(c2)).toFloat()
    val dg = (argbGreen(c1) - argbGreen(c2)).toFloat()
    val db = (argbBlue(c1) - argbBlue(c2)).toFloat()
    return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
}

/**
 * Serialized 16x16 piece silhouette & feature signature learned during board calibration.
 */
data class PieceSignature(
    val pieceFenChar: Char,
    val mask16: FloatArray,         // 256 normalized foreground occupancy values [0..1]
    val rowProfile: FloatArray,     // 8 horizontal band densities [top..bottom]
    val colProfile: FloatArray,     // 8 vertical band densities [left..right]
    val aspectRatio: Float,         // bounding height / width
    val fillRatio: Float,           // total foreground / square area
    val symmetry: Float,            // left-right mirror similarity [0..1]
    val meanFgLuma: Float           // normalized foreground luminance [0..1]
) {
    fun encodeCompact(): String {
        val maskStr = mask16.joinToString(",") { "%.2f".format(it) }
        val rowStr = rowProfile.joinToString(",") { "%.3f".format(it) }
        val colStr = colProfile.joinToString(",") { "%.3f".format(it) }
        return listOf(
            pieceFenChar,
            maskStr,
            rowStr,
            colStr,
            "%.3f".format(aspectRatio),
            "%.3f".format(fillRatio),
            "%.3f".format(symmetry),
            "%.3f".format(meanFgLuma)
        ).joinToString("|")
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PieceSignature) return false
        return pieceFenChar == other.pieceFenChar &&
            mask16.contentEquals(other.mask16) &&
            rowProfile.contentEquals(other.rowProfile) &&
            colProfile.contentEquals(other.colProfile)
    }

    override fun hashCode(): Int {
        var r = pieceFenChar.hashCode()
        r = 31 * r + mask16.contentHashCode()
        return r
    }

    companion object {
        fun decodeCompact(raw: String): PieceSignature? = runCatching {
            val parts = raw.split("|")
            if (parts.size != 8) return null
            val ch = parts[0].first()
            val mask = parts[1].split(",").map { it.toFloat() }.toFloatArray()
            val row = parts[2].split(",").map { it.toFloat() }.toFloatArray()
            val col = parts[3].split(",").map { it.toFloat() }.toFloatArray()
            if (mask.size != 256 || row.size != 8 || col.size != 8) return null
            PieceSignature(
                pieceFenChar = ch,
                mask16 = mask,
                rowProfile = row,
                colProfile = col,
                aspectRatio = parts[4].toFloat(),
                fillRatio = parts[5].toFloat(),
                symmetry = parts[6].toFloat(),
                meanFgLuma = parts[7].toFloat()
            )
        }.getOrNull()
    }
}

data class SquareRecognitionResult(
    val square: Square,
    val piece: Piece?,
    val confidence: Float,
    val isEmpty: Boolean,
    val isHighlighted: Boolean,
    val fgRatio: Float,
    val meanFgLuma: Float
)

data class BoardRecognitionResult(
    val squares: Array<Piece?>,
    val boardBounds: BoardBounds?,
    val detectedOrientation: BoardOrientation,
    val squareResults: List<SquareRecognitionResult>,
    val overallConfidence: Float,
    val structuralIssues: List<String>,
    val lightSquareRgb: Int,
    val darkSquareRgb: Int,
    val isReliable: Boolean,
    val failureReason: String? = null,
    val processingMs: Long = 0L,
    val usedCalibratedTemplates: Boolean = false,
    val boardLocatorScore: Float = 0f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BoardRecognitionResult) return false
        return squares.contentEquals(other.squares) &&
            boardBounds == other.boardBounds &&
            overallConfidence == other.overallConfidence &&
            isReliable == other.isReliable
    }

    override fun hashCode(): Int {
        var r = squares.contentHashCode()
        r = 31 * r + overallConfidence.hashCode()
        return r
    }
}
