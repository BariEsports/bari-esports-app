package com.bariesports.organizer

object PointsCalculator {

    /**
     * Returns an error message if any two teams share the same placement or
     * if any entry has an invalid placement (< 1) or negative kills.
     */
    fun validateMatchResults(entries: List<MatchResultEntry>): String? {
        val seenPlacements = mutableSetOf<Int>()
        for (entry in entries) {
            if (entry.placement < 1) {
                return "Placements must be 1 or higher."
            }
            if (entry.kills < 0) {
                return "Kills cannot be negative."
            }
            if (!seenPlacements.add(entry.placement)) {
                return "Duplicate placement #${entry.placement} is not allowed."
            }
        }
        return null
    }

    /**
     * Calculates tournament standings using the tiebreaker order:
     * 1. Total points DESC
     * 2. Total Booyahs (placement == 1) DESC
     * 3. Total placement points DESC
     * 4. Total kills DESC
     * 5. Latest match placement ASC (nulls last)
     */
    fun calculateStandings(tournament: Tournament): List<StandingRow> {
        val rules = tournament.pointsRules
        val latestMatchWithResults = tournament.matches
            .filter { it.results.isNotEmpty() }
            .maxByOrNull { it.matchNumber }

        val rows = tournament.teams.map { team ->
            var matchesPlayed = 0
            var booyahs = 0
            var totalKills = 0
            var placementPoints = 0
            var killPoints = 0
            var latestPlacement: Int? = null

            for (match in tournament.matches) {
                val res = match.results.firstOrNull { it.teamId == team.id } ?: continue
                matchesPlayed++
                if (res.placement == 1) booyahs++
                totalKills += res.kills
                placementPoints += rules.pointsForPlacement(res.placement)
                killPoints += res.kills * rules.pointsPerKill
                if (match.id == latestMatchWithResults?.id) {
                    latestPlacement = res.placement
                }
            }

            StandingRow(
                rank = 0,
                teamId = team.id,
                teamName = team.teamName,
                matchesPlayed = matchesPlayed,
                booyahs = booyahs,
                killPoints = killPoints,
                totalKills = totalKills,
                placementPoints = placementPoints,
                totalPoints = placementPoints + killPoints,
                latestMatchPlacement = latestPlacement,
            )
        }

        val sorted = rows.sortedWith(
            compareByDescending<StandingRow> { it.totalPoints }
                .thenByDescending { it.booyahs }
                .thenByDescending { it.placementPoints }
                .thenByDescending { it.totalKills }
                .thenBy { it.latestMatchPlacement ?: Int.MAX_VALUE }
                .thenBy { it.teamName.lowercase() }
        )

        return sorted.mapIndexed { index, row -> row.copy(rank = index + 1) }
    }
}
