package com.tokisport.app.data

/** Stable identity across source preference changes; no score or mutable notes in the key. */
fun matchKey(tournamentId: String, match: MatchResult): String =
    listOf(tournamentId, match.stage, match.date, match.homeTeamId, match.awayTeamId).joinToString("|")

fun filteredMatches(
    tournament: Tournament,
    labels: Map<String, String>,
    query: String,
    favorites: Set<String>,
    favoritesOnly: Boolean,
): List<MatchResult> {
    val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val teams = tournament.teams.associateBy { it.id }
    return tournament.matches.filter { match ->
        val home = teams[match.homeTeamId]
        val away = teams[match.awayTeamId]
        val searchable = listOf(
            tournament.name, tournament.shortName, match.stage, match.date,
            match.homeTeamId, match.awayTeamId,
            labels[match.homeTeamId], labels[match.awayTeamId],
            home?.nameCn, home?.nameEn, away?.nameCn, away?.nameEn,
        ).filterNotNull().joinToString(" ")
        (!favoritesOnly || matchKey(tournament.id, match) in favorites) &&
            terms.all { searchable.contains(it, ignoreCase = true) }
    }
}
