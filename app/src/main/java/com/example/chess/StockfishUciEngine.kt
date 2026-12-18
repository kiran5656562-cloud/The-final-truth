package com.example.chess

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Communicates with a bundled native Stockfish executable (libstockfish.so)
 * over the standard Universal Chess Interface (UCI) protocol via stdin/stdout.
 *
 * Strictly complies with Google Play DCL policy: never downloads binaries at runtime.
 */
class StockfishUciEngine(private val binaryFile: File) : UciEngine {

    override val backendName: String = "Stockfish Native (UCI)"
    override val isNativeStockfish: Boolean = true

    private var process: Process? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null
    private val cancelled = AtomicBoolean(false)
    private val uciReady = AtomicBoolean(false)

    override suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        if (!binaryFile.exists() || !binaryFile.canExecute()) return@withContext false
        if (uciReady.get() && process?.isAlive == true) return@withContext true

        runCatching {
            val pb = ProcessBuilder(binaryFile.absolutePath)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            process = proc
            reader = BufferedReader(InputStreamReader(proc.inputStream))
            writer = BufferedWriter(OutputStreamWriter(proc.outputStream))

            sendCommand("uci")
            var sawUciOk = false
            val deadline = System.currentTimeMillis() + 5000L
            while (System.currentTimeMillis() < deadline) {
                val line = reader?.readLine() ?: break
                if (line.trim() == "uciok") {
                    sawUciOk = true
                    break
                }
            }
            if (!sawUciOk) {
                shutdown()
                return@withContext false
            }

            sendCommand("setoption name Threads value 2")
            sendCommand("setoption name Hash value 32")
            sendCommand("isready")
            var sawReady = false
            val readyDeadline = System.currentTimeMillis() + 3000L
            while (System.currentTimeMillis() < readyDeadline) {
                val line = reader?.readLine() ?: break
                if (line.trim() == "readyok") {
                    sawReady = true
                    break
                }
            }
            uciReady.set(sawReady)
            sawReady
        }.getOrElse {
            shutdown()
            false
        }
    }

    override suspend fun analyze(
        board: BoardState,
        config: EngineConfig,
        onInfo: ((EngineAnalysis) -> Unit)?
    ): Result<EngineAnalysis> = withContext(Dispatchers.IO) {
        cancelled.set(false)
        if (!initialize()) {
            return@withContext Result.failure(IllegalStateException("Stockfish binary unavailable or failed UCI handshake"))
        }

        val startTime = System.currentTimeMillis()
        val fen = board.toFen()
        val skill = config.skillLevel.coerceIn(0, 20)
        val moveTime = config.moveTimeMs.coerceIn(100L, 15000L)
        val depthLimit = config.maxDepth.coerceIn(1, 30)

        runCatching {
            sendCommand("setoption name Skill Level value $skill")
            sendCommand("position fen $fen")
            sendCommand("go movetime $moveTime depth $depthLimit")

            var lastDepth = 0
            var lastScoreCp: Int? = 0
            var lastMate: Int? = null
            var lastNodes = 0L
            var lastNps = 0L
            var lastPv: List<String> = emptyList()
            var bestMoveUci: String? = null

            val hardTimeout = startTime + moveTime + 4000L
            while (System.currentTimeMillis() < hardTimeout) {
                val line = reader?.readLine() ?: break
                val trimmed = line.trim()
                if (trimmed.startsWith("info ")) {
                    val tokens = trimmed.split(Regex("\\s+"))
                    var i = 1
                    while (i < tokens.size) {
                        when (tokens[i]) {
                            "depth" -> tokens.getOrNull(i + 1)?.toIntOrNull()?.let { lastDepth = it; i++ }
                            "nodes" -> tokens.getOrNull(i + 1)?.toLongOrNull()?.let { lastNodes = it; i++ }
                            "nps" -> tokens.getOrNull(i + 1)?.toLongOrNull()?.let { lastNps = it; i++ }
                            "score" -> {
                                val kind = tokens.getOrNull(i + 1)
                                val value = tokens.getOrNull(i + 2)?.toIntOrNull()
                                if (kind == "cp" && value != null) {
                                    lastScoreCp = value
                                    lastMate = null
                                    i += 2
                                } else if (kind == "mate" && value != null) {
                                    lastMate = value
                                    lastScoreCp = null
                                    i += 2
                                }
                            }
                            "pv" -> {
                                lastPv = tokens.subList(i + 1, tokens.size)
                                i = tokens.size
                            }
                        }
                        i++
                    }
                    val interimMove = lastPv.firstOrNull()
                    if (interimMove != null && onInfo != null) {
                        val moveObj = ChessRules.findLegalMove(board, interimMove)
                        onInfo(
                            EngineAnalysis(
                                bestMoveUci = interimMove,
                                bestMoveSan = moveObj?.let { ChessRules.toSan(board, it) } ?: interimMove,
                                depth = lastDepth,
                                scoreCp = lastScoreCp,
                                mateIn = lastMate,
                                nodes = lastNodes,
                                nps = lastNps,
                                pv = lastPv,
                                backendName = backendName,
                                elapsedMs = System.currentTimeMillis() - startTime
                            )
                        )
                    }
                } else if (trimmed.startsWith("bestmove ")) {
                    val moveToken = trimmed.split(Regex("\\s+")).getOrNull(1)
                    if (moveToken != null && moveToken != "(none)") {
                        bestMoveUci = moveToken
                    }
                    break
                }
                if (cancelled.get()) {
                    sendCommand("stop")
                }
            }

            val finalUci = bestMoveUci
                ?: throw IllegalStateException("Stockfish returned no legal bestmove")
            val legalMove = ChessRules.findLegalMove(board, finalUci)
                ?: throw IllegalStateException("Stockfish suggested illegal move '$finalUci' for FEN $fen")

            EngineAnalysis(
                bestMoveUci = legalMove.uci,
                bestMoveSan = ChessRules.toSan(board, legalMove),
                depth = lastDepth.coerceAtLeast(1),
                scoreCp = lastScoreCp,
                mateIn = lastMate,
                nodes = lastNodes,
                nps = lastNps,
                pv = lastPv.ifEmpty { listOf(legalMove.uci) },
                backendName = backendName,
                elapsedMs = System.currentTimeMillis() - startTime
            )
        }
    }

    override fun stop() {
        cancelled.set(true)
        runCatching {
            writer?.write("stop\n")
            writer?.flush()
        }
    }

    override fun shutdown() {
        uciReady.set(false)
        runCatching {
            writer?.write("quit\n")
            writer?.flush()
        }
        runCatching { reader?.close() }
        runCatching { writer?.close() }
        runCatching { process?.destroy() }
        reader = null
        writer = null
        process = null
    }

    private fun sendCommand(cmd: String) {
        val w = writer ?: error("UCI writer not initialized")
        w.write(cmd)
        w.write("\n")
        w.flush()
    }
}
