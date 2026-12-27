package com.bariesports.organizer

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PointsRules(
    val placementPoints: Map<Int, Int> = defaultPlacementPoints(),
    val pointsPerKill: Int = 1,
) {
    fun pointsForPlacement(placement: Int): Int = placementPoints[placement] ?: 0

    fun toJson(): JSONObject = JSONObject().apply {
        val mapObj = JSONObject()
        placementPoints.entries.sortedBy { it.key }.forEach { (place, pts) ->
            mapObj.put(place.toString(), pts)
        }
        put("placementPoints", mapObj)
        put("pointsPerKill", pointsPerKill)
    }

    companion object {
        fun defaultPlacementPoints(): Map<Int, Int> = mapOf(
            1 to 12,
            2 to 9,
            3 to 8,
            4 to 7,
            5 to 6,
            6 to 5,
            7 to 4,
            8 to 3,
            9 to 2,
            10 to 1,
        )

        fun fromJson(obj: JSONObject?): PointsRules {
            if (obj == null) return PointsRules()
            val map = mutableMapOf<Int, Int>()
            val mapObj = obj.optJSONObject("placementPoints")
            if (mapObj != null) {
                val keys = mapObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val place = k.toIntOrNull() ?: continue
                    map[place] = mapObj.optInt(k, 0)
                }
            }
            val ppk = obj.optInt("pointsPerKill", 1).coerceAtLeast(0)
            return PointsRules(
                placementPoints = if (map.isEmpty()) defaultPlacementPoints() else map,
                pointsPerKill = ppk,
            )
        }
    }
}

data class TeamRecord(
    val id: String = UUID.randomUUID().toString(),
    val teamName: String,
    val mode: String,
    val players: List<String>,
    val assignedMatchId: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("teamName", teamName)
        put("mode", mode)
        put("players", JSONArray(players))
        put("assignedMatchId", assignedMatchId ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(obj: JSONObject): TeamRecord {
            val arr = obj.optJSONArray("players") ?: JSONArray()
            val players = buildList {
                for (i in 0 until arr.length()) {
                    val name = arr.optString(i).trim()
                    if (name.isNotEmpty()) add(name)
                }
            }
            val assigned = if (obj.isNull("assignedMatchId")) null else obj.optString("assignedMatchId").takeIf { it.isNotBlank() }
            return TeamRecord(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                teamName = obj.optString("teamName"),
                mode = obj.optString("mode", "Squad"),
                players = players,
                assignedMatchId = assigned,
            )
        }
    }
}

data class MatchResultEntry(
    val teamId: String,
    val placement: Int,
    val kills: Int,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("teamId", teamId)
        put("placement", placement)
        put("kills", kills)
    }

    companion object {
        fun fromJson(obj: JSONObject): MatchResultEntry = MatchResultEntry(
            teamId = obj.optString("teamId"),
            placement = obj.optInt("placement", 0),
            kills = obj.optInt("kills", 0),
        )
    }
}

data class MatchInfo(
    val id: String = UUID.randomUUID().toString(),
    val matchNumber: Int,
    val label: String = "",
    val whatsappGroupLink: String = "",
    val roomId: String = "",
    val roomPassword: String = "",
    val scheduledTime: String = "",
    val results: List<MatchResultEntry> = emptyList(),
) {
    val displayTitle: String
        get() = if (label.isBlank()) "Match $matchNumber" else "Match $matchNumber · $label"

    fun buildGroupLinkReply(tournamentName: String, teamName: String? = null): String {
        val greeting = if (teamName.isNullOrBlank()) {
            "Your registration for $tournamentName ($displayTitle) is confirmed!"
        } else {
            "Registration confirmed for $teamName in $tournamentName ($displayTitle)!"
        }
        val linkLine = if (whatsappGroupLink.isBlank()) {
            "(Group link not set yet)"
        } else {
            whatsappGroupLink.trim()
        }
        return "$greeting\nJoin your match's WhatsApp group:\n$linkLine"
    }

    fun buildRoomDetailsMessage(tournamentName: String): String = buildString {
        appendLine("BARI ESPORTS — $displayTitle")
        appendLine("Tournament: $tournamentName")
        if (scheduledTime.isNotBlank()) {
            appendLine("Time: ${scheduledTime.trim()}")
        }
        appendLine("Room ID: ${roomId.trim().ifEmpty { "TBA" }}")
        appendLine("Password: ${roomPassword.trim().ifEmpty { "TBA" }}")
        append("Please join on time. Good luck!")
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("matchNumber", matchNumber)
        put("label", label)
        put("whatsappGroupLink", whatsappGroupLink)
        put("roomId", roomId)
        put("roomPassword", roomPassword)
        put("scheduledTime", scheduledTime)
        val resArr = JSONArray()
        results.forEach { resArr.put(it.toJson()) }
        put("results", resArr)
    }

    companion object {
        fun fromJson(obj: JSONObject): MatchInfo {
            val resArr = obj.optJSONArray("results") ?: JSONArray()
            val results = buildList {
                for (i in 0 until resArr.length()) {
                    resArr.optJSONObject(i)?.let { add(MatchResultEntry.fromJson(it)) }
                }
            }
            return MatchInfo(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                matchNumber = obj.optInt("matchNumber", 1),
                label = obj.optString("label", ""),
                whatsappGroupLink = obj.optString("whatsappGroupLink", ""),
                roomId = obj.optString("roomId", ""),
                roomPassword = obj.optString("roomPassword", ""),
                scheduledTime = obj.optString("scheduledTime", ""),
                results = results,
            )
        }
    }
}

