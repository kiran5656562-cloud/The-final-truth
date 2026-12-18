package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.example.adapter.BoardAdapter
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.chess.Move
import com.example.chess.PieceColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * AccessibilityService scoped strictly to Chess.com, Checkmate! (Splend Apps), and BoardPilot.
 * Performs explicit tap gestures ONLY when invoked by AutomationCoordinator after all safety
 * and confidence checks pass.
 */
class ChessAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        ServiceBridge.accessibilityServiceInstance = this
        ServiceBridge.setAccessibilityConnected(true)
        refreshScreenSize()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && !pkg.isNullOrBlank()) {
            ServiceBridge.updateForegroundPackage(pkg)
            refreshScreenSize()
        } else if (ServiceBridge.foregroundPackage.value == null && !pkg.isNullOrBlank()) {
            ServiceBridge.updateForegroundPackage(pkg)
        }
    }

    override fun onInterrupt() {
        ServiceBridge.onNotificationPause?.invoke()
    }

    override fun onDestroy() {
        ServiceBridge.accessibilityServiceInstance = null
        ServiceBridge.setAccessibilityConnected(false)
        super.onDestroy()
    }

    private fun refreshScreenSize() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        ServiceBridge.updateScreenSize(metrics.widthPixels, metrics.heightPixels)
    }

    fun queryActivePackage(): String? {
        return runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
            ?: ServiceBridge.foregroundPackage.value
    }

    suspend fun performTap(x: Float, y: Float, durationMs: Long = 55L): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        refreshScreenSize()
        val (sw, sh) = ServiceBridge.screenSize.value
        val cx = x.coerceIn(1f, (sw - 1).coerceAtLeast(1).toFloat())
        val cy = y.coerceIn(1f, (sh - 1).coerceAtLeast(1).toFloat())

        val path = Path().apply { moveTo(cx, cy) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(30L, 180L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        return suspendCancellableCoroutine { cont ->
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!dispatched && cont.isActive) cont.resume(false)
        }
    }

    /**
     * Executes a full chess move (source tap -> destination tap -> optional promotion dialog tap).
     * Returns true only if every required gesture completed without cancellation.
     */
    suspend fun executeMove(
        move: Move,
        side: PieceColor,
        orientation: BoardOrientation,
        bounds: BoardBounds,
        adapter: BoardAdapter,
        isCancelled: () -> Boolean
    ): Boolean {
        refreshScreenSize()
        val (sw, sh) = ServiceBridge.screenSize.value
        val (sx, sy) = bounds.squareCenterPx(move.from, orientation, sw, sh)
        val (dx, dy) = bounds.squareCenterPx(move.to, orientation, sw, sh)

        if (isCancelled()) return false
        if (!performTap(sx, sy)) return false

        delay(adapter.interTapDelayMs)
        if (isCancelled()) return false
        if (!performTap(dx, dy)) return false

        if (move.promotion != null) {
            delay(280L)
            if (isCancelled()) return false
            val (px, py) = adapter.mapPromotionTapPx(
                destination = move.to,
                promotion = move.promotion,
                side = side,
                orientation = orientation,
                bounds = bounds,
                screenWidth = sw,
                screenHeight = sh
            )
            if (!performTap(px, py)) return false
        }
        return true
    }
}
