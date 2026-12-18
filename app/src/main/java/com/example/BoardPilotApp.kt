package com.example

import android.app.Application
import com.example.chess.EngineManager
import com.example.data.CalibrationStore
import com.example.service.AutomationCoordinator
import com.example.vision.BoardRecognizer

class BoardPilotApp : Application() {

    lateinit var calibrationStore: CalibrationStore
        private set

    lateinit var engineManager: EngineManager
        private set

    lateinit var boardRecognizer: BoardRecognizer
        private set

    lateinit var automationCoordinator: AutomationCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        calibrationStore = CalibrationStore(this)
        engineManager = EngineManager(this)
        boardRecognizer = BoardRecognizer()
        automationCoordinator = AutomationCoordinator(
            context = this,
            calibrationStore = calibrationStore,
            engineManager = engineManager,
            recognizer = boardRecognizer
        )
    }

    override fun onTerminate() {
        engineManager.shutdown()
        super.onTerminate()
    }
}
