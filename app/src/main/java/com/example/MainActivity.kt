package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.ScreenCaptureService
import com.example.ui.MainViewModel
import com.example.ui.NavDestination
import com.example.ui.screens.BoardScreen
import com.example.ui.screens.CalibrateScreen
import com.example.ui.screens.ControlScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.theme.BoardPilotTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BoardPilotTheme(darkTheme = true) {
                BoardPilotRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshInstalledApps()
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        viewModel.setNotificationsGranted(notifOk)
    }
}

@Composable
private fun BoardPilotRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val automationState by viewModel.automationState.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val calibration by viewModel.calibration.collectAsStateWithLifecycle()
    val boardEditor by viewModel.boardEditor.collectAsStateWithLifecycle()
    val captureReady by viewModel.captureReady.collectAsStateWithLifecycle()
    val accessibilityReady by viewModel.accessibilityReady.collectAsStateWithLifecycle()
    val notificationsGranted by viewModel.notificationsGranted.collectAsStateWithLifecycle()
    val chessComInstalled by viewModel.chessComInstalled.collectAsStateWithLifecycle()
    val checkmateInstalled by viewModel.checkmateInstalled.collectAsStateWithLifecycle()

    var pickForCalibration by remember { mutableStateOf(true) }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenCaptureService.startProjection(context, result.resultCode, result.data!!)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setNotificationsGranted(granted)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importScreenshotUri(uri, switchToCalibrate = pickForCalibration)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            viewModel.setNotificationsGranted(granted)
        }
    }

    val requestMediaProjection: () -> Unit = {
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.setNotificationsGranted(true)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        NavDestination.entries.forEach { dest ->
                            val selected = selectedTab == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest) },
                                icon = {
                                    Icon(
                                        imageVector = navIcon(dest, selected),
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        NavDestination.entries.forEach { dest ->
                            val selected = selectedTab == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest) },
                                icon = {
                                    Icon(
                                        imageVector = navIcon(dest, selected),
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.name.lowercase()}")
                            )
                        }
                    }
                }

                when (selectedTab) {
                    NavDestination.CONTROL -> ControlScreen(
                        state = automationState,
                        captureReady = captureReady,
                        accessibilityReady = accessibilityReady,
                        notificationsGranted = notificationsGranted,
                        chessComInstalled = chessComInstalled,
                        checkmateInstalled = checkmateInstalled,
                        onRequestMediaProjection = requestMediaProjection,
                        onStopCapture = viewModel::stopScreenCapture,
                        onOpenAccessibilitySettings = viewModel::openAccessibilitySettings,
                        onRequestNotifications = requestNotifications,
                        onStart = viewModel::startAutomation,
                        onPause = viewModel::pauseAutomation,
                        onResume = viewModel::resumeAutomation,
                        onEmergencyStop = viewModel::emergencyStop,
                        onLaunchApp = viewModel::launchChessApp,
                        onOpenBoard = {
                            viewModel.syncEditorFromRecognized()
                            viewModel.selectTab(NavDestination.BOARD)
                        },
                        onOpenCalibrate = { viewModel.selectTab(NavDestination.CALIBRATE) }
                    )

                    NavDestination.BOARD -> BoardScreen(
                        state = boardEditor,
                        onSetPracticeMode = viewModel::setEditorMode,
                        onSquareTap = viewModel::onEditorSquareTapped,
                        onSelectBrush = viewModel::selectBrush,
                        onFlip = viewModel::flipEditorOrientation,
                        onToggleTurn = viewModel::toggleSideToMove,
                        onReset = viewModel::resetEditorBoard,
                        onSyncRecognized = viewModel::syncEditorFromRecognized,
                        onCommitCorrection = viewModel::commitCorrectionToCoordinator,
                        onApplyFen = viewModel::applyFenInput,
                        onAnalyze = viewModel::analyzeEditorPosition,
                        onPickScreenshot = {
                            pickForCalibration = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )

                    NavDestination.CALIBRATE -> CalibrateScreen(
                        state = calibration,
                        onSelectAdapter = viewModel::selectCalibrationAdapter,
                        onImportScreenshot = {
                            pickForCalibration = true
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onUseLiveFrame = viewModel::useLiveFrameForCalibration,
                        onAutoDetect = { viewModel.runRecognitionOnCalibration(autoDetect = true) },
                        onBoundsChanged = viewModel::updateCalibrationBounds,
                        onOrientationChanged = viewModel::updateCalibrationOrientation,
                        onThresholdChanged = viewModel::updateCalibrationThreshold,
                        onLearnTemplates = viewModel::learnTemplatesFromCurrentScreenshot,
                        onClearTemplates = viewModel::clearTemplatesForAdapter,
                        onSaveCalibration = viewModel::saveCalibration
                    )

                    NavDestination.LOGS -> LogsScreen(
                        logs = logs,
                        prefs = prefs,
                        engineBackendName = automationState.engineBackendName,
                        isNativeStockfish = automationState.isNativeStockfish,
                        onUpdatePrefs = viewModel::updatePreferences,
                        onClearLogs = viewModel::clearLogs
                    )
                }
            }
        }
    }
}

private fun navIcon(dest: NavDestination, selected: Boolean) = when (dest) {
    NavDestination.CONTROL -> if (selected) Icons.Filled.Dashboard else Icons.Outlined.Dashboard
    NavDestination.BOARD -> if (selected) Icons.Filled.GridOn else Icons.Outlined.GridOn
    NavDestination.CALIBRATE -> if (selected) Icons.Filled.Tune else Icons.Outlined.Tune
    NavDestination.LOGS -> if (selected) Icons.Filled.ListAlt else Icons.Outlined.ListAlt
}
