package com.example.chess

object FenCodec {

    fun parse(fen: String): Result<BoardState> {
        val parts = fen.trim().split(Regex("\\s+"))
        if (parts.isEmpty() || parts.size < 4) {
            return Result.failure(IllegalArgumentException("Invalid FEN: expected at least 4 fields"))
        }

        val ranks = parts[0].split('/')
        if (ranks.size != 8) {
            return Result.failure(IllegalArgumentException("Invalid FEN placement: expected 8 ranks"))
        }

        val squares = arrayOfNulls<Piece>(64)
        for (fenRankIdx in 0..7) {
            val rank = 7 - fenRankIdx
            val rowStr = ranks[fenRankIdx]
            var file = 0
            for (ch in rowStr) {
                if (ch in '1'..'8') {
                    file += ch - '0'
                } else {
                    val piece = Piece.fromFenChar(ch)
                        ?: return Result.failure(IllegalArgumentException("Unknown piece symbol '$ch' in FEN"))
                    if (file > 7) {
                        return Result.failure(IllegalArgumentException("Too many squares in rank ${rank + 1}"))
                    }
                    squares[rank * 8 + file] = piece
                    file++
                }
            }
            if (file != 8) {
                return Result.failure(IllegalArgumentException("Rank ${rank + 1} has $file files instead of 8"))
            }
        }

        val side = if (parts[1].length == 1) PieceColor.fromFen(parts[1][0]) else null
        if (side == null) {
            return Result.failure(IllegalArgumentException("Invalid active color '${parts[1]}'"))
        }

        val castling = CastlingRights.fromFen(parts[2])
            ?: return Result.failure(IllegalArgumentException("Invalid castling rights '${parts[2]}'"))

        val ep = if (parts[3] == "-") {
            null
        } else {
            Square.fromAlgebraic(parts[3])
                ?: return Result.failure(IllegalArgumentException("Invalid en passant square '${parts[3]}'"))
        }

        val halfMove = parts.getOrNull(4)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val fullMove = parts.getOrNull(5)?.toIntOrNull()?.coerceAtLeast(1) ?: 1

        return Result.success(BoardState(squares, side, castling, ep, halfMove, fullMove))
    }

    fun encodePlacement(board: BoardState): String = buildString {
        for (rank in 7 downTo 0) {
            var empty = 0
            for (file in 0..7) {
                val p = board.pieceAt(file, rank)
                if (p == null) {
                    empty++
                } else {
                    if (empty > 0) {
                        append(empty)
                        empty = 0
                    }
                    append(p.fenChar)
                }
            }
            if (empty > 0) append(empty)
            if (rank > 0) append('/')
        }
    }

    fun encode(board: BoardState): String = buildString {
        append(encodePlacement(board))
        append(' ')
        append(board.sideToMove.fenChar)
        append(' ')
        append(board.castling.fenString)
        append(' ')
        append(board.enPassant?.algebraic ?: "-")
        append(' ')
        append(board.halfMoveClock)
        append(' ')
        append(board.fullMoveNumber)
    }

    /**
     * Infers conservative castling rights from piece placement alone (used after fresh board detection).
     */
    fun inferCastlingRights(squares: Array<Piece?>): CastlingRights {
        val wk = squares[4] == Piece(PieceColor.WHITE, PieceType.KING)
        val bk = squares[60] == Piece(PieceColor.BLACK, PieceType.KING)
        return CastlingRights(
            whiteKingSide = wk && squares[7] == Piece(PieceColor.WHITE, PieceType.ROOK),
            whiteQueenSide = wk && squares[0] == Piece(PieceColor.WHITE, PieceType.ROOK),
            blackKingSide = bk && squares[63] == Piece(PieceColor.BLACK, PieceType.ROOK),
            blackQueenSide = bk && squares[56] == Piece(PieceColor.BLACK, PieceType.ROOK)
        )
    }
}
