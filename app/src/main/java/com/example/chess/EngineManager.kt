package com.example.chess

import android.content.Context
import java.io.File

/**
 * Selects native bundled Stockfish (libstockfish.so) when present in the APK's native library dir,
 * otherwise runs the local embedded alpha-beta UCI engine with full transparency.
 */
class EngineManager(context: Context) {

    private val nativeBinary: File? = locateStockfishBinary(context)
    private val activeEngine: UciEngine = if (nativeBinary != null) {
        StockfishUciEngine(nativeBinary)
    } else {
        EmbeddedUciEngine()
    }

    val backendName: String get() = activeEngine.backendName
    val isNativeStockfish: Boolean get() = activeEngine.isNativeStockfish

    suspend fun initialize(): Boolean = activeEngine.initialize()

    suspend fun analyze(
        board: BoardState,
        config: EngineConfig,
        onInfo: ((EngineAnalysis) -> Unit)? = null
    ): Result<EngineAnalysis> = activeEngine.analyze(board, config, onInfo)

    fun stop() = activeEngine.stop()

    fun shutdown() = activeEngine.shutdown()

    companion object {
        private val CANDIDATE_NAMES = listOf("libstockfish.so", "stockfish")

        fun locateStockfishBinary(context: Context): File? {
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            for (name in CANDIDATE_NAMES) {
                val f = File(nativeDir, name)
                if (f.exists() && f.canExecute()) return f
            }
            return null
        }
    }
}
