package com.tokisport.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.tokisport.app.data.MatchResult
import com.tokisport.app.data.Merger
import com.tokisport.app.data.SourceSettings
import com.tokisport.app.data.TeamRecord
import com.tokisport.app.data.Tournament
import com.tokisport.app.ui.ArenaScreen
import com.tokisport.app.ui.AvatarButton
import com.tokisport.app.ui.FloatingNavBar
import com.tokisport.app.ui.FocusDetailScreen
import com.tokisport.app.ui.MatchDetailScreen
import com.tokisport.app.ui.NavEntry
import com.tokisport.app.ui.OverlayTitleHeader
import com.tokisport.app.ui.ProfileScreen
import com.tokisport.app.ui.StandingsScreen
import com.tokisport.app.ui.TeamDetailScreen
import com.tokisport.app.ui.TokiSportTheme
import com.tokisport.app.ui.TournamentChipRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import com.tokisport.app.data.matchKey
import com.tokisport.app.data.withImports

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = SourceSettings(applicationContext)
        setContent {
            TokiSportTheme {
                TokiSportApp(settings)
            }
        }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    ARENA("竞技", Icons.Rounded.SportsSoccer),
    STANDINGS("积分", Icons.Rounded.Leaderboard),
}

/** 二级页导航栈（焦点 / 球队 / 比赛详情 / 我的），后进先出，系统返回键逐层退。 */
private sealed interface Dest {
    data class Focus(val tournamentId: String) : Dest
    data class Team(val tournamentId: String, val team: TeamRecord) : Dest
    data class Match(val tournamentId: String, val match: MatchResult) : Dest
    data object Profile : Dest
}

@Composable
private fun TokiSportApp(settings: SourceSettings) {
    val dataSource = remember { com.tokisport.app.data.SnapshotSportsDataSource() }
    val base = remember { dataSource.tournaments() }
    val imported by settings.imported
    val tournaments = remember(base, imported) { withImports(base, imported) }
    val enabled by settings.enabled
    val favorites by settings.favorites

    var tab by remember { mutableStateOf(Tab.ARENA) }
    var query by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var tournamentId by remember { mutableStateOf(tournaments.first().id) }
    var stack by remember { mutableStateOf<List<Dest>>(emptyList()) }
    val current = stack.lastOrNull()

    // 综合结果：全部赛事按已启用数据源合并后的视图（竞技页统一展示、积分页按选中赛事）。
    val mergedAll = remember(tournaments, enabled) {
        tournaments.map { Merger.merged(it, enabled) }
    }
    val labelsByTournament = remember(tournaments) {
        tournaments.associate { t ->
            t.id to (t.teams.associate { it.id to "${it.flag} ${it.nameCn}" } + t.extraTeamLabels)
        }
    }
    fun mergedOf(id: String): Tournament = mergedAll.first { it.id == id }
    fun push(dest: Dest) { stack = stack + dest }
    fun pop() { stack = stack.dropLast(1) }

    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    Scaffold(
        topBar = {
            OverlayTitleHeader(
                title = when (val dest = current) {
                    null -> tab.label
                    is Dest.Focus -> mergedOf(dest.tournamentId).name
                    is Dest.Team -> dest.team.nameCn
                    is Dest.Match -> "比赛详情"
                    Dest.Profile -> "我的"
                },
                onBack = if (current != null) ({ pop() }) else null,
                trailing = when (val dest = current) {
                    null -> { { AvatarButton(onClick = { push(Dest.Profile) }) } }
                    is Dest.Match -> { {
                        val key = matchKey(dest.tournamentId, dest.match)
                        val selected = key in favorites
                        IconToggleButton(checked = selected, onCheckedChange = { settings.setFavorite(key, it) }) {
                            Icon(
                                if (selected) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = if (selected) "取消收藏比赛" else "收藏比赛",
                            )
                        }
                    } }
                    else -> null
                },
            )
        },
        bottomBar = {
            if (current == null) {
                FloatingNavBar(
                    entries = Tab.entries.map { NavEntry(it.icon, it.label) },
                    selectedIndex = Tab.entries.indexOf(tab),
                    onSelect = { tab = Tab.entries[it] },
                )
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
                when (val dest = current) {
                    null -> when (tab) {
                        Tab.ARENA -> ArenaScreen(
                            tournaments = mergedAll,
                            labelsByTournament = labelsByTournament,
                            enabled = enabled,
                            favorites = favorites,
                            query = query,
                            favoritesOnly = favoritesOnly,
                            onQueryChange = { query = it },
                            onFavoritesOnlyChange = { favoritesOnly = it },
                            onOpenProfile = { push(Dest.Profile) },
                            onOpenFocus = { push(Dest.Focus(it.id)) },
                            onOpenMatch = { t, m -> push(Dest.Match(t.id, m)) },
                        )
                        Tab.STANDINGS -> Column {
                            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                                TournamentChipRow(tournaments, tournamentId) { tournamentId = it }
                            }
                            StandingsScreen(
                                tournament = mergedOf(tournamentId),
                                enabled = enabled,
                                onOpenProfile = { push(Dest.Profile) },
                                onOpenTeam = { push(Dest.Team(tournamentId, it)) },
                            )
                        }
                    }
                    is Dest.Focus -> {
                        val t = mergedOf(dest.tournamentId)
                        FocusDetailScreen(
                            tournament = t,
                            labels = labelsByTournament[t.id] ?: emptyMap(),
                            enabled = enabled,
                            onOpenMatch = { tt, m -> push(Dest.Match(tt.id, m)) },
                        )
                    }
                    is Dest.Team -> {
                        val t = mergedOf(dest.tournamentId)
                        TeamDetailScreen(
                            tournament = t,
                            labels = labelsByTournament[t.id] ?: emptyMap(),
                            team = t.teams.firstOrNull { it.id == dest.team.id } ?: dest.team,
                            enabled = enabled,
                            onOpenTeam = { push(Dest.Team(dest.tournamentId, it)) },
                            onOpenMatch = { m -> push(Dest.Match(dest.tournamentId, m)) },
                        )
                    }
                    is Dest.Match -> {
                        val t = mergedOf(dest.tournamentId)
                        MatchDetailScreen(
                            tournament = t,
                            labels = labelsByTournament[t.id] ?: emptyMap(),
                            match = dest.match,
                            enabled = enabled,
                            onOpenTeam = { push(Dest.Team(dest.tournamentId, it)) },
                            onOpenMatch = { m -> push(Dest.Match(dest.tournamentId, m)) },
                        )
                    }
                    Dest.Profile -> ProfileScreen(
                        enabled = enabled,
                        onToggle = { source, on -> settings.setEnabled(source, on) },
                        onImport = { settings.importMatches(it) },
                        importedCount = imported.size,
                    )
                }
        }
    }
}
