package com.tokisport.app.data

import org.json.JSONObject
import org.json.JSONArray

const val MAX_IMPORT_BYTES = 512 * 1024
const val MAX_IMPORTED_MATCHES = 1000

data class ImportedMatch(val tournamentId: String, val match: MatchResult)

/** Treat reversed home/away and a changed date as the same stage/team matchup.
 * Imported scores cannot replace or pose as source-verified records. */
fun importIdentity(tournamentId: String, match: MatchResult): String =
    listOf(tournamentId, match.stage, minOf(match.homeTeamId, match.awayTeamId),
        maxOf(match.homeTeamId, match.awayTeamId)).joinToString("|")

fun decodeImports(text: String, base: List<Tournament>): List<ImportedMatch> {
    require(text.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) { "文件超过 512 KiB。" }
    val document = JSONObject(text)
    require(document.get("schema") == 1) { "仅支持 schema=1 的比分文件。" }
    val rows = document.getJSONArray("matches")
    require(rows.length() <= MAX_IMPORTED_MATCHES) { "比分条目过多。" }
    val byId = base.associateBy { it.id }
    val sourceKeys = base.flatMap { t -> t.matches.map { importIdentity(t.id, it) } }.toSet()
    val seen = mutableSetOf<String>()
    fun field(row: JSONObject, key: String, max: Int): String {
        val textValue = row.get(key) as? String ?: error("缺少有效字段 $key。")
        require(textValue.isNotBlank() && textValue.length <= max &&
            textValue.none { it.isISOControl() || it == '|' }) { "字段 $key 不合法。" }
        return textValue.trim()
    }
    fun score(row: JSONObject, key: String): Int {
        val number = row.get(key)
        require(number is Int && number in 0..99) { "比分必须为 0–99 的整数。" }
        return number
    }
    return (0 until rows.length()).map { index ->
        val row = rows.getJSONObject(index)
        val tournamentId = field(row, "tournamentId", 64)
        val t = byId[tournamentId] ?: error("赛事不受支持：$tournamentId")
        val teams = t.teams.map { it.id }.toSet() + t.extraTeamLabels.keys
        val home = field(row, "homeTeamId", 64)
        val away = field(row, "awayTeamId", 64)
        require(home != away && home in teams && away in teams) { "球队不存在或相同。" }
        val match = MatchResult(
            stage = field(row, "stage", 60),
            date = field(row, "date", 40),
            homeTeamId = home,
            awayTeamId = away,
            homeScore = score(row, "homeScore"),
            awayScore = score(row, "awayScore"),
            note = "",
            sources = setOf(Source.MANUAL),
        )
        val key = importIdentity(tournamentId, match)
        require(key !in sourceKeys) { "与自带快照的赛事阶段及球队重复；不覆盖已收录数据。" }
        require(seen.add(key)) { "文件内存在重复比赛；请检查后重新导入。" }
        ImportedMatch(tournamentId, match)
    }
}

fun encodeImports(rows: List<ImportedMatch>): String = JSONObject()
    .put("schema", 1)
    .put("matches", JSONArray().also { array ->
        rows.forEach { (id, m) ->
            array.put(JSONObject().put("tournamentId", id).put("stage", m.stage)
                .put("date", m.date).put("homeTeamId", m.homeTeamId).put("awayTeamId", m.awayTeamId)
                .put("homeScore", m.homeScore).put("awayScore", m.awayScore))
        }
    }).toString()

fun withImports(base: List<Tournament>, imported: List<ImportedMatch>): List<Tournament> =
    base.map { t -> t.copy(matches = t.matches + imported.filter { it.tournamentId == t.id }.map { it.match }) }