data class Tournament(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val mode: String = "Squad",
    val isSingleMatch: Boolean = false,
    val whatsappGroupLink: String = "",
    val pointsRules: PointsRules = PointsRules(),
    val teams: List<TeamRecord> = emptyList(),
    val matches: List<MatchInfo> = listOf(MatchInfo(matchNumber = 1)),
) {
    /** Ready reply containing the single tournament WhatsApp group invite link. */
    fun buildGroupLinkReply(teamName: String? = null, matchLabel: String? = null): String {
        val context = if (matchLabel.isNullOrBlank()) name else "$name ($matchLabel)"
        val greeting = if (teamName.isNullOrBlank()) {
            "Your registration for $context is confirmed!"
        } else {
            "Registration confirmed for $teamName in $context!"
        }
        val linkLine = if (whatsappGroupLink.isBlank()) {
            "(Group link not set yet)"
        } else {
            whatsappGroupLink.trim()
        }
        return "$greeting\nJoin the WhatsApp group:\n$linkLine"
    }
    /** Avoids repeating the mode (e.g. "Solo (Solo)" or "Sunday 8 PM Solo (Solo)"). */
    val displayLabel: String
        get() {
            val trimmedName = name.trim()
            val trimmedMode = mode.trim()
            val alreadyHasMode = Regex("\\b${Regex.escape(trimmedMode)}\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(trimmedName)
            val base = if (alreadyHasMode) trimmedName else "$trimmedName ($trimmedMode)"
            return if (isSingleMatch) "$base · 1 Match" else "$base · ${matches.size} Matches"
        }

    /** Removes a match, unassigns any teams linked to it, and renumbers the rest 1..N. */
    fun removeMatch(matchId: String): Tournament {
        if (matches.size <= 1) return this
        val remaining = matches
            .filterNot { it.id == matchId }
            .sortedBy { it.matchNumber }
            .mapIndexed { idx, m -> m.copy(matchNumber = idx + 1) }
        val updatedTeams = teams.map { team ->
            if (team.assignedMatchId == matchId) team.copy(assignedMatchId = null) else team
        }
        return copy(
            matches = remaining,
            teams = updatedTeams,
            isSingleMatch = remaining.size == 1 && isSingleMatch,
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("mode", mode)
        put("isSingleMatch", isSingleMatch)
        put("whatsappGroupLink", whatsappGroupLink)
        put("pointsRules", pointsRules.toJson())
        val tArr = JSONArray()
        teams.forEach { tArr.put(it.toJson()) }
        put("teams", tArr)
        val mArr = JSONArray()
        matches.forEach { mArr.put(it.toJson()) }
        put("matches", mArr)
    }

    companion object {
        fun fromJson(obj: JSONObject): Tournament {
            val tArr = obj.optJSONArray("teams") ?: JSONArray()
            val teams = buildList {
                for (i in 0 until tArr.length()) {
                    tArr.optJSONObject(i)?.let { add(TeamRecord.fromJson(it)) }
                }
            }
            val mArr = obj.optJSONArray("matches") ?: JSONArray()
            val matches = buildList {
                for (i in 0 until mArr.length()) {
                    mArr.optJSONObject(i)?.let { add(MatchInfo.fromJson(it)) }
                }
            }
            val fallbackLink = matches.firstOrNull { it.whatsappGroupLink.isNotBlank() }?.whatsappGroupLink.orEmpty()
            return Tournament(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = obj.optString("name", "Tournament"),
                mode = obj.optString("mode", "Squad"),
                isSingleMatch = obj.optBoolean("isSingleMatch", false),
                whatsappGroupLink = obj.optString("whatsappGroupLink", fallbackLink),
                pointsRules = PointsRules.fromJson(obj.optJSONObject("pointsRules")),
                teams = teams,
                matches = if (matches.isEmpty()) listOf(MatchInfo(matchNumber = 1)) else matches,
            )
        }

        fun createWithMatchCount(
            name: String,
            mode: String,
            isSingleMatch: Boolean,
            matchCount: Int,
        ): Tournament {
            val safeCount = if (isSingleMatch) 1 else matchCount.coerceIn(1, 20)
            val matches = (1..safeCount).map { MatchInfo(matchNumber = it) }
            return Tournament(
                name = name,
                mode = mode,
                isSingleMatch = isSingleMatch,
                matches = matches,
            )
        }
    }
}

data class StandingRow(
    val rank: Int,
    val teamId: String,
    val teamName: String,
    val matchesPlayed: Int,
    val booyahs: Int,
    val killPoints: Int,
    val totalKills: Int,
    val placementPoints: Int,
    val totalPoints: Int,
    val latestMatchPlacement: Int?,
)

data class OrganizerStore(
    val schemaVersion: Int = 1,
    val tournaments: List<Tournament> = emptyList(),
    val activeTournamentId: String? = null,
) {
    fun toJsonString(): String = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("activeTournamentId", activeTournamentId ?: JSONObject.NULL)
        val arr = JSONArray()
        tournaments.forEach { arr.put(it.toJson()) }
        put("tournaments", arr)
    }.toString(2)

    companion object {
        fun fromJsonString(raw: String): OrganizerStore {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("tournaments") ?: throw IllegalArgumentException("Missing tournaments array.")
            val list = buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(Tournament.fromJson(it)) }
                }
            }
            val active = if (obj.isNull("activeTournamentId")) null else obj.optString("activeTournamentId").takeIf { it.isNotBlank() }
            return OrganizerStore(
                schemaVersion = obj.optInt("schemaVersion", 1),
                tournaments = list,
                activeTournamentId = active,
            )
        }
    }
}
