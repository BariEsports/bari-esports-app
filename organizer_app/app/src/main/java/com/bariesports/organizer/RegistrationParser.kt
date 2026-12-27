package com.bariesports.organizer

data class ParsedRegistration(
    val tournamentName: String,
    val mode: String,
    val teamName: String,
    val players: List<String>,
)

sealed interface ParseResult {
    data class Success(val data: ParsedRegistration) : ParseResult
    data class Malformed(val errors: List<String>) : ParseResult
}

data class RegistrationConflicts(
    val duplicateTeamName: Boolean,
    val duplicatePlayersInsideTeam: List<String>,
    val playersAlreadyInTournament: List<Pair<String, String>>, // playerName to existingTeamName
) {
    val hasAny: Boolean
        get() = duplicateTeamName || duplicatePlayersInsideTeam.isNotEmpty() || playersAlreadyInTournament.isNotEmpty()
}

object RegistrationParser {
    private const val EXPECTED_HEADER = "BARI ESPORTS REG"
    private val VALID_MODES = setOf("squad", "duo", "solo")
    private val NUMBERED_LINE = Regex("^\\s*\\d+\\s*[.)\\-:]\\s*(.+)$")
    private val SUB_SUFFIX = Regex("\\s*\\(sub\\)\\s*$", RegexOption.IGNORE_CASE)

    fun normalizeKey(value: String): String = value.trim().lowercase()

    fun parse(rawMessage: String): ParseResult {
        val lines = rawMessage
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val errors = mutableListOf<String>()
        if (lines.isEmpty()) {
            return ParseResult.Malformed(listOf("Message is empty."))
        }

        if (!lines.first().equals(EXPECTED_HEADER, ignoreCase = true)) {
            errors.add("Missing header \"$EXPECTED_HEADER\" on the first line.")
        }

        var tournamentName = ""
        var mode = ""
        var teamName = ""
        val players = mutableListOf<String>()

        for (i in lines.indices) {
            val line = lines[i]
            if (i == 0 && line.equals(EXPECTED_HEADER, ignoreCase = true)) continue

            when {
                line.startsWith("Tournament:", ignoreCase = true) -> {
                    tournamentName = line.substringAfter(":").trim()
                }
                line.startsWith("Mode:", ignoreCase = true) -> {
                    mode = line.substringAfter(":").trim()
                }
                line.startsWith("Team:", ignoreCase = true) -> {
                    teamName = line.substringAfter(":").trim()
                }
                else -> {
                    val match = NUMBERED_LINE.matchEntire(line)
                    if (match != null) {
                        val cleaned = match.groupValues[1].replace(SUB_SUFFIX, "").trim()
                        if (cleaned.isEmpty()) {
                            errors.add("Empty player name on line: \"$line\"")
                        } else {
                            players.add(cleaned)
                        }
                    } else {
                        errors.add("Unrecognized line: \"$line\"")
                    }
                }
            }
        }

        if (tournamentName.isBlank()) errors.add("Missing \"Tournament:\" line.")
        if (mode.isBlank()) {
            errors.add("Missing \"Mode:\" line.")
        } else if (mode.lowercase() !in VALID_MODES) {
            errors.add("Invalid mode \"$mode\" (expected Squad, Duo, or Solo).")
        }
        if (teamName.isBlank()) errors.add("Missing \"Team:\" line.")
        if (players.isEmpty()) errors.add("No player lines found (expected lines like \"1. PlayerName\").")

        if (errors.isNotEmpty()) {
            return ParseResult.Malformed(errors)
        }

        val normalizedMode = mode.replaceFirstChar { it.uppercaseChar() }
            .let { if (it.equals("squad", true)) "Squad" else if (it.equals("duo", true)) "Duo" else "Solo" }

        return ParseResult.Success(
            ParsedRegistration(
                tournamentName = tournamentName,
                mode = normalizedMode,
                teamName = teamName,
                players = players,
            )
        )
    }

    fun checkConflicts(
        parsed: ParsedRegistration,
        existingTeams: List<TeamRecord>,
        ignoreTeamId: String? = null,
    ): RegistrationConflicts {
        val otherTeams = existingTeams.filter { it.id != ignoreTeamId }
        val teamKey = normalizeKey(parsed.teamName)
        val duplicateTeam = otherTeams.any { normalizeKey(it.teamName) == teamKey }

        val seenInTeam = mutableSetOf<String>()
        val dupInside = mutableListOf<String>()
        for (p in parsed.players) {
            val k = normalizeKey(p)
            if (!seenInTeam.add(k)) {
                dupInside.add(p)
            }
        }

        val existingPlayerMap = mutableMapOf<String, String>()
        for (t in otherTeams) {
            for (p in t.players) {
                existingPlayerMap.putIfAbsent(normalizeKey(p), t.teamName)
            }
        }

        val conflicts = mutableListOf<Pair<String, String>>()
        for (p in parsed.players) {
            val otherTeam = existingPlayerMap[normalizeKey(p)]
            if (otherTeam != null) {
                conflicts.add(p to otherTeam)
            }
        }

        return RegistrationConflicts(
            duplicateTeamName = duplicateTeam,
            duplicatePlayersInsideTeam = dupInside,
            playersAlreadyInTournament = conflicts,
        )
    }
}
