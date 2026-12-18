package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BoardPilotApp
import com.example.adapter.AdapterCalibration
import com.example.adapter.AdapterRegistry
import com.example.adapter.BoardAdapter
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.chess.BoardState
import com.example.chess.ChessRules
import com.example.chess.EngineAnalysis
import com.example.chess.FenCodec
import com.example.chess.GameStatus
import com.example.chess.Move
import com.example.chess.Piece
import com.example.chess.PieceColor
import com.example.chess.PieceType
import com.example.chess.Square
import com.example.data.AutomationPreferences
import com.example.service.ActivityLogEntry
import com.example.service.AutomationSnapshot
import com.example.service.LogCategory
import com.example.service.ScreenCaptureService
import com.example.service.ServiceBridge
import com.example.vision.BitmapImageBuffer
import com.example.vision.BoardRecognitionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NavDestination(val label: String) {
    CONTROL("Control"),
    BOARD("Board"),
    CALIBRATE("Calibrate"),
    LOGS("Logs")
}

data class CalibrationUiState(
    val selectedAdapter: BoardAdapter = AdapterRegistry.chessCom,
    val previewBitmap: Bitmap? = null,
    val detectedBounds: BoardBounds = BoardBounds(0.03f, 0.24f, 0.97f, 0.76f),
    val preferredOrientation: BoardOrientation = BoardOrientation.AUTO,
    val confidenceThreshold: Float = 0.72f,
    val lastResult: BoardRecognitionResult? = null,
    val savedTemplateCount: Int = 0,
    val isProcessing: Boolean = false,
    val statusMessage: String = "Import a screenshot or use a live capture frame to calibrate."
)

