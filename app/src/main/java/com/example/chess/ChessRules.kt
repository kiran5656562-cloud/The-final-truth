package com.example.chess

import kotlin.math.abs

object ChessRules {

    private val KNIGHT_OFFSETS = arrayOf(
        -2 to -1, -2 to 1, -1 to -2, -1 to 2,
        1 to -2, 1 to 2, 2 to -1, 2 to 1
    )

    private val BISHOP_DIRS = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
    private val ROOK_DIRS = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    private val KING_DIRS = arrayOf(
        -1 to -1, -1 to 0, -1 to 1,
        0 to -1, 0 to 1,
        1 to -1, 1 to 0, 1 to 1
    )

    private val PROMOTION_TYPES = listOf(
        PieceType.QUEEN,
        PieceType.ROOK,
        PieceType.BISHOP,
        PieceType.KNIGHT
    )

    fun isSquareAttacked(board: BoardState, target: Square, byColor: PieceColor): Boolean {
        val tf = target.file
        val tr = target.rank

        // Pawn attacks
        val pawnRank = if (byColor == PieceColor.WHITE) tr - 1 else tr + 1
        if (pawnRank in 0..7) {
            if (tf - 1 in 0..7) {
                val p = board.pieceAt(tf - 1, pawnRank)
                if (p != null && p.color == byColor && p.type == PieceType.PAWN) return true
            }
            if (tf + 1 in 0..7) {
                val p = board.pieceAt(tf + 1, pawnRank)
                if (p != null && p.color == byColor && p.type == PieceType.PAWN) return true
            }
        }

        // Knight attacks
        for ((df, dr) in KNIGHT_OFFSETS) {
            val f = tf + df
            val r = tr + dr
            if (f in 0..7 && r in 0..7) {
                val p = board.pieceAt(f, r)
                if (p != null && p.color == byColor && p.type == PieceType.KNIGHT) return true
            }
        }

        // King attacks
        for ((df, dr) in KING_DIRS) {
            val f = tf + df
            val r = tr + dr
            if (f in 0..7 && r in 0..7) {
                val p = board.pieceAt(f, r)
                if (p != null && p.color == byColor && p.type == PieceType.KING) return true
            }
        }

        // Diagonal sliders (bishop/queen)
        for ((df, dr) in BISHOP_DIRS) {
            var f = tf + df
            var r = tr + dr
            while (f in 0..7 && r in 0..7) {
                val p = board.pieceAt(f, r)
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.BISHOP || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                f += df
                r += dr
            }
        }

        // Orthogonal sliders (rook/queen)
        for ((df, dr) in ROOK_DIRS) {
            var f = tf + df
            var r = tr + dr
            while (f in 0..7 && r in 0..7) {
                val p = board.pieceAt(f, r)
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.ROOK || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                f += df
                r += dr
            }
        }

        return false
    }

    fun isInCheck(board: BoardState, color: PieceColor): Boolean {
        val kingSq = board.kingSquare(color) ?: return false
        return isSquareAttacked(board, kingSq, color.opposite())
    }

    fun generateLegalMoves(board: BoardState): List<Move> {
        val pseudo = generatePseudoLegalMoves(board)
        val us = board.sideToMove
        val legal = ArrayList<Move>(pseudo.size)
        for (move in pseudo) {
            val next = applyMoveUnchecked(board, move)
            if (!isInCheck(next, us)) {
                legal.add(move)
            }
        }
        return legal
    }

    fun findLegalMove(board: BoardState, uci: String): Move? {
        val (from, to, promo) = Move.parseUci(uci) ?: return null
        return generateLegalMoves(board).firstOrNull {
            it.from == from && it.to == to && it.promotion == promo
        }
    }

