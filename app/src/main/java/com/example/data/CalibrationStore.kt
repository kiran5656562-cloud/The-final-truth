package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.adapter.AdapterCalibration
import com.example.adapter.BoardBounds
import com.example.chess.BoardOrientation
import com.example.chess.EngineConfig
import com.example.chess.PieceColor
import com.example.vision.PieceSignature
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.boardPilotDataStore by preferencesDataStore(name = "boardpilot_settings")

data class AutomationPreferences(
    val engineConfig: EngineConfig = EngineConfig(skillLevel = 12, moveTimeMs = 1000L, maxDepth = 12),
    val playAs: PieceColor = PieceColor.WHITE,
    val autoOrientation: Boolean = true,
    val retryFailedTapOnce: Boolean = true,
    val globalConfidenceThreshold: Float = 0.72f,
    val settleDelayBonusMs: Long = 0L
)

class CalibrationStore(private val context: Context) {

    private val keySkill = intPreferencesKey("engine_skill_level")
    private val keyMoveTime = longPreferencesKey("engine_move_time_ms")
    private val keyMaxDepth = intPreferencesKey("engine_max_depth")
    private val keyPlayAs = stringPreferencesKey("play_as_color")
    private val keyRetryTap = booleanPreferencesKey("retry_failed_tap")
    private val keyGlobalConf = floatPreferencesKey("global_confidence_threshold")
    private val keySettleBonus = longPreferencesKey("settle_delay_bonus_ms")

    private fun boundsKey(adapterId: String) = stringPreferencesKey("bounds_$adapterId")
    private fun orientKey(adapterId: String) = stringPreferencesKey("orient_$adapterId")
    private fun confKey(adapterId: String) = floatPreferencesKey("conf_$adapterId")
    private fun templatesKey(adapterId: String) = stringPreferencesKey("templates_$adapterId")

    val automationPrefsFlow: Flow<AutomationPreferences> = context.boardPilotDataStore.data.map { p ->
        AutomationPreferences(
            engineConfig = EngineConfig(
                skillLevel = p[keySkill] ?: 12,
                moveTimeMs = p[keyMoveTime] ?: 1000L,
                maxDepth = p[keyMaxDepth] ?: 12
            ),
            playAs = if (p[keyPlayAs] == "BLACK") PieceColor.BLACK else PieceColor.WHITE,
            retryFailedTapOnce = p[keyRetryTap] ?: true,
            globalConfidenceThreshold = p[keyGlobalConf] ?: 0.72f,
            settleDelayBonusMs = p[keySettleBonus] ?: 0L
        )
    }

    suspend fun saveAutomationPrefs(prefs: AutomationPreferences) {
        context.boardPilotDataStore.edit { p ->
            p[keySkill] = prefs.engineConfig.skillLevel.coerceIn(0, 20)
            p[keyMoveTime] = prefs.engineConfig.moveTimeMs.coerceIn(200L, 10000L)
            p[keyMaxDepth] = prefs.engineConfig.maxDepth.coerceIn(2, 24)
            p[keyPlayAs] = prefs.playAs.name
            p[keyRetryTap] = prefs.retryFailedTapOnce
            p[keyGlobalConf] = prefs.globalConfidenceThreshold.coerceIn(0.45f, 0.95f)
            p[keySettleBonus] = prefs.settleDelayBonusMs.coerceIn(0L, 1200L)
        }
    }

    suspend fun saveCalibration(adapterId: String, packageName: String, cal: AdapterCalibration) {
        context.boardPilotDataStore.edit { p ->
            if (cal.bounds != null) {
                val b = cal.bounds.clamp()
                p[boundsKey(adapterId)] = "${b.left},${b.top},${b.right},${b.bottom}"
            } else {
                p.remove(boundsKey(adapterId))
            }
            p[orientKey(adapterId)] = cal.preferredOrientation.name
            p[confKey(adapterId)] = cal.confidenceThreshold.coerceIn(0.45f, 0.95f)
        }
    }

    suspend fun loadCalibration(adapterId: String, packageName: String): AdapterCalibration {
        val p: Preferences = context.boardPilotDataStore.data.first()
        val rawBounds = p[boundsKey(adapterId)]
        val bounds = rawBounds?.split(",")?.takeIf { it.size == 4 }?.let { parts ->
            runCatching {
                BoardBounds(
                    parts[0].toFloat(),
                    parts[1].toFloat(),
                    parts[2].toFloat(),
                    parts[3].toFloat()
                ).clamp()
            }.getOrNull()
        }
        val orient = p[orientKey(adapterId)]?.let { name ->
            runCatching { BoardOrientation.valueOf(name) }.getOrNull()
        } ?: BoardOrientation.AUTO
        val conf = p[confKey(adapterId)] ?: p[keyGlobalConf] ?: 0.72f
        return AdapterCalibration(
            packageName = packageName,
            bounds = bounds,
            preferredOrientation = orient,
            confidenceThreshold = conf
        )
    }

    suspend fun saveTemplates(adapterId: String, templates: Map<Char, PieceSignature>) {
        val encoded = templates.values.joinToString("\n") { it.encodeCompact() }
        context.boardPilotDataStore.edit { p ->
            p[templatesKey(adapterId)] = encoded
        }
    }

    suspend fun clearTemplates(adapterId: String) {
        context.boardPilotDataStore.edit { p ->
            p.remove(templatesKey(adapterId))
        }
    }

    suspend fun loadTemplates(adapterId: String): Map<Char, PieceSignature> {
        val p = context.boardPilotDataStore.data.first()
        val raw = p[templatesKey(adapterId)].orEmpty()
        if (raw.isBlank()) return emptyMap()
        val map = mutableMapOf<Char, PieceSignature>()
        for (line in raw.lines()) {
            val sig = PieceSignature.decodeCompact(line.trim()) ?: continue
            map[sig.pieceFenChar] = sig
        }
        return map
    }
}
