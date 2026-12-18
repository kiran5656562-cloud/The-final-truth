package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.adapter.BoardBounds
import com.example.ui.theme.BrassPrimary
import com.example.ui.theme.EmeraldOk
import com.example.vision.SquareRecognitionResult

@Composable
fun CalibrationOverlay(
    bitmap: Bitmap,
    bounds: BoardBounds,
    squareResults: List<SquareRecognitionResult>,
    modifier: Modifier = Modifier
) {
    val imgBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val aspect = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)).coerceIn(0.42f, 1.8f)

    Box(
        modifier = modifier
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
    ) {
        Image(
            bitmap = imgBitmap,
            contentDescription = stringResource(R.string.cd_calibration_image),
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val l = bounds.left * size.width
            val t = bounds.top * size.height
            val w = bounds.width * size.width
            val h = bounds.height * size.height
            val sqW = w / 8f
            val sqH = h / 8f

            // Outer dimming mask
            val mask = Color(0x70000000)
            drawRect(mask, Offset(0f, 0f), Size(size.width, t))
            drawRect(mask, Offset(0f, t + h), Size(size.width, (size.height - t - h).coerceAtLeast(0f)))
            drawRect(mask, Offset(0f, t), Size(l, h))
            drawRect(mask, Offset(l + w, t), Size((size.width - l - w).coerceAtLeast(0f), h))

            // 8x8 internal grid
            for (i in 1..7) {
                drawLine(
                    color = BrassPrimary.copy(alpha = 0.72f),
                    start = Offset(l + i * sqW, t),
                    end = Offset(l + i * sqW, t + h),
                    strokeWidth = 1.5.dp.toPx()
                )
                drawLine(
                    color = BrassPrimary.copy(alpha = 0.72f),
                    start = Offset(l, t + i * sqH),
                    end = Offset(l + w, t + i * sqH),
                    strokeWidth = 1.5.dp.toPx()
                )
            }

            // Highlight uncertain squares if recognition ran
            if (squareResults.size == 64) {
                for (sr in squareResults) {
                    if (!sr.isEmpty && sr.confidence < 0.72f) {
                        val idx = squareResults.indexOf(sr)
                        val row = idx / 8
                        val col = idx % 8
                        drawRect(
                            color = Color(0x44EF5350),
                            topLeft = Offset(l + col * sqW, t + row * sqH),
                            size = Size(sqW, sqH)
                        )
                    }
                }
            }

            // Primary border frame
            drawRect(
                color = EmeraldOk,
                topLeft = Offset(l, t),
                size = Size(w, h),
                style = Stroke(width = 2.5.dp.toPx())
            )

            // Tactical corner reticle brackets
            val arm = minOf(sqW, sqH) * 0.65f
            val stroke = 4.dp.toPx()
            val corners = listOf(
                Triple(Offset(l, t), Offset(l + arm, t), Offset(l, t + arm)),
                Triple(Offset(l + w, t), Offset(l + w - arm, t), Offset(l + w, t + arm)),
                Triple(Offset(l, t + h), Offset(l + arm, t + h), Offset(l, t + h - arm)),
                Triple(Offset(l + w, t + h), Offset(l + w - arm, t + h), Offset(l + w, t + h - arm))
            )
            for ((origin, hEnd, vEnd) in corners) {
                drawLine(BrassPrimary, origin, hEnd, stroke, cap = StrokeCap.Round)
                drawLine(BrassPrimary, origin, vEnd, stroke, cap = StrokeCap.Round)
            }
        }
    }
}