    fun generatePseudoLegalMoves(board: BoardState): List<Move> {
        val us = board.sideToMove
        val them = us.opposite()
        val moves = ArrayList<Move>(40)

        for (rank in 0..7) {
            for (file in 0..7) {
                val piece = board.pieceAt(file, rank) ?: continue
                if (piece.color != us) continue
                val from = Square(file, rank)

                when (piece.type) {
                    PieceType.PAWN -> addPawnMoves(board, from, us, them, moves)
                    PieceType.KNIGHT -> addJumpMoves(board, from, them, KNIGHT_OFFSETS, moves)
                    PieceType.BISHOP -> addSliderMoves(board, from, them, BISHOP_DIRS, moves)
                    PieceType.ROOK -> addSliderMoves(board, from, them, ROOK_DIRS, moves)
                    PieceType.QUEEN -> {
                        addSliderMoves(board, from, them, BISHOP_DIRS, moves)
                        addSliderMoves(board, from, them, ROOK_DIRS, moves)
                    }
                    PieceType.KING -> {
                        addJumpMoves(board, from, them, KING_DIRS, moves)
                        addCastlingMoves(board, us, them, moves)
                    }
                }
            }
        }
        return moves
    }

    private fun addPawnMoves(
        board: BoardState,
        from: Square,
        us: PieceColor,
        them: PieceColor,
        moves: MutableList<Move>
    ) {
        val dir = if (us == PieceColor.WHITE) 1 else -1
        val startRank = if (us == PieceColor.WHITE) 1 else 6
        val promoRank = if (us == PieceColor.WHITE) 7 else 0
        val nextRank = from.rank + dir
        if (nextRank !in 0..7) return

        // Single push
        if (board.pieceAt(from.file, nextRank) == null) {
            val to = Square(from.file, nextRank)
            if (nextRank == promoRank) {
                for (pt in PROMOTION_TYPES) moves.add(Move(from, to, promotion = pt))
            } else {
                moves.add(Move(from, to))
                // Double push
                if (from.rank == startRank) {
                    val doubleRank = from.rank + 2 * dir
                    if (board.pieceAt(from.file, doubleRank) == null) {
                        moves.add(Move(from, Square(from.file, doubleRank)))
                    }
                }
            }
        }

        // Captures & En passant
        for (df in intArrayOf(-1, 1)) {
            val nf = from.file + df
            if (nf !in 0..7) continue
            val to = Square(nf, nextRank)
            val target = board.pieceAt(nf, nextRank)
            if (target != null && target.color == them) {
                if (nextRank == promoRank) {
                    for (pt in PROMOTION_TYPES) moves.add(Move(from, to, promotion = pt, isCapture = true))
                } else {
                    moves.add(Move(from, to, isCapture = true))
                }
            } else if (board.enPassant == to) {
                moves.add(Move(from, to, isCapture = true, isEnPassant = true))
            }
        }
    }

    private fun addJumpMoves(
        board: BoardState,
        from: Square,
        them: PieceColor,
        offsets: Array<Pair<Int, Int>>,
        moves: MutableList<Move>
    ) {
        for ((df, dr) in offsets) {
            val f = from.file + df
            val r = from.rank + dr
            if (f !in 0..7 || r !in 0..7) continue
            val target = board.pieceAt(f, r)
            if (target == null) {
                moves.add(Move(from, Square(f, r)))
            } else if (target.color == them) {
                moves.add(Move(from, Square(f, r), isCapture = true))
            }
        }
    }

    private fun addSliderMoves(
        board: BoardState,
        from: Square,
        them: PieceColor,
        dirs: Array<Pair<Int, Int>>,
        moves: MutableList<Move>
    ) {
        for ((df, dr) in dirs) {
            var f = from.file + df
            var r = from.rank + dr
            while (f in 0..7 && r in 0..7) {
                val target = board.pieceAt(f, r)
                if (target == null) {
                    moves.add(Move(from, Square(f, r)))
                } else {
                    if (target.color == them) {
                        moves.add(Move(from, Square(f, r), isCapture = true))
                    }
                    break
                }
                f += df
                r += dr
            }
        }
    }

