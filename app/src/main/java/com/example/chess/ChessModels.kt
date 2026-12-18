package com.example.chess

enum class PieceColor {
    WHITE,
    BLACK;

    fun opposite(): PieceColor = if (this == WHITE) BLACK else WHITE
    val fenChar: Char get() = if (this == WHITE) 'w' else 'b'
    val displayName: String get() = if (this == WHITE) "White" else "Black"

    companion object {
        fun fromFen(c: Char): PieceColor? = when (c) {
            'w' -> WHITE
            'b' -> BLACK
            else -> null
        }
    }
}

enum class PieceType(val fenLower: Char, val symbol: String, val valueCp: Int) {
    PAWN('p', "P", 100),
    KNIGHT('n', "N", 320),
    BISHOP('b', "B", 330),
    ROOK('r', "R", 500),
    QUEEN('q', "Q", 900),
    KING('k', "K", 20000);

    companion object {
        fun fromFenLower(c: Char): PieceType? = when (c.lowercaseChar()) {
            'p' -> PAWN
            'n' -> KNIGHT
            'b' -> BISHOP
            'r' -> ROOK
            'q' -> QUEEN
            'k' -> KING
            else -> null
        }
    }
}

data class Piece(val color: PieceColor, val type: PieceType) {
    val fenChar: Char
        get() = if (color == PieceColor.WHITE) type.fenLower.uppercaseChar() else type.fenLower

    val unicodeGlyph: String
        get() = when (color) {
            PieceColor.WHITE -> when (type) {
                PieceType.KING -> "♔"
                PieceType.QUEEN -> "♕"
                PieceType.ROOK -> "♖"
                PieceType.BISHOP -> "♗"
                PieceType.KNIGHT -> "♘"
                PieceType.PAWN -> "♙"
            }
            PieceColor.BLACK -> when (type) {
                PieceType.KING -> "♚"
                PieceType.QUEEN -> "♛"
                PieceType.ROOK -> "♜"
                PieceType.BISHOP -> "♝"
                PieceType.KNIGHT -> "♞"
                PieceType.PAWN -> "♟"
            }
        }

    val label: String get() = "${color.displayName} ${type.name.lowercase().replaceFirstChar { it.uppercase() }}"

    companion object {
        val ALL_PIECES: List<Piece> = buildList {
            for (c in PieceColor.entries) {
                for (t in PieceType.entries) add(Piece(c, t))
            }
        }

        fun fromFenChar(c: Char): Piece? {
            val type = PieceType.fromFenLower(c) ?: return null
            val color = if (c.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK
            return Piece(color, type)
        }
    }
}

/**
 * Chess square using 0-based file (0=a..7=h) and rank (0=1..7=8).
 */
data class Square(val file: Int, val rank: Int) {
    init {
        require(file in 0..7 && rank in 0..7) { "Invalid square ($file, $rank)" }
    }

    val index: Int get() = rank * 8 + file
    val algebraic: String get() = "${('a' + file)}${rank + 1}"
    val isLight: Boolean get() = (file + rank) % 2 == 1

    companion object {
        fun fromIndex(index: Int): Square = Square(index % 8, index / 8)

        fun fromAlgebraic(str: String): Square? {
            if (str.length != 2) return null
            val f = str[0].lowercaseChar() - 'a'
            val r = str[1] - '1'
            if (f !in 0..7 || r !in 0..7) return null
            return Square(f, r)
        }
    }
}

data class Move(
    val from: Square,
    val to: Square,
    val promotion: PieceType? = null,
    val isCapture: Boolean = false,
    val isEnPassant: Boolean = false,
    val isCastlingKingSide: Boolean = false,
    val isCastlingQueenSide: Boolean = false
) {
    val uci: String
        get() = buildString {
            append(from.algebraic)
            append(to.algebraic)
            if (promotion != null) append(promotion.fenLower)
        }

    companion object {
        fun parseUci(uci: String): Triple<Square, Square, PieceType?>? {
            val clean = uci.trim().lowercase()
            if (clean.length < 4) return null
            val from = Square.fromAlgebraic(clean.substring(0, 2)) ?: return null
            val to = Square.fromAlgebraic(clean.substring(2, 4)) ?: return null
            val promo = if (clean.length >= 5) {
                when (clean[4]) {
                    'q' -> PieceType.QUEEN
                    'r' -> PieceType.ROOK
                    'b' -> PieceType.BISHOP
                    'n' -> PieceType.KNIGHT
                    else -> return null
                }
            } else null
            return Triple(from, to, promo)
        }
    }
}

data class CastlingRights(
    val whiteKingSide: Boolean = true,
    val whiteQueenSide: Boolean = true,
    val blackKingSide: Boolean = true,
    val blackQueenSide: Boolean = true
) {
    val fenString: String
        get() = buildString {
            if (whiteKingSide) append('K')
            if (whiteQueenSide) append('Q')
            if (blackKingSide) append('k')
            if (blackQueenSide) append('q')
        }.ifEmpty { "-" }

    companion object {
        val NONE = CastlingRights(false, false, false, false)

        fun fromFen(str: String): CastlingRights? {
            if (str == "-") return NONE
            var wk = false
            var wq = false
            var bk = false
            var bq = false
            for (c in str) {
                when (c) {
                    'K' -> wk = true
                    'Q' -> wq = true
                    'k' -> bk = true
                    'q' -> bq = true
                    else -> return null
                }
            }
            return CastlingRights(wk, wq, bk, bq)
        }
    }
}

enum class BoardOrientation(val displayName: String) {
    AUTO("Auto"),
    WHITE_BOTTOM("White Bottom"),
    BLACK_BOTTOM("Black Bottom")
}

sealed interface GameStatus {
    data object Ongoing : GameStatus
    data class Check(val side: PieceColor) : GameStatus
    data class Checkmate(val winner: PieceColor) : GameStatus
    data object Stalemate : GameStatus
    data object DrawInsufficientMaterial : GameStatus
    data object DrawFiftyMoveRule : GameStatus
    data object DrawRepetition : GameStatus

