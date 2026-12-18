package com.example.service

import android.content.Context
import android.graphics.Bitmap
import com.example.adapter.AdapterRegistry
import com.example.adapter.BoardAdapter
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.chess.BoardState
import com.example.chess.BoardTransition
import com.example.chess.ChessRules
import com.example.chess.EngineAnalysis
import com.example.chess.EngineConfig
import com.example.chess.EngineManager
import com.example.chess.FenCodec
import com.example.chess.GameStatus
import com.example.chess.Move
import com.example.chess.PieceColor
import com.example.data.AutomationPreferences
import com.example.data.CalibrationStore
import com.example.vision.BitmapImageBuffer
import com.example.vision.BoardRecognitionResult
import com.example.vision.BoardRecognizer
import com.example.vision.FrameStabilityChecker
import com.example.vision.PieceSignature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class AutomationSnapshot(
    val phase: AutomationPhase = AutomationPhase.IDLE,
    val detectedPackage: String? = null,
    val detectedAdapterName: String = "None",
    val recognitionStatus: String = "Waiting for frame",
    val board: BoardState = BoardState.starting(),
    val detectedFen: String = BoardState.STARTING_FEN,
    val detectedOrientation: BoardOrientation = BoardOrientation.WHITE_BOTTOM,
    val detectedBounds: BoardBounds? = null,
    val confidence: Float = 0f,
    val isBoardReliable: Boolean = false,
    val usedCalibratedTemplates: Boolean = false,
    val gameStatus: GameStatus = GameStatus.Ongoing,
    val lastRecognizedMoveSan: String = "—",
    val lastRecognizedMoveUci: String = "",
    val moveHistorySan: List<String> = emptyList(),
    val engineAnalysis: EngineAnalysis? = null,
    val engineBackendName: String = "",
    val isNativeStockfish: Boolean = false,
    val lastError: String? = null,
    val lastTapTimestampMs: Long = 0L,
    val totalAutomatedMoves: Int = 0
)

/**
 * Safety-first automation loop coordinating MediaProjection capture, animation stability checks,
 * computer-vision board recognition, move legality validation, UCI engine search, tap execution,
 * and post-move verification.
 */