    private fun addCastlingMoves(
        board: BoardState,
        us: PieceColor,
        them: PieceColor,
        moves: MutableList<Move>
    ) {
        val rank = if (us == PieceColor.WHITE) 0 else 7
        val kingSq = Square(4, rank)
        val king = board.pieceAt(kingSq)
        if (king == null || king.color != us || king.type != PieceType.KING) return
        if (isSquareAttacked(board, kingSq, them)) return

        val canKingSide = if (us == PieceColor.WHITE) board.castling.whiteKingSide else board.castling.blackKingSide
        val canQueenSide = if (us == PieceColor.WHITE) board.castling.whiteQueenSide else board.castling.blackQueenSide

        if (canKingSide) {
            val rook = board.pieceAt(7, rank)
            if (rook?.color == us && rook.type == PieceType.ROOK &&
                board.pieceAt(5, rank) == null &&
                board.pieceAt(6, rank) == null &&
                !isSquareAttacked(board, Square(5, rank), them) &&
                !isSquareAttacked(board, Square(6, rank), them)
            ) {
                moves.add(Move(kingSq, Square(6, rank), isCastlingKingSide = true))
            }
        }

        if (canQueenSide) {
            val rook = board.pieceAt(0, rank)
            if (rook?.color == us && rook.type == PieceType.ROOK &&
                board.pieceAt(1, rank) == null &&
                board.pieceAt(2, rank) == null &&
                board.pieceAt(3, rank) == null &&
                !isSquareAttacked(board, Square(3, rank), them) &&
                !isSquareAttacked(board, Square(2, rank), them)
            ) {
                moves.add(Move(kingSq, Square(2, rank), isCastlingQueenSide = true))
            }
        }
    }

    fun applyMove(board: BoardState, move: Move): BoardState {
        val legal = generateLegalMoves(board).firstOrNull {
            it.from == move.from && it.to == move.to && it.promotion == move.promotion
        } ?: throw IllegalArgumentException("Illegal move ${move.uci} for FEN ${board.toFen()}")
        return applyMoveUnchecked(board, legal)
    }

    fun applyMoveUnchecked(board: BoardState, move: Move): BoardState {
        val next = board.copySquares()
        val moving = next[move.from.index] ?: return board
        val captured = next[move.to.index]

        next[move.from.index] = null

        if (move.isEnPassant) {
            val capRank = if (moving.color == PieceColor.WHITE) move.to.rank - 1 else move.to.rank + 1
            next[capRank * 8 + move.to.file] = null
        }

        val placed = if (move.promotion != null) Piece(moving.color, move.promotion) else moving
        next[move.to.index] = placed

        if (move.isCastlingKingSide) {
            val r = move.from.rank
            next[r * 8 + 5] = next[r * 8 + 7]
            next[r * 8 + 7] = null
        } else if (move.isCastlingQueenSide) {
            val r = move.from.rank
            next[r * 8 + 3] = next[r * 8 + 0]
            next[r * 8 + 0] = null
        }

        var wk = board.castling.whiteKingSide
        var wq = board.castling.whiteQueenSide
        var bk = board.castling.blackKingSide
        var bq = board.castling.blackQueenSide

        if (moving.type == PieceType.KING) {
            if (moving.color == PieceColor.WHITE) {
                wk = false; wq = false
            } else {
                bk = false; bq = false
            }
        }
        if (move.from.index == 0 || move.to.index == 0) wq = false
        if (move.from.index == 7 || move.to.index == 7) wk = false
        if (move.from.index == 56 || move.to.index == 56) bq = false
        if (move.from.index == 63 || move.to.index == 63) bk = false

        val newEp = if (moving.type == PieceType.PAWN && abs(move.to.rank - move.from.rank) == 2) {
            Square(move.from.file, (move.from.rank + move.to.rank) / 2)
        } else null

        val newHalf = if (moving.type == PieceType.PAWN || captured != null || move.isEnPassant) {
            0
        } else {
            board.halfMoveClock + 1
        }

        val newFull = if (board.sideToMove == PieceColor.BLACK) board.fullMoveNumber + 1 else board.fullMoveNumber

        return BoardState(
            squares = next,
            sideToMove = board.sideToMove.opposite(),
            castling = CastlingRights(wk, wq, bk, bq),
            enPassant = newEp,
            halfMoveClock = newHalf,
            fullMoveNumber = newFull
        )
    }

    fun evaluateGameStatus(board: BoardState, positionCounts: Map<String, Int> = emptyMap()): GameStatus {
        val legal = generateLegalMoves(board)
        val inCheck = isInCheck(board, board.sideToMove)
        if (legal.isEmpty()) {
            return if (inCheck) GameStatus.Checkmate(board.sideToMove.opposite()) else GameStatus.Stalemate
        }
        if (board.halfMoveClock >= 100) return GameStatus.DrawFiftyMoveRule
        if (isInsufficientMaterial(board)) return GameStatus.DrawInsufficientMaterial
        val key = board.positionKey()
        if ((positionCounts[key] ?: 0) >= 3) return GameStatus.DrawRepetition
        return if (inCheck) GameStatus.Check(board.sideToMove) else GameStatus.Ongoing
    }