    val isTerminal: Boolean
        get() = this !is Ongoing && this !is Check
}

/**
 * Immutable representation of a complete chess position.
 * Internal array is indexed by rank * 8 + file (0 = a1, 7 = h1, 56 = a8, 63 = h8).
 */
class BoardState(
    private val squares: Array<Piece?>,
    val sideToMove: PieceColor = PieceColor.WHITE,
    val castling: CastlingRights = CastlingRights(),
    val enPassant: Square? = null,
    val halfMoveClock: Int = 0,
    val fullMoveNumber: Int = 1
) {
    init {
        require(squares.size == 64) { "Board must have exactly 64 squares" }
    }

    fun pieceAt(square: Square): Piece? = squares[square.index]
    fun pieceAt(file: Int, rank: Int): Piece? =
        if (file in 0..7 && rank in 0..7) squares[rank * 8 + file] else null

    fun copySquares(): Array<Piece?> = squares.copyOf()

    fun placementKey(): String = FenCodec.encodePlacement(this)

    fun positionKey(): String = "${placementKey()} ${sideToMove.fenChar} ${castling.fenString} ${enPassant?.algebraic ?: "-"}"

    fun toFen(): String = FenCodec.encode(this)

    fun withSquare(square: Square, piece: Piece?): BoardState {
        val next = squares.copyOf()
        next[square.index] = piece
        return BoardState(next, sideToMove, castling, enPassant, halfMoveClock, fullMoveNumber)
    }

    fun withMetadata(
        sideToMove: PieceColor = this.sideToMove,
        castling: CastlingRights = this.castling,
        enPassant: Square? = this.enPassant,
        halfMoveClock: Int = this.halfMoveClock,
        fullMoveNumber: Int = this.fullMoveNumber
    ): BoardState = BoardState(squares.copyOf(), sideToMove, castling, enPassant, halfMoveClock, fullMoveNumber)

    fun kingSquare(color: PieceColor): Square? {
        for (i in 0..63) {
            val p = squares[i]
            if (p != null && p.color == color && p.type == PieceType.KING) {
                return Square.fromIndex(i)
            }
        }
        return null
    }

    fun countPieces(color: PieceColor, type: PieceType? = null): Int {
        var count = 0
        for (p in squares) {
            if (p != null && p.color == color && (type == null || p.type == type)) count++
        }
        return count
    }

    fun samePlacementAs(other: Array<Piece?>): Boolean {
        if (other.size != 64) return false
        for (i in 0..63) {
            if (squares[i] != other[i]) return false
        }
        return true
    }

    fun validateStructuralIntegrity(): List<String> {
        val issues = mutableListOf<String>()
        val wk = countPieces(PieceColor.WHITE, PieceType.KING)
        val bk = countPieces(PieceColor.BLACK, PieceType.KING)
        if (wk != 1) issues.add("Expected 1 white king, found $wk")
        if (bk != 1) issues.add("Expected 1 black king, found $bk")
        if (countPieces(PieceColor.WHITE) > 16) issues.add("More than 16 white pieces")
        if (countPieces(PieceColor.BLACK) > 16) issues.add("More than 16 black pieces")
        for (file in 0..7) {
            if (pieceAt(file, 0)?.type == PieceType.PAWN) issues.add("Pawn on rank 1 (${('a' + file)}1)")
            if (pieceAt(file, 7)?.type == PieceType.PAWN) issues.add("Pawn on rank 8 (${('a' + file)}8)")
        }
        return issues
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BoardState) return false
        return squares.contentEquals(other.squares) &&
            sideToMove == other.sideToMove &&
            castling == other.castling &&
            enPassant == other.enPassant &&
            halfMoveClock == other.halfMoveClock &&
            fullMoveNumber == other.fullMoveNumber
    }

    override fun hashCode(): Int {
        var result = squares.contentHashCode()
        result = 31 * result + sideToMove.hashCode()
        result = 31 * result + castling.hashCode()
        result = 31 * result + (enPassant?.hashCode() ?: 0)
        result = 31 * result + halfMoveClock
        result = 31 * result + fullMoveNumber
        return result
    }

    companion object {
        const val STARTING_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

        fun starting(): BoardState = FenCodec.parse(STARTING_FEN).getOrThrow()

        fun empty(): BoardState = BoardState(arrayOfNulls(64), PieceColor.WHITE, CastlingRights.NONE)
    }
}

sealed interface BoardTransition {
    data object Unchanged : BoardTransition
    data class ValidMove(val move: Move, val san: String, val resultingState: BoardState) : BoardTransition
    data class Invalid(val reason: String, val changedSquares: Int) : BoardTransition
}
