package com.example.service

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LogCategory { INFO, VISION, ENGINE, TAP, ERROR }

data class ActivityLogEntry(
    val id: Long,
    val timestampMs: Long,
    val category: LogCategory,
    val message: String
)

enum class AutomationPhase(val label: String) {
    IDLE("Idle"),
    WAITING_FOR_APP("Waiting for Supported App"),
    CAPTURING("Capturing Screen"),
    STABILIZING("Waiting for Animation"),
    RECOGNIZING("Recognizing Board"),
    VALIDATING("Validating Position"),
    THINKING("Calculating Best Move"),
    EXECUTING("Executing Move"),
    VERIFYING("Verifying Board Update"),
    PAUSED("Paused"),
    EMERGENCY_STOPPED("Emergency Stopped"),
    ERROR("Stopped Safely")
}

/**
 * In-process communication bridge between ScreenCaptureService, ChessAccessibilityService,
 * AutomationCoordinator, and Compose UI. No IPC or network exposure.
 */
object ServiceBridge {

    private val _captureReady = MutableStateFlow(false)
    val captureReady: StateFlow<Boolean> = _captureReady.asStateFlow()

    private val _accessibilityConnected = MutableStateFlow(false)
    val accessibilityConnected: StateFlow<Boolean> = _accessibilityConnected.asStateFlow()

    private val _foregroundPackage = MutableStateFlow<String?>(null)
    val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()

    private val _screenSize = MutableStateFlow(1080 to 2400)
    val screenSize: StateFlow<Pair<Int, Int>> = _screenSize.asStateFlow()

    private val _latestFrame = MutableStateFlow<Pair<Long, Bitmap>?>(null)
    val latestFrame: StateFlow<Pair<Long, Bitmap>?> = _latestFrame.asStateFlow()

    @Volatile
    var captureServiceInstance: ScreenCaptureService? = null

    @Volatile
    var accessibilityServiceInstance: ChessAccessibilityService? = null

    @Volatile
    var onNotificationPause: (() -> Unit)? = null

    @Volatile
    var onNotificationResume: (() -> Unit)? = null

    @Volatile
    var onNotificationStop: (() -> Unit)? = null

    fun setCaptureReady(ready: Boolean) {
        _captureReady.value = ready
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _accessibilityConnected.value = connected
        if (!connected) _foregroundPackage.value = null
    }

    fun updateForegroundPackage(pkg: String?) {
        if (!pkg.isNullOrBlank()) {
            _foregroundPackage.value = pkg
        }
    }

    fun updateScreenSize(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            _screenSize.value = width to height
        }
    }

    fun publishFrame(bitmap: Bitmap) {
        _latestFrame.value = System.currentTimeMillis() to bitmap
    }

    fun clearFrame() {
        _latestFrame.value = null
    }
}
