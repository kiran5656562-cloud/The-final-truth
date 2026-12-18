package com.example.chess

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/**
 * Pure-Kotlin iterative-deepening alpha-beta chess engine used as an embedded local backend
 * when native libstockfish.so is not bundled in the APK.
 *
 * Implements: negamax alpha-beta, quiescence search, MVV-LVA capture ordering, killer moves,
 * piece-square tables, transposition table, check/mate/stalemate scoring, and UCI Skill Level.
 */
class EmbeddedUciEngine : UciEngine {

    override val backendName: String = "Embedded Engine (Local Alpha-Beta)"
    override val isNativeStockfish: Boolean = false

    private val cancelled = AtomicBoolean(false)
    private var nodes = 0L
    private var deadlineMs = 0L

    private val tt = object : LinkedHashMap<String, TTEntry>(1 shl 14, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TTEntry>?): Boolean {
            return size > 40_000
        }
    }
    private val killers = Array(64) { arrayOfNulls<String>(2) }

    private enum class TTFlag { EXACT, LOWER, UPPER }
    private data class TTEntry(val depth: Int, val score: Int, val flag: TTFlag, val bestUci: String?)

    override suspend fun initialize(): Boolean = true

    override suspend fun analyze(
        board: BoardState,
        config: EngineConfig,
        onInfo: ((EngineAnalysis) -> Unit)?
    ): Result<EngineAnalysis> = withContext(Dispatchers.Default) {
        cancelled.set(false)
        nodes = 0L
        val start = System.currentTimeMillis()
        val budget = config.moveTimeMs.coerceIn(100L, 12000L)
        deadlineMs = start + budget

        val legalMoves = ChessRules.generateLegalMoves(board)
        if (legalMoves.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No legal moves available in this position"))
        }
        if (legalMoves.size == 1) {
            val only = legalMoves.first()
            val eval = evaluate(ChessRules.applyMoveUnchecked(board, only))
            return@withContext Result.success(
                EngineAnalysis(
                    bestMoveUci = only.uci,
                    bestMoveSan = ChessRules.toSan(board, only),
                    depth = 1,
                    scoreCp = -eval,
                    mateIn = null,
                    nodes = 1L,
                    nps = 1L,
                    pv = listOf(only.uci),
                    backendName = backendName,
                    elapsedMs = System.currentTimeMillis() - start
                )
            )
        }

        // Skill level scales max search depth and subtle root move variance at low levels
        val skill = config.skillLevel.coerceIn(0, 20)
        val effectiveMaxDepth = when {
            skill <= 2 -> minOf(config.maxDepth, 1)
            skill <= 5 -> minOf(config.maxDepth, 2)
            skill <= 10 -> minOf(config.maxDepth, 3)
            skill <= 15 -> minOf(config.maxDepth, 4)
            else -> minOf(config.maxDepth, 5)
        }.coerceAtLeast(1)

        var bestMove: Move = legalMoves.first()
        var bestScore = -INF
        var completedDepth = 0
        var bestPv: List<String> = listOf(bestMove.uci)

        for (depth in 1..effectiveMaxDepth) {
            if (isTimeUp()) break
            val scoredMoves = ArrayList<Pair<Move, Int>>(legalMoves.size)
            val ordered = orderMoves(board, legalMoves, bestMove.uci, 0)
            var alpha = -INF
            val beta = INF
            var depthAborted = false
            var depthBestMove = bestMove
            var depthBestScore = -INF

            for (move in ordered) {
                if (depth > 1 && isTimeUp()) {
                    depthAborted = true
                    break
                }
                val next = ChessRules.applyMoveUnchecked(board, move)
                val score = -negamax(next, depth - 1, -beta, -alpha, 1)
                scoredMoves.add(move to score)
                if (score > depthBestScore) {
                    depthBestScore = score
                    depthBestMove = move
                }
                if (score > alpha) alpha = score
            }

            if (!depthAborted) {
                // Apply calibrated randomness for low skill levels only
                if (skill < 16 && scoredMoves.size > 1 && depth == effectiveMaxDepth) {
                    val sorted = scoredMoves.sortedByDescending { it.second }
                    val noiseWindow = (16 - skill) * 18
                    val candidates = sorted.filter { it.second >= sorted.first().second - noiseWindow }
                    val picked = candidates[Random.nextInt(candidates.size)]
                    bestMove = picked.first
                    bestScore = picked.second
                } else {
                    bestMove = depthBestMove
                    bestScore = depthBestScore
                }
                completedDepth = depth
                bestPv = extractPv(board, bestMove, depth)

                val elapsed = max(1L, System.currentTimeMillis() - start)
                onInfo?.invoke(
                    EngineAnalysis(
                        bestMoveUci = bestMove.uci,
                        bestMoveSan = ChessRules.toSan(board, bestMove),
                        depth = completedDepth,
                        scoreCp = if (abs(bestScore) >= MATE_THRESHOLD) null else bestScore,
                        mateIn = toMateIn(bestScore),
                        nodes = nodes,
                        nps = (nodes * 1000L) / elapsed,
                        pv = bestPv,
                        backendName = backendName,
                        elapsedMs = elapsed
                    )
                )

                if (abs(bestScore) >= MATE_THRESHOLD) break
            }
        }

        val elapsed = max(1L, System.currentTimeMillis() - start)
        Result.success(
            EngineAnalysis(
                bestMoveUci = bestMove.uci,
                bestMoveSan = ChessRules.toSan(board, bestMove),
                depth = completedDepth.coerceAtLeast(1),
                scoreCp = if (abs(bestScore) >= MATE_THRESHOLD) null else bestScore,
                mateIn = toMateIn(bestScore),
                nodes = nodes,
                nps = (nodes * 1000L) / elapsed,
                pv = bestPv,
                backendName = backendName,
                elapsedMs = elapsed
            )
        )
    }

    override fun stop() {
        cancelled.set(true)
    }

    override fun shutdown() {
        cancelled.set(true)
        tt.clear()
    }

    private fun isTimeUp(): Boolean = cancelled.get() || System.currentTimeMillis() >= deadlineMs

    private fun negamax(board: BoardState, depth: Int, alphaInit: Int, beta: Int, ply: Int): Int {
        nodes++
        if ((nodes and 1023L) == 0L && isTimeUp()) return evaluate(board)

        val key = board.positionKey()
        val ttEntry = tt[key]
        if (ttEntry != null && ttEntry.depth >= depth) {
            when (ttEntry.flag) {
                TTFlag.EXACT -> return ttEntry.score
                TTFlag.LOWER -> if (ttEntry.score >= beta) return ttEntry.score
                TTFlag.UPPER -> if (ttEntry.score <= alphaInit) return ttEntry.score
            }
        }

        if (depth <= 0) return quiescence(board, alphaInit, beta, ply)

        val legalMoves = ChessRules.generateLegalMoves(board)
        if (legalMoves.isEmpty()) {
            return if (ChessRules.isInCheck(board, board.sideToMove)) {
                -MATE_SCORE + ply
            } else {
                0
            }
        }

        var alpha = alphaInit
        var bestScore = -INF
        var bestUci: String? = null
        val ordered = orderMoves(board, legalMoves, ttEntry?.bestUci, ply)

        for (move in ordered) {
            val next = ChessRules.applyMoveUnchecked(board, move)
            val score = -negamax(next, depth - 1, -beta, -alpha, ply + 1)
            if (score > bestScore) {
                bestScore = score
                bestUci = move.uci
            }
            if (score > alpha) alpha = score
            if (alpha >= beta) {
                if (!move.isCapture && ply < killers.size) {
                    if (killers[ply][0] != move.uci) {
                        killers[ply][1] = killers[ply][0]
                        killers[ply][0] = move.uci
                    }
                }
                break
            }
        }

        val flag = when {
            bestScore <= alphaInit -> TTFlag.UPPER
            bestScore >= beta -> TTFlag.LOWER
            else -> TTFlag.EXACT
        }
        tt[key] = TTEntry(depth, bestScore, flag, bestUci)
        return bestScore
    }

    private fun quiescence(board: BoardState, alphaInit: Int, beta: Int, ply: Int): Int {
        nodes++
        val standPat = evaluate(board)
        if (ply >= 10 || (nodes and 1023L) == 0L && isTimeUp()) return standPat
        if (standPat >= beta) return beta
        var alpha = max(alphaInit, standPat)

        val tacticalMoves = ChessRules.generateLegalMoves(board)
            .filter { it.isCapture || it.promotion != null }
        val ordered = orderMoves(board, tacticalMoves, null, ply)

        for (move in ordered) {
            val next = ChessRules.applyMoveUnchecked(board, move)
            val score = -quiescence(next, -beta, -alpha, ply + 1)
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    private fun orderMoves(
        board: BoardState,
        moves: List<Move>,
        ttBestUci: String?,
        ply: Int
    ): List<Move> {
        val k1 = if (ply < killers.size) killers[ply][0] else null
        val k2 = if (ply < killers.size) killers[ply][1] else null
        return moves.sortedByDescending { move ->
            when {
                move.uci == ttBestUci -> 1_000_000
                move.isCapture -> {
                    val attacker = board.pieceAt(move.from)?.type?.valueCp ?: 100
                    val victim = if (move.isEnPassant) 100 else (board.pieceAt(move.to)?.type?.valueCp ?: 100)
                    100_000 + victim * 10 - attacker
                }
                move.promotion != null -> 90_000 + move.promotion.valueCp
                move.uci == k1 -> 50_000
                move.uci == k2 -> 40_000
                move.isCastlingKingSide || move.isCastlingQueenSide -> 20_000
                else -> 0
            }
        }
    }

    private fun extractPv(board: BoardState, firstMove: Move, maxLen: Int): List<String> {
        val pv = mutableListOf(firstMove.uci)
        var current = ChessRules.applyMoveUnchecked(board, firstMove)
        val seen = mutableSetOf(board.positionKey())
        repeat((maxLen - 1).coerceAtLeast(0)) {
            val key = current.positionKey()
            if (!seen.add(key)) return@repeat
            val entry = tt[key] ?: return@repeat
            val nextUci = entry.bestUci ?: return@repeat
            val nextMove = ChessRules.findLegalMove(current, nextUci) ?: return@repeat
            pv.add(nextMove.uci)
            current = ChessRules.applyMoveUnchecked(current, nextMove)
        }
        return pv
    }

    private fun evaluate(board: BoardState): Int {
        var scoreWhite = 0
        var whiteBishops = 0
        var blackBishops = 0
        var nonPawnMaterial = 0

        for (rank in 0..7) {
            for (file in 0..7) {
                val p = board.pieceAt(file, rank) ?: continue
                val tableIdx = if (p.color == PieceColor.WHITE) (7 - rank) * 8 + file else rank * 8 + file
                val pst = when (p.type) {
                    PieceType.PAWN -> PAWN_PST[tableIdx]
                    PieceType.KNIGHT -> KNIGHT_PST[tableIdx]
                    PieceType.BISHOP -> BISHOP_PST[tableIdx]
                    PieceType.ROOK -> ROOK_PST[tableIdx]
                    PieceType.QUEEN -> QUEEN_PST[tableIdx]
                    PieceType.KING -> if (nonPawnMaterial < 2600) KING_END_PST[tableIdx] else KING_MID_PST[tableIdx]
                }
                if (p.type != PieceType.PAWN && p.type != PieceType.KING) {
                    nonPawnMaterial += p.type.valueCp
                }
                if (p.type == PieceType.BISHOP) {
                    if (p.color == PieceColor.WHITE) whiteBishops++ else blackBishops++
                }
                val total = p.type.valueCp + pst
                if (p.color == PieceColor.WHITE) scoreWhite += total else scoreWhite -= total
            }
        }

        if (whiteBishops >= 2) scoreWhite += 30
        if (blackBishops >= 2) scoreWhite -= 30

        return if (board.sideToMove == PieceColor.WHITE) scoreWhite else -scoreWhite
    }

    private fun toMateIn(score: Int): Int? {
        if (abs(score) < MATE_THRESHOLD) return null
        val plies = MATE_SCORE - abs(score)
        val moves = max(1, (plies + 1) / 2)
        return if (score > 0) moves else -moves
    }

    companion object {
        private const val INF = 1_000_000
        private const val MATE_SCORE = 100_000
        private const val MATE_THRESHOLD = 90_000

        private val PAWN_PST = intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0,
            50, 50, 50, 50, 50, 50, 50, 50,
            10, 10, 20, 30, 30, 20, 10, 10,
            5, 5, 10, 25, 25, 10, 5, 5,
            0, 0, 0, 20, 20, 0, 0, 0,
            5, -5, -10, 0, 0, -10, -5, 5,
            5, 10, 10, -20, -20, 10, 10, 5,
            0, 0, 0, 0, 0, 0, 0, 0
        )

        private val KNIGHT_PST = intArrayOf(
            -50, -40, -30, -30, -30, -30, -40, -50,
            -40, -20, 0, 0, 0, 0, -20, -40,
            -30, 0, 10, 15, 15, 10, 0, -30,
            -30, 5, 15, 20, 20, 15, 5, -30,
            -30, 0, 15, 20, 20, 15, 0, -30,
            -30, 5, 10, 15, 15, 10, 5, -30,
            -40, -20, 0, 5, 5, 0, -20, -40,
            -50, -40, -30, -30, -30, -30, -40, -50
        )

        private val BISHOP_PST = intArrayOf(
            -20, -10, -10, -10, -10, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 10, 10, 5, 0, -10,
            -10, 5, 5, 10, 10, 5, 5, -10,
            -10, 0, 10, 10, 10, 10, 0, -10,
            -10, 10, 10, 10, 10, 10, 10, -10,
            -10, 5, 0, 0, 0, 0, 5, -10,
            -20, -10, -10, -10, -10, -10, -10, -20
        )

        private val ROOK_PST = intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0,
            5, 10, 10, 10, 10, 10, 10, 5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            0, 0, 0, 5, 5, 0, 0, 0
        )

        private val QUEEN_PST = intArrayOf(
            -20, -10, -10, -5, -5, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 5, 5, 5, 0, -10,
            -5, 0, 5, 5, 5, 5, 0, -5,
            0, 0, 5, 5, 5, 5, 0, -5,
            -10, 5, 5, 5, 5, 5, 0, -10,
            -10, 0, 5, 0, 0, 0, 0, -10,
            -20, -10, -10, -5, -5, -10, -10, -20
        )

        private val KING_MID_PST = intArrayOf(
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -10, -20, -20, -20, -20, -20, -20, -10,
            20, 20, 0, 0, 0, 0, 20, 20,
            20, 30, 10, 0, 0, 10, 30, 20
        )

        private val KING_END_PST = intArrayOf(
            -50, -40, -30, -20, -20, -30, -40, -50,
            -30, -20, -10, 0, 0, -10, -20, -30,
            -30, -10, 20, 30, 30, 20, -10, -30,
            -30, -10, 30, 40, 40, 30, -10, -30,
            -30, -10, 30, 40, 40, 30, -10, -30,
            -30, -10, 20, 30, 30, 20, -10, -30,
            -30, -30, 0, 0, 0, 0, -30, -30,
            -50, -30, -30, -30, -30, -30, -30, -50
        )
    }
}