    fun isInsufficientMaterial(board: BoardState): Boolean {
        val whitePieces = mutableListOf<Pair<Square, PieceType>>()
        val blackPieces = mutableListOf<Pair<Square, PieceType>>()
        for (i in 0..63) {
            val sq = Square.fromIndex(i)
            val p = board.pieceAt(sq) ?: continue
            if (p.type == PieceType.KING) continue
            if (p.color == PieceColor.WHITE) whitePieces.add(sq to p.type)
            else blackPieces.add(sq to p.type)
        }
        if (whitePieces.isEmpty() && blackPieces.isEmpty()) return true
        if (whitePieces.size == 1 && blackPieces.isEmpty()) {
            return whitePieces[0].second == PieceType.BISHOP || whitePieces[0].second == PieceType.KNIGHT
        }
        if (blackPieces.size == 1 && whitePieces.isEmpty()) {
            return blackPieces[0].second == PieceType.BISHOP || blackPieces[0].second == PieceType.KNIGHT
        }
        if (whitePieces.size == 1 && blackPieces.size == 1 &&
            whitePieces[0].second == PieceType.BISHOP && blackPieces[0].second == PieceType.BISHOP
        ) {
            return whitePieces[0].first.isLight == blackPieces[0].first.isLight
        }
        return false
    }

    fun toSan(board: BoardState, move: Move): String {
        if (move.isCastlingKingSide) {
            val next = applyMoveUnchecked(board, move)
            return "O-O" + checkSuffix(next)
        }
        if (move.isCastlingQueenSide) {
            val next = applyMoveUnchecked(board, move)
            return "O-O-O" + checkSuffix(next)
        }

        val piece = board.pieceAt(move.from) ?: return move.uci
        val sb = StringBuilder()

        if (piece.type != PieceType.PAWN) {
            sb.append(piece.type.symbol)
            val peers = generateLegalMoves(board).filter {
                it.to == move.to && it.from != move.from && board.pieceAt(it.from) == piece
            }
            if (peers.isNotEmpty()) {
                val sameFile = peers.any { it.from.file == move.from.file }
                val sameRank = peers.any { it.from.rank == move.from.rank }
                if (!sameFile) {
                    sb.append('a' + move.from.file)
                } else if (!sameRank) {
                    sb.append(move.from.rank + 1)
                } else {
                    sb.append(move.from.algebraic)
                }
            }
        } else if (move.isCapture) {
            sb.append('a' + move.from.file)
        }

        if (move.isCapture) sb.append('x')
        sb.append(move.to.algebraic)
        if (move.promotion != null) {
            sb.append('=').append(move.promotion.symbol)
        }

        val next = applyMoveUnchecked(board, move)
        sb.append(checkSuffix(next))
        return sb.toString()
    }

    private fun checkSuffix(board: BoardState): String {
        if (!isInCheck(board, board.sideToMove)) return ""
        return if (generateLegalMoves(board).isEmpty()) "#" else "+"
    }

    /**
     * Validates whether a newly recognized 64-square placement represents:
     * - No change
     * - Exactly one legal move from [previous]
     * - Or an invalid/corrupted board transition that must halt automation.
     */
    fun inferTransition(previous: BoardState, newPlacement: Array<Piece?>): BoardTransition {
        if (previous.samePlacementAs(newPlacement)) return BoardTransition.Unchanged

        var changedCount = 0
        for (i in 0..63) {
            if (previous.pieceAt(Square.fromIndex(i)) != newPlacement[i]) changedCount++
        }

        val legalMoves = generateLegalMoves(previous)
        for (move in legalMoves) {
            val next = applyMoveUnchecked(previous, move)
            if (next.samePlacementAs(newPlacement)) {
                return BoardTransition.ValidMove(
                    move = move,
                    san = toSan(previous, move),
                    resultingState = next
                )
            }
        }

        return BoardTransition.Invalid(
            reason = "Board changed by $changedCount square(s), which does not match any legal move for ${previous.sideToMove.displayName}.",
            changedSquares = changedCount
        )
    }
}
