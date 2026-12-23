package com.tokisport.app.data

import org.junit.Assert.*
import org.junit.Test

class MatchFeaturesTest {
    private val base = SnapshotData.tournaments
    private val example = """{"schema":1,"matches":[{"tournamentId":"wc2026","stage":"测试阶段","date":"2099-12-01","homeTeamId":"spain","awayTeamId":"argentina","homeScore":0,"awayScore":2}]}"""

    @Test fun importAndSearchRoundTrip() {
        val matches = decodeImports(example, base)
        assertEquals(matches, decodeImports(encodeImports(matches), base))
        assertEquals(setOf(Source.MANUAL), matches.single().match.sources)
        val original = base.first { it.id == "wc2026" }
        val updated = withImports(base, matches).first { it.id == original.id }
        assertEquals(original.teams, updated.teams)
        assertEquals(original.matches, updated.matches.dropLast(1))
        val key = matchKey(updated.id, matches.single().match)
        val query = filteredMatches(updated, emptyMap(), "SPAIN 2099", setOf(key), true)
        assertEquals(listOf(matches.single().match), query)
        assertTrue(filteredMatches(updated, emptyMap(), "2099", emptySet(), true).isEmpty())
    }

    @Test fun rejectsInvalidAndOfficialDuplicates() {
        val invalid = listOf(
            example.replace("2099-12-01", ""),
            example.replace("0,\"awayScore\"", "-1,\"awayScore\""),
            example.replace("0,\"awayScore\"", "1.5,\"awayScore\""),
            example.replace("spain", "not-a-team"),
            example.replace("测试阶段", "决赛"),
            example.replace("wc2026", "unknown"),
            example.replace("argentina", "spain")
        )
        invalid.forEach { candidate ->
            assertTrue("Must reject invalid import", runCatching { decodeImports(candidate, base) }.isFailure)
        }
    }
}
