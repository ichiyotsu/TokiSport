package com.tokisport.app.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf

/**
 * 数据源开关（设置页）：Google Sports / 直播吧 / 懂球帝，默认全开，
 * 用 SharedPreferences 持久化，开关状态以 Compose State 暴露给 UI。
 */
class SourceSettings(context: Context) {
    private val prefs = context.getSharedPreferences("tokisport_prefs", Context.MODE_PRIVATE)

    val enabled = mutableStateOf(load())
    val imported = mutableStateOf(readStoredImports())
    val favorites = mutableStateOf(prefs.getStringSet("favorite_matches", emptySet())?.toSet() ?: emptySet())

    fun setFavorite(key: String, selected: Boolean) {
        val next = if (selected) favorites.value + key else favorites.value - key
        prefs.edit().putStringSet("favorite_matches", next).apply()
        favorites.value = next
    }

    private fun readStoredImports(): List<ImportedMatch> = runCatching {
        decodeImports(prefs.getString("imported_matches", null) ?: "{\"schema\":1,\"matches\":[]}", SnapshotData.tournaments)
    }.getOrDefault(emptyList())

    fun importMatches(text: String): Int {
        val next = decodeImports(text, SnapshotData.tournaments)
        val previous = imported.value
        val oldByKey = previous.associateBy { importIdentity(it.tournamentId, it.match) }
        val toAdd = next.filter { row ->
            val old = oldByKey[importIdentity(row.tournamentId, row.match)]
            require(old == null || old == row) { "导入记录与已有手动比分冲突；未保存任何变更。" }
            old == null
        }
        val combined = previous + toAdd
        require(combined.size <= MAX_IMPORTED_MATCHES) { "手动比分最多保存 ${MAX_IMPORTED_MATCHES} 条。" }
        val serialized = encodeImports(combined)
        require(serialized.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) { "所有手动记录的合计大小超过 512 KiB。" }
        require(prefs.edit().putString("imported_matches", serialized).commit()) {
            "存储失败，原有记录未修改。"
        }
        imported.value = combined
        return toAdd.size
    }

    private fun load(): Set<Source> =
        Source.entries.filter { prefs.getBoolean(key(it), true) }.toSet()

    private fun key(source: Source) = "source_enabled_${source.name}"

    fun setEnabled(source: Source, on: Boolean) {
        prefs.edit().putBoolean(key(source), on).apply()
        enabled.value = if (on) enabled.value + source else enabled.value - source
    }
}

/**
 * 综合结果合并层：页面永远展示「已启用数据源的综合结果」。
 * - 按记录身份去重（快照本身已去重，一条记录只保留一份并带多来源标记）；
 * - 只被已关闭数据源核实的记录（sources 与已启用集合无交集）从结果中剔除；
 * - 仍保留的记录，其展示来源 = 自身 sources ∩ 已启用集合（在 UI 层计算标注）。
 * 三个来源理论上应当一致；将来实时同步若发现同一记录数值冲突，
 * 按多数决（3 中取 2）采信并标记冲突——0.1.0 快照无冲突记录。
 */
object Merger {
    fun merged(tournament: Tournament, enabled: Set<Source>): Tournament {
        if (enabled.isEmpty()) {
            return tournament.copy(teams = emptyList(), matches = emptyList())
        }
        val teams = tournament.teams
            .filter { it.sources.any { s -> s in enabled } }
            .map { team ->
                val lineup = team.lineup?.takeIf { l -> l.sources.any { s -> s in enabled } }
                val matchLineups = team.matchLineups.filterValues { l ->
                    l.sources.any { s -> s in enabled }
                }
                if (lineup == team.lineup && matchLineups == team.matchLineups) team
                else team.copy(lineup = lineup, matchLineups = matchLineups)
            }
        val matches = tournament.matches.filter { it.sources.any { s -> s in enabled } }
        return tournament.copy(teams = teams, matches = matches)
    }

    /** 记录在当前已启用集合下应展示的来源标注，如「Google Sports · 直播吧」。 */
    fun attribution(sources: Set<Source>, enabled: Set<Source>): String =
        Source.entries.filter { it in sources && it in enabled }.joinToString(" · ") { it.label }
}