class AutomationCoordinator(
    private val context: Context,
    private val calibrationStore: CalibrationStore,
    private val engineManager: EngineManager,
    private val recognizer: BoardRecognizer = BoardRecognizer()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null
    private val paused = AtomicBoolean(false)
    private val emergencyStopped = AtomicBoolean(false)
    private val logSeq = AtomicLong(1L)
    private val stabilityChecker = FrameStabilityChecker(meanDeltaThreshold = 3.5f, requiredStableSamples = 2)

    private var positionCounts = mutableMapOf<String, Int>()
    private var lastExecutedMoveKey: String? = null
    private var hasSyncedInitialBoard = false

    private val _state = MutableStateFlow(
        AutomationSnapshot(
            engineBackendName = engineManager.backendName,
            isNativeStockfish = engineManager.isNativeStockfish
        )
    )
    val state: StateFlow<AutomationSnapshot> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<ActivityLogEntry>>(emptyList())
    val logs: StateFlow<List<ActivityLogEntry>> = _logs.asStateFlow()

    init {
        ServiceBridge.onNotificationPause = { pause() }
        ServiceBridge.onNotificationResume = { resume() }
        ServiceBridge.onNotificationStop = { emergencyStop("Stopped from notification") }
        log(LogCategory.INFO, "BoardPilot ready. Engine: ${engineManager.backendName}")
    }

    fun start() {
        if (!ServiceBridge.captureReady.value) {
            setError("Screen capture permission is required before starting.")
            return
        }
        if (!ServiceBridge.accessibilityConnected.value) {
            setError("Accessibility service must be enabled before automatic play can start.")
            return
        }
        emergencyStopped.set(false)
        paused.set(false)
        lastExecutedMoveKey = null
        hasSyncedInitialBoard = false
        stabilityChecker.reset()
        _state.update { it.copy(phase = AutomationPhase.WAITING_FOR_APP, lastError = null) }
        log(LogCategory.INFO, "Automatic play started. Open Chess.com or Checkmate! against a computer opponent.")
        ScreenCaptureService.updateStatus(context, "BoardPilot Active", false)

        loopJob?.cancel()
        loopJob = scope.launch { runAutomationLoop() }
    }

    fun pause() {
        if (loopJob?.isActive != true) return
        paused.set(true)
        engineManager.stop()
        _state.update { it.copy(phase = AutomationPhase.PAUSED) }
        log(LogCategory.INFO, "Automation paused by user.")
        ScreenCaptureService.updateStatus(context, "BoardPilot Paused", true)
    }

    fun resume() {
        if (emergencyStopped.get()) {
            start()
            return
        }
        if (loopJob?.isActive != true) {
            start()
            return
        }
        paused.set(false)
        stabilityChecker.reset()
        _state.update { it.copy(phase = AutomationPhase.CAPTURING, lastError = null) }
        log(LogCategory.INFO, "Automation resumed.")
        ScreenCaptureService.updateStatus(context, "BoardPilot Active", false)
    }

    fun emergencyStop(reason: String = "Emergency STOP pressed") {
        emergencyStopped.set(true)
        paused.set(true)
        engineManager.stop()
        loopJob?.cancel()
        loopJob = null
        stabilityChecker.reset()
        _state.update {
            it.copy(
                phase = AutomationPhase.EMERGENCY_STOPPED,
                recognitionStatus = "Halted",
                lastError = reason
            )
        }
        log(LogCategory.ERROR, "EMERGENCY STOP: $reason")
        ScreenCaptureService.updateStatus(context, "BoardPilot Stopped", true)
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun applyManualBoardCorrection(newBoard: BoardState) {
        hasSyncedInitialBoard = true
        lastExecutedMoveKey = null
        positionCounts = mutableMapOf(newBoard.positionKey() to 1)
        val status = ChessRules.evaluateGameStatus(newBoard, positionCounts)
        _state.update {
            it.copy(
                board = newBoard,
                detectedFen = newBoard.toFen(),
                gameStatus = status,
                isBoardReliable = newBoard.validateStructuralIntegrity().isEmpty(),
                recognitionStatus = "Manually corrected",
                lastError = null
            )
        }
        log(LogCategory.INFO, "Position manually updated: ${newBoard.toFen()}")
    }

    fun updateOrientationPreference(orientation: BoardOrientation) {
        _state.update { it.copy(detectedOrientation = orientation) }
    }

    fun logEvent(category: LogCategory, message: String) {
        log(category, message)
    }

    /**
     * Runs a single real recognition pass on a provided [Bitmap] (used by Photo Picker import,
     * live snapshot inspection, and calibration preview).
     */
    suspend fun recognizeBitmap(
        bitmap: Bitmap,
        adapter: BoardAdapter,
        manualBounds: BoardBounds? = null,
        orientationOverride: BoardOrientation? = null
    ): BoardRecognitionResult {
        val cal = calibrationStore.loadCalibration(adapter.id, adapter.packageName)
        val templates = calibrationStore.loadTemplates(adapter.id)
        val result = recognizer.recognize(
            buffer = BitmapImageBuffer(bitmap),
            adapter = adapter,
            manualBounds = manualBounds ?: cal.bounds,
            preferredOrientation = orientationOverride ?: cal.preferredOrientation,
            confidenceThreshold = cal.confidenceThreshold,
            templates = templates
        )
        applyRecognitionToSnapshot(result, adapter, adapter.packageName)
        return result
    }

    suspend fun analyzeCurrentPosition(
        board: BoardState,
        config: EngineConfig
    ): Result<EngineAnalysis> {
        log(LogCategory.ENGINE, "Analyzing (${engineManager.backendName}, skill ${config.skillLevel})…")
        val res = engineManager.analyze(board, config) { info ->
            _state.update { it.copy(engineAnalysis = info) }
        }
        res.onSuccess { info ->
            _state.update { it.copy(engineAnalysis = info) }
            log(
                LogCategory.ENGINE,
                "Best: ${info.bestMoveSan} (${info.bestMoveUci}) • eval ${info.formatEval(board.sideToMove)} • d${info.depth}"
            )
        }.onFailure { err ->
            log(LogCategory.ERROR, "Engine error: ${err.message}")
        }
        return res
    }

    private suspend fun runAutomationLoop() {
        try {
            while (!emergencyStopped.get()) {
                if (paused.get()) {
                    delay(200L)
                    continue
                }

                val captureService = ServiceBridge.captureServiceInstance
                val a11yService = ServiceBridge.accessibilityServiceInstance
                if (captureService == null || !ServiceBridge.captureReady.value) {
                    setError("MediaProjection session ended.")
                    return
                }
                if (a11yService == null || !ServiceBridge.accessibilityConnected.value) {
                    setError("AccessibilityService disconnected.")
                    return
                }

                val prefs = calibrationStore.automationPrefsFlow.first()
                val activePkg = a11yService.queryActivePackage()
                val isSupported = AdapterRegistry.isSupportedExternalApp(activePkg)

                if (!isSupported) {
                    _state.update {
                        it.copy(
                            phase = AutomationPhase.WAITING_FOR_APP,
                            detectedPackage = activePkg,
                            detectedAdapterName = if (activePkg == null) "None" else "Unsupported ($activePkg)",
                            recognitionStatus = "Switch to Chess.com or Checkmate!"
                        )
                    }
                    stabilityChecker.reset()
                    delay(450L)
                    continue
                }

                val adapter = AdapterRegistry.resolve(activePkg)
                val cal = calibrationStore.loadCalibration(adapter.id, adapter.packageName)
                val templates = calibrationStore.loadTemplates(adapter.id)
                val confThreshold = cal.confidenceThreshold.coerceAtLeast(prefs.globalConfidenceThreshold)

                _state.update {
                    it.copy(
                        phase = AutomationPhase.CAPTURING,
                        detectedPackage = activePkg,
                        detectedAdapterName = adapter.displayName
                    )
                }

                val frameTimestamp = System.currentTimeMillis()
                val bitmap = captureService.captureSingleFrame()
                if (bitmap == null) {
                    delay(220L)
                    continue
                }

                val buffer = BitmapImageBuffer(bitmap)
                val boundsForStability = cal.bounds ?: BoardBounds(0.02f, 0.20f, 0.98f, 0.80f)
                if (!stabilityChecker.update(buffer, boundsForStability)) {
                    _state.update {
                        it.copy(
                            phase = AutomationPhase.STABILIZING,
                            recognitionStatus = "Waiting for animation to settle…"
                        )
                    }
                    delay(180L)
                    continue
                }

                _state.update { it.copy(phase = AutomationPhase.RECOGNIZING) }
                val rec = recognizer.recognize(
                    buffer = buffer,
                    adapter = adapter,
                    manualBounds = cal.bounds,
                    preferredOrientation = cal.preferredOrientation,
                    confidenceThreshold = confThreshold,
                    templates = templates
                )

                applyRecognitionToSnapshot(rec, adapter, activePkg)

                if (!rec.isReliable || rec.boardBounds == null) {
                    val reason = rec.failureReason ?: "Uncertain board recognition"
                    log(LogCategory.VISION, "Paused safely: $reason")
                    pauseForSafety(reason)
                    continue
                }

                // Update internal board model and validate legality of board changes
                _state.update { it.copy(phase = AutomationPhase.VALIDATING) }
                val currentBoard = if (!hasSyncedInitialBoard) {
                    val initialSide = inferInitialTurn(rec.squares, prefs.playAs)
                    val fresh = BoardState(
                        squares = rec.squares,
                        sideToMove = initialSide,
                        castling = FenCodec.inferCastlingRights(rec.squares)
                    )
                    positionCounts = mutableMapOf(fresh.positionKey() to 1)
                    hasSyncedInitialBoard = true
                    log(LogCategory.VISION, "Synced initial board (${fresh.sideToMove.displayName} to move, ${(rec.overallConfidence * 100).toInt()}%)")
                    fresh
                } else {
                    val prevBoard = _state.value.board
                    when (val diff = ChessRules.inferTransition(prevBoard, rec.squares)) {
                        BoardTransition.Unchanged -> prevBoard
                        is BoardTransition.ValidMove -> {
                            recordMove(diff.san, diff.move.uci, diff.resultingState)
                            log(LogCategory.VISION, "Detected move: ${diff.san} (${diff.move.uci})")
                            diff.resultingState
                        }
                        is BoardTransition.Invalid -> {
                            log(LogCategory.ERROR, "Unexpected board state: ${diff.reason}")
                            pauseForSafety("Unexpected board state: ${diff.reason}")
                            continue
                        }
                    }
                }

                val gameStatus = ChessRules.evaluateGameStatus(currentBoard, positionCounts)
                _state.update {
                    it.copy(
                        board = currentBoard,
                        detectedFen = currentBoard.toFen(),
                        gameStatus = gameStatus
                    )
                }

                if (gameStatus.isTerminal) {
                    log(LogCategory.INFO, "Game ended: $gameStatus")
                    pauseForSafety("Game complete ($gameStatus).")
                    continue
                }

                // Wait if it is the computer opponent's turn
                if (currentBoard.sideToMove != prefs.playAs) {
                    _state.update {
                        it.copy(
                            phase = AutomationPhase.WAITING_FOR_APP,
                            recognitionStatus = "Waiting for ${currentBoard.sideToMove.displayName}'s move"
                        )
                    }
                    delay(320L)
                    continue
                }

                // Engine calculation
                _state.update { it.copy(phase = AutomationPhase.THINKING) }
                val analysisRes = engineManager.analyze(currentBoard, prefs.engineConfig) { interim ->
                    _state.update { it.copy(engineAnalysis = interim) }
                }
                if (paused.get() || emergencyStopped.get()) continue

                val analysis = analysisRes.getOrElse { err ->
                    pauseForSafety("Engine failed: ${err.message}")
                    continue
                }
                _state.update { it.copy(engineAnalysis = analysis) }

                val chosenMove = ChessRules.findLegalMove(currentBoard, analysis.bestMoveUci)
                if (chosenMove == null) {
                    pauseForSafety("Engine proposed illegal move '${analysis.bestMoveUci}'")
                    continue
                }

                // Guard against duplicate move execution
                val moveKey = "${currentBoard.positionKey()}|${chosenMove.uci}"
                if (moveKey == lastExecutedMoveKey) {
                    delay(350L)
                    continue
                }

                // Guard against outdated frames before tapping
                if (System.currentTimeMillis() - frameTimestamp > 4500L) {
                    log(LogCategory.VISION, "Discarded stale frame before tap; recapturing.")
                    stabilityChecker.reset()
                    continue
                }

                val activeBoardBounds = rec.boardBounds
                _state.update { it.copy(phase = AutomationPhase.EXECUTING) }
                val tapped = a11yService.executeMove(
                    move = chosenMove,
                    side = currentBoard.sideToMove,
                    orientation = rec.detectedOrientation,
                    bounds = activeBoardBounds,
                    adapter = adapter,
                    isCancelled = { paused.get() || emergencyStopped.get() }
                )

                if (!tapped) {
                    pauseForSafety("Tap gesture cancelled or failed for ${analysis.bestMoveSan}")
                    continue
                }

                lastExecutedMoveKey = moveKey
                _state.update {
                    it.copy(
                        phase = AutomationPhase.VERIFYING,
                        lastTapTimestampMs = System.currentTimeMillis()
                    )
                }
                log(LogCategory.TAP, "Tapped ${analysis.bestMoveSan} (${chosenMove.uci}) on ${adapter.displayName}")

                // Wait for animation to finish, then re-verify board state
                delay(adapter.animationSettleDelayMs + prefs.settleDelayBonusMs)
                val verified = verifyMoveOnScreen(
                    captureService = captureService,
                    adapter = adapter,
                    bounds = activeBoardBounds,
                    orientation = rec.detectedOrientation,
                    expectedMove = chosenMove,
                    preMoveBoard = currentBoard,
                    confThreshold = confThreshold,
                    templates = templates
                )

                if (!verified && prefs.retryFailedTapOnce && !paused.get() && !emergencyStopped.get()) {
                    log(LogCategory.TAP, "Move verification failed; retrying tap once for ${analysis.bestMoveSan}.")
                    a11yService.executeMove(
                        move = chosenMove,
                        side = currentBoard.sideToMove,
                        orientation = rec.detectedOrientation,
                        bounds = activeBoardBounds,
                        adapter = adapter,
                        isCancelled = { paused.get() || emergencyStopped.get() }
                    )
                    delay(adapter.animationSettleDelayMs + prefs.settleDelayBonusMs + 150L)
                    val verifiedRetry = verifyMoveOnScreen(
                        captureService = captureService,
                        adapter = adapter,
                        bounds = activeBoardBounds,
                        orientation = rec.detectedOrientation,
                        expectedMove = chosenMove,
                        preMoveBoard = currentBoard,
                        confThreshold = confThreshold,
                        templates = templates
                    )
                    if (!verifiedRetry) {
                        pauseForSafety("Failed tap detected: board did not update after executing ${analysis.bestMoveSan}.")
                    }
                } else if (!verified) {
                    pauseForSafety("Failed tap detected: board did not update after executing ${analysis.bestMoveSan}.")
                }

                stabilityChecker.reset()
                delay(220L)
            }
        } catch (_: CancellationException) {
            // Expected on emergency stop
        } catch (t: Throwable) {
            setError("Automation loop error: ${t.message}")
        }
    }

    private suspend fun verifyMoveOnScreen(
        captureService: ScreenCaptureService,
        adapter: BoardAdapter,
        bounds: BoardBounds,
        orientation: BoardOrientation,
        expectedMove: Move,
        preMoveBoard: BoardState,
        confThreshold: Float,
        templates: Map<Char, PieceSignature>
    ): Boolean {
        val verifyBitmap = captureService.captureSingleFrame() ?: return false
        val postRec = recognizer.recognize(
            buffer = BitmapImageBuffer(verifyBitmap),
            adapter = adapter,
            manualBounds = bounds,
            preferredOrientation = orientation,
            confidenceThreshold = confThreshold * 0.90f,
            templates = templates
        )
        if (!postRec.isReliable) return false

        val expectedBoard = ChessRules.applyMoveUnchecked(preMoveBoard, expectedMove)
        if (expectedBoard.samePlacementAs(postRec.squares)) {
            val san = ChessRules.toSan(preMoveBoard, expectedMove)
            recordMove(san, expectedMove.uci, expectedBoard)
            _state.update {
                it.copy(
                    board = expectedBoard,
                    detectedFen = expectedBoard.toFen(),
                    totalAutomatedMoves = it.totalAutomatedMoves + 1
                )
            }
            return true
        }

        // Also accept if the computer opponent replied instantaneously so a second legal move happened
        val afterOurMove = ChessRules.inferTransition(expectedBoard, postRec.squares)
        if (afterOurMove is BoardTransition.ValidMove) {
            val ourSan = ChessRules.toSan(preMoveBoard, expectedMove)
            recordMove(ourSan, expectedMove.uci, expectedBoard)
            recordMove(afterOurMove.san, afterOurMove.move.uci, afterOurMove.resultingState)
            _state.update {
                it.copy(
                    board = afterOurMove.resultingState,
                    detectedFen = afterOurMove.resultingState.toFen(),
                    totalAutomatedMoves = it.totalAutomatedMoves + 1
                )
            }
            log(LogCategory.VISION, "Opponent replied instantly: ${afterOurMove.san}")
            return true
        }

        return false
    }

    private fun inferInitialTurn(squares: Array<com.example.chess.Piece?>, playAs: PieceColor): PieceColor {
        val temp = BoardState(squares)
        return if (temp.placementKey() == "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR") {
            PieceColor.WHITE
        } else {
            playAs
        }
    }

    private fun recordMove(san: String, uci: String, resulting: BoardState) {
        val key = resulting.positionKey()
        positionCounts[key] = (positionCounts[key] ?: 0) + 1
        _state.update {
            it.copy(
                lastRecognizedMoveSan = san,
                lastRecognizedMoveUci = uci,
                moveHistorySan = (it.moveHistorySan + san).takeLast(120)
            )
        }
    }

    private fun applyRecognitionToSnapshot(
        rec: BoardRecognitionResult,
        adapter: BoardAdapter,
        pkg: String?
    ) {
        val statusText = when {
            rec.boardBounds == null -> "Board not found"
            rec.isReliable -> "Verified (${(rec.overallConfidence * 100).toInt()}%, ${rec.processingMs}ms)"
            else -> rec.failureReason ?: "Uncertain (${(rec.overallConfidence * 100).toInt()}%)"
        }
        val stateBoard = BoardState(
            squares = rec.squares,
            sideToMove = _state.value.board.sideToMove,
            castling = FenCodec.inferCastlingRights(rec.squares)
        )
        _state.update {
            it.copy(
                detectedPackage = pkg,
                detectedAdapterName = adapter.displayName,
                recognitionStatus = statusText,
                board = if (rec.boardBounds != null) stateBoard else it.board,
                detectedFen = if (rec.boardBounds != null) stateBoard.toFen() else it.detectedFen,
                detectedOrientation = rec.detectedOrientation,
                detectedBounds = rec.boardBounds,
                confidence = rec.overallConfidence,
                isBoardReliable = rec.isReliable,
                usedCalibratedTemplates = rec.usedCalibratedTemplates
            )
        }
    }

    private fun pauseForSafety(reason: String) {
        paused.set(true)
        engineManager.stop()
        _state.update {
            it.copy(
                phase = AutomationPhase.ERROR,
                recognitionStatus = "Paused safely",
                lastError = reason
            )
        }
        log(LogCategory.ERROR, reason)
        ScreenCaptureService.updateStatus(context, "BoardPilot Paused (Check App)", true)
    }

    private fun setError(message: String) {
        _state.update { it.copy(phase = AutomationPhase.ERROR, lastError = message) }
        log(LogCategory.ERROR, message)
    }

    private fun log(category: LogCategory, message: String) {
        val entry = ActivityLogEntry(
            id = logSeq.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            category = category,
            message = message
        )
        _logs.update { list -> (listOf(entry) + list).take(200) }
    }
}