data class BoardEditorUiState(
    val board: BoardState = BoardState.starting(),
    val orientation: BoardOrientation = BoardOrientation.WHITE_BOTTOM,
    val isPracticeMode: Boolean = false,
    val selectedSquare: Square? = null,
    val selectedBrush: Piece? = Piece(PieceColor.WHITE, PieceType.PAWN),
    val lastMove: Move? = null,
    val analysis: EngineAnalysis? = null,
    val isAnalyzing: Boolean = false,
    val gameStatus: GameStatus = GameStatus.Ongoing,
    val statusBanner: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BoardPilotApp
    private val coordinator = app.automationCoordinator
    private val store = app.calibrationStore
    private val recognizer = app.boardRecognizer

    val automationState: StateFlow<AutomationSnapshot> = coordinator.state
    val logs: StateFlow<List<ActivityLogEntry>> = coordinator.logs
    val captureReady: StateFlow<Boolean> = ServiceBridge.captureReady
    val accessibilityReady: StateFlow<Boolean> = ServiceBridge.accessibilityConnected
    val foregroundPackage: StateFlow<String?> = ServiceBridge.foregroundPackage

    val prefs: StateFlow<AutomationPreferences> = store.automationPrefsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AutomationPreferences()
    )

    private val _selectedTab = MutableStateFlow(NavDestination.CONTROL)
    val selectedTab: StateFlow<NavDestination> = _selectedTab.asStateFlow()

    private val _calibration = MutableStateFlow(CalibrationUiState())
    val calibration: StateFlow<CalibrationUiState> = _calibration.asStateFlow()

    private val _boardEditor = MutableStateFlow(BoardEditorUiState())
    val boardEditor: StateFlow<BoardEditorUiState> = _boardEditor.asStateFlow()

    private val _chessComInstalled = MutableStateFlow(false)
    val chessComInstalled: StateFlow<Boolean> = _chessComInstalled.asStateFlow()

    private val _checkmateInstalled = MutableStateFlow(false)
    val checkmateInstalled: StateFlow<Boolean> = _checkmateInstalled.asStateFlow()

    private val _notificationsGranted = MutableStateFlow(true)
    val notificationsGranted: StateFlow<Boolean> = _notificationsGranted.asStateFlow()

    init {
        refreshInstalledApps()
        loadAdapterCalibration(AdapterRegistry.chessCom)
    }

    fun selectTab(dest: NavDestination) {
        _selectedTab.value = dest
    }

    fun setNotificationsGranted(granted: Boolean) {
        _notificationsGranted.value = granted
    }

    fun refreshInstalledApps() {
        val pm = app.packageManager
        _chessComInstalled.value = isPackageInstalled(pm, AdapterRegistry.chessCom.packageName)
        _checkmateInstalled.value = isPackageInstalled(pm, AdapterRegistry.splendChess.packageName)
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
        true
    }.getOrDefault(false)

    fun launchChessApp(packageName: String) {
        val launch = app.packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(launch)
            coordinator.logEvent(LogCategory.INFO, "Opened ${AdapterRegistry.resolve(packageName).displayName}")
        } else {
            coordinator.logEvent(LogCategory.ERROR, "App $packageName is not installed on this device.")
        }
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        app.startActivity(intent)
    }

    fun startAutomation() = coordinator.start()
    fun pauseAutomation() = coordinator.pause()
    fun resumeAutomation() = coordinator.resume()
    fun emergencyStop() = coordinator.emergencyStop()
    fun stopScreenCapture() {
        coordinator.emergencyStop("Screen capture stopped by user")
        ScreenCaptureService.stop(app)
    }

    fun clearLogs() = coordinator.clearLogs()

    fun updatePreferences(updated: AutomationPreferences) {
        viewModelScope.launch {
            store.saveAutomationPrefs(updated)
            coordinator.logEvent(
                LogCategory.INFO,
                "Engine settings updated: Skill ${updated.engineConfig.skillLevel}, ${updated.engineConfig.moveTimeMs}ms, play ${updated.playAs.displayName}"
            )
        }
    }

    // ---- Calibration Actions ----

    fun selectCalibrationAdapter(adapter: BoardAdapter) {
        _calibration.update { it.copy(selectedAdapter = adapter) }
        loadAdapterCalibration(adapter)
    }

    private fun loadAdapterCalibration(adapter: BoardAdapter) {
        viewModelScope.launch {
            val cal = store.loadCalibration(adapter.id, adapter.packageName)
            val templates = store.loadTemplates(adapter.id)
            _calibration.update {
                it.copy(
                    selectedAdapter = adapter,
                    detectedBounds = cal.bounds ?: it.detectedBounds,
                    preferredOrientation = cal.preferredOrientation,
                    confidenceThreshold = cal.confidenceThreshold,
                    savedTemplateCount = templates.size
                )
            }
        }
    }

    fun updateCalibrationBounds(bounds: BoardBounds) {
        _calibration.update { it.copy(detectedBounds = bounds.clamp()) }
    }

    fun updateCalibrationOrientation(orientation: BoardOrientation) {
        _calibration.update { it.copy(preferredOrientation = orientation) }
    }

    fun updateCalibrationThreshold(threshold: Float) {
        _calibration.update { it.copy(confidenceThreshold = threshold.coerceIn(0.45f, 0.95f)) }
    }

    fun useLiveFrameForCalibration() {
        viewModelScope.launch {
            val service = ServiceBridge.captureServiceInstance
            val frame = service?.captureSingleFrame() ?: ServiceBridge.latestFrame.value?.second
            if (frame == null) {
                _calibration.update {
                    it.copy(statusMessage = "No live capture frame available yet. Grant screen capture first or import a screenshot.")
                }
                return@launch
            }
            _calibration.update { it.copy(previewBitmap = frame, statusMessage = "Loaded live capture frame. Running auto-detection…") }
            runRecognitionOnCalibration(autoDetect = true)
        }
    }

    fun importScreenshotUri(uri: Uri, switchToCalibrate: Boolean) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }.getOrNull()
            }
            if (bitmap == null) {
                coordinator.logEvent(LogCategory.ERROR, "Unable to decode selected image.")
                return@launch
            }
            _calibration.update {
                it.copy(previewBitmap = bitmap, statusMessage = "Screenshot loaded (${bitmap.width}×${bitmap.height}). Detecting board…")
            }
            if (switchToCalibrate) _selectedTab.value = NavDestination.CALIBRATE
            val res = runRecognitionOnCalibration(autoDetect = true)
            if (!switchToCalibrate && res != null) {
                val state = BoardState(
                    squares = res.squares,
                    sideToMove = PieceColor.WHITE,
                    castling = FenCodec.inferCastlingRights(res.squares)
                )
                _boardEditor.update {
                    it.copy(
                        board = state,
                        orientation = res.detectedOrientation,
                        lastMove = null,
                        analysis = null,
                        gameStatus = ChessRules.evaluateGameStatus(state),
                        statusBanner = if (res.isReliable) {
                            "Recognized (${(res.overallConfidence * 100).toInt()}% confidence, ${res.processingMs}ms)"
                        } else {
                            "Low confidence (${(res.overallConfidence * 100).toInt()}%): ${res.failureReason}"
                        }
                    )
                }
            }
        }
    }

    fun runRecognitionOnCalibration(autoDetect: Boolean): BoardRecognitionResult? {
        val current = _calibration.value
        val bitmap = current.previewBitmap ?: run {
            _calibration.update { it.copy(statusMessage = "Import a screenshot or capture a frame first.") }
            return null
        }
        var captured: BoardRecognitionResult? = null
        viewModelScope.launch {
            _calibration.update { it.copy(isProcessing = true) }
            val result = withContext(Dispatchers.Default) {
                val templates = store.loadTemplates(current.selectedAdapter.id)
                recognizer.recognize(
                    buffer = BitmapImageBuffer(bitmap),
                    adapter = current.selectedAdapter,
                    manualBounds = if (autoDetect) null else current.detectedBounds,
                    preferredOrientation = current.preferredOrientation,
                    confidenceThreshold = current.confidenceThreshold,
                    templates = templates
                )
            }
            captured = result
            val msg = when {
                result.boardBounds == null -> "No 8×8 board auto-detected. Adjust bounds sliders manually."
                result.isReliable -> "Board locked! ${(result.overallConfidence * 100).toInt()}% confidence in ${result.processingMs}ms."
                else -> "Detected (${(result.overallConfidence * 100).toInt()}%). ${result.failureReason ?: "Confirm bounds and learn templates."}"
            }
            _calibration.update {
                it.copy(
                    detectedBounds = result.boardBounds ?: it.detectedBounds,
                    lastResult = result,
                    isProcessing = false,
                    statusMessage = msg
                )
            }
            if (result.boardBounds != null) {
                coordinator.logEvent(LogCategory.VISION, "${current.selectedAdapter.displayName}: $msg")
                val stateBoard = BoardState(
                    squares = result.squares,
                    sideToMove = _boardEditor.value.board.sideToMove,
                    castling = FenCodec.inferCastlingRights(result.squares)
                )
                _boardEditor.update {
                    it.copy(
                        board = stateBoard,
                        orientation = result.detectedOrientation,
                        gameStatus = ChessRules.evaluateGameStatus(stateBoard)
                    )
                }
            }
        }
        return captured
    }

    fun learnTemplatesFromCurrentScreenshot() {
        val current = _calibration.value
        val bitmap = current.previewBitmap ?: run {
            _calibration.update { it.copy(statusMessage = "Load a starting-position screenshot first.") }
            return
        }
        viewModelScope.launch {
            _calibration.update { it.copy(isProcessing = true, statusMessage = "Learning 12 piece prototypes…") }
            val orient = if (current.preferredOrientation == BoardOrientation.AUTO) {
                BoardOrientation.WHITE_BOTTOM
            } else {
                current.preferredOrientation
            }
            val learned = withContext(Dispatchers.Default) {
                recognizer.learnTemplates(
                    buffer = BitmapImageBuffer(bitmap),
                    bounds = current.detectedBounds,
                    orientation = orient,
                    adapter = current.selectedAdapter
                )
            }
            if (learned.size >= 10) {
                store.saveTemplates(current.selectedAdapter.id, learned)
                _calibration.update {
                    it.copy(
                        savedTemplateCount = learned.size,
                        isProcessing = false,
                        statusMessage = "Saved ${learned.size}/12 piece templates for ${current.selectedAdapter.displayName}."
                    )
                }
                coordinator.logEvent(
                    LogCategory.VISION,
                    "Learned ${learned.size}/12 piece templates for ${current.selectedAdapter.displayName}."
                )
                runRecognitionOnCalibration(autoDetect = false)
            } else {
                _calibration.update {
                    it.copy(
                        isProcessing = false,
                        statusMessage = "Only found ${learned.size}/12 pieces. Align grid precisely on a starting position."
                    )
                }
            }
        }
    }

    fun clearTemplatesForAdapter() {
        val adapter = _calibration.value.selectedAdapter
        viewModelScope.launch {
            store.clearTemplates(adapter.id)
            _calibration.update {
                it.copy(savedTemplateCount = 0, statusMessage = "Cleared saved piece templates for ${adapter.displayName}.")
            }
        }
    }

    fun saveCalibration() {
        val current = _calibration.value
        viewModelScope.launch {
            store.saveCalibration(
                adapterId = current.selectedAdapter.id,
                packageName = current.selectedAdapter.packageName,
                cal = AdapterCalibration(
                    packageName = current.selectedAdapter.packageName,
                    bounds = current.detectedBounds,
                    preferredOrientation = current.preferredOrientation,
                    confidenceThreshold = current.confidenceThreshold
                )
            )
            _calibration.update {
                it.copy(statusMessage = "Calibration saved for ${current.selectedAdapter.displayName}.")
            }
            coordinator.logEvent(LogCategory.INFO, "Saved calibration for ${current.selectedAdapter.displayName}.")
        }
    }

    // ---- Board Editor & Local Practice Engine ----

    fun syncEditorFromRecognized() {
        val snap = automationState.value
        _boardEditor.update {
            it.copy(
                board = snap.board,
                orientation = snap.detectedOrientation,
                lastMove = null,
                analysis = snap.engineAnalysis,
                gameStatus = snap.gameStatus,
                statusBanner = "Synced from latest recognized position."
            )
        }
    }

    fun setEditorMode(practiceMode: Boolean) {
        _boardEditor.update {
            it.copy(
                isPracticeMode = practiceMode,
                selectedSquare = null,
                statusBanner = if (practiceMode) "Practice vs local engine active (real legal moves)." else "Edit mode: tap squares to fix pieces."
            )
        }
    }

    fun selectBrush(piece: Piece?) {
        _boardEditor.update { it.copy(selectedBrush = piece) }
    }

    fun flipEditorOrientation() {
        _boardEditor.update {
            val next = if (it.orientation == BoardOrientation.BLACK_BOTTOM) {
                BoardOrientation.WHITE_BOTTOM
            } else {
                BoardOrientation.BLACK_BOTTOM
            }
            it.copy(orientation = next)
        }
    }

    fun toggleSideToMove() {
        _boardEditor.update {
            val nextBoard = it.board.withMetadata(sideToMove = it.board.sideToMove.opposite())
            it.copy(board = nextBoard, analysis = null, gameStatus = ChessRules.evaluateGameStatus(nextBoard))
        }
    }

    fun resetEditorBoard() {
        val start = BoardState.starting()
        _boardEditor.update {
            it.copy(
                board = start,
                selectedSquare = null,
                lastMove = null,
                analysis = null,
                gameStatus = GameStatus.Ongoing,
                statusBanner = "Reset to starting position."
            )
        }
    }

    fun applyFenInput(fen: String): Boolean {
        val parsed = FenCodec.parse(fen)
        return parsed.fold(
            onSuccess = { state ->
                _boardEditor.update {
                    it.copy(
                        board = state,
                        selectedSquare = null,
                        lastMove = null,
                        analysis = null,
                        gameStatus = ChessRules.evaluateGameStatus(state),
                        statusBanner = "FEN loaded successfully."
                    )
                }
                true
            },
            onFailure = { err ->
                _boardEditor.update { it.copy(statusBanner = err.message ?: "Invalid FEN") }
                false
            }
        )
    }

    fun commitCorrectionToCoordinator() {
        coordinator.applyManualBoardCorrection(_boardEditor.value.board)
        _boardEditor.update { it.copy(statusBanner = "Manual correction applied to active session.") }
    }

    fun onEditorSquareTapped(square: Square) {
        val state = _boardEditor.value
        if (!state.isPracticeMode) {
            val next = state.board.withSquare(square, state.selectedBrush)
            _boardEditor.update {
                it.copy(
                    board = next,
                    analysis = null,
                    gameStatus = ChessRules.evaluateGameStatus(next)
                )
            }
            return
        }

        // Real legal-move interaction in Practice vs Engine mode
        val selected = state.selectedSquare
        if (selected == null) {
            val p = state.board.pieceAt(square)
            if (p != null && p.color == state.board.sideToMove) {
                _boardEditor.update { it.copy(selectedSquare = square) }
            }
            return
        }
        if (selected == square) {
            _boardEditor.update { it.copy(selectedSquare = null) }
            return
        }
        val legalMove = ChessRules.generateLegalMoves(state.board).firstOrNull {
            it.from == selected && it.to == square && (it.promotion == null || it.promotion == PieceType.QUEEN)
        }
        if (legalMove == null) {
            val clickedOwn = state.board.pieceAt(square)?.color == state.board.sideToMove
            _boardEditor.update { it.copy(selectedSquare = if (clickedOwn) square else null) }
            return
        }

        val afterHuman = ChessRules.applyMove(state.board, legalMove)
        val humanStatus = ChessRules.evaluateGameStatus(afterHuman)
        _boardEditor.update {
            it.copy(
                board = afterHuman,
                selectedSquare = null,
                lastMove = legalMove,
                analysis = null,
                gameStatus = humanStatus,
                statusBanner = "Played ${ChessRules.toSan(state.board, legalMove)} • Engine thinking…"
            )
        }
        if (!humanStatus.isTerminal) {
            viewModelScope.launch {
                _boardEditor.update { it.copy(isAnalyzing = true) }
                val res = coordinator.analyzeCurrentPosition(afterHuman, prefs.value.engineConfig)
                res.onSuccess { info ->
                    val reply = ChessRules.findLegalMove(afterHuman, info.bestMoveUci)
                    if (reply != null) {
                        val afterReply = ChessRules.applyMove(afterHuman, reply)
                        _boardEditor.update {
                            it.copy(
                                board = afterReply,
                                lastMove = reply,
                                analysis = info,
                                isAnalyzing = false,
                                gameStatus = ChessRules.evaluateGameStatus(afterReply),
                                statusBanner = "Engine replied ${info.bestMoveSan} (${info.formatEval(afterHuman.sideToMove)})"
                            )
                        }
                    } else {
                        _boardEditor.update { it.copy(isAnalyzing = false) }
                    }
                }.onFailure { err ->
                    _boardEditor.update { it.copy(isAnalyzing = false, statusBanner = err.message) }
                }
            }
        }
    }

    fun analyzeEditorPosition() {
        val board = _boardEditor.value.board
        val issues = board.validateStructuralIntegrity()
        if (issues.isNotEmpty()) {
            _boardEditor.update { it.copy(statusBanner = issues.first()) }
            return
        }
        viewModelScope.launch {
            _boardEditor.update { it.copy(isAnalyzing = true, statusBanner = "Analyzing position…") }
            val res = coordinator.analyzeCurrentPosition(board, prefs.value.engineConfig)
            res.onSuccess { info ->
                _boardEditor.update {
                    it.copy(
                        analysis = info,
                        isAnalyzing = false,
                        statusBanner = "Best: ${info.bestMoveSan} • Eval ${info.formatEval(board.sideToMove)} • Depth ${info.depth} (${info.elapsedMs}ms)"
                    )
                }
            }.onFailure { err ->
                _boardEditor.update { it.copy(isAnalyzing = false, statusBanner = err.message ?: "Analysis failed") }
            }
        }
    }
}
