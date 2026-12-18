package com.example.chess

data class EngineConfig(
    val skillLevel: Int = 12,      // 0..20 UCI Skill Level
    val moveTimeMs: Long = 1000L,  // Thinking budget per move
    val maxDepth: Int = 12
)

data class EngineAnalysis(
    val bestMoveUci: String,
    val bestMoveSan: String,
    val depth: Int,
    val scoreCp: Int?,       // Positive favors side to move
    val mateIn: Int?,        // Positive means side to move mates in N
    val nodes: Long,
    val nps: Long,
    val pv: List<String>,
    val backendName: String,
    val elapsedMs: Long
) {
    fun formatEval(sideToMove: PieceColor): String {
        val sign = if (sideToMove == PieceColor.WHITE) 1 else -1
        if (mateIn != null) {
            val m = mateIn * sign
            return if (m > 0) "M+$m" else "M$m"
        }
        val cp = (scoreCp ?: 0) * sign
        val pawns = cp / 100.0
        return if (cp >= 0) "+%.2f".format(pawns) else "%.2f".format(pawns)
    }
}

interface UciEngine {
    val backendName: String
    val isNativeStockfish: Boolean

    suspend fun initialize(): Boolean
    suspend fun analyze(
        board: BoardState,
        config: EngineConfig,
        onInfo: ((EngineAnalysis) -> Unit)? = null
    ): Result<EngineAnalysis>

    fun stop()
    fun shutdown()
}
