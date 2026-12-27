package com.bariesports.organizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizerLogicTest {

    @Test
    fun parsesUnicodeRegistrationWithoutUid() {
        val msg = """
            BARI ESPORTS REG
            Tournament: Weekend Cup #1
            Mode: Squad
            Team: JSR☠Pirates
            1. M♡i&hiRO
            2. GØJØ98
            3. Faizu*~king
            4. BARI_02™
            5. Sub|Name (Sub)
        """.trimIndent()

        val result = RegistrationParser.parse(msg)
        assertTrue(result is ParseResult.Success)
        val data = (result as ParseResult.Success).data
        assertEquals("Weekend Cup #1", data.tournamentName)
        assertEquals("Squad", data.mode)
        assertEquals("JSR☠Pirates", data.teamName)
        assertEquals(listOf("M♡i&hiRO", "GØJØ98", "Faizu*~king", "BARI_02™", "Sub|Name"), data.players)
    }

    @Test
    fun flagsMalformedRegistration() {
        val result = RegistrationParser.parse("hello bro add my team\n1. Ghost")
        assertTrue(result is ParseResult.Malformed)
        val errors = (result as ParseResult.Malformed).errors
        assertTrue(errors.any { it.contains("header", ignoreCase = true) })
        assertTrue(errors.any { it.contains("Tournament", ignoreCase = true) })
        assertTrue(errors.any { it.contains("Team", ignoreCase = true) })
    }

    @Test
    fun detectsPlayersAlreadyRegisteredInTournament() {
        val existing = listOf(
            TeamRecord(id = "t1", teamName = "NOVA", mode = "Squad", players = listOf("GØJØ98", "Other")),
        )
        val parsed = ParsedRegistration(
            tournamentName = "Cup",
            mode = "Squad",
            teamName = "Alpha",
            players = listOf("gøjØ98", "Fresh"),
        )
        val conflicts = RegistrationParser.checkConflicts(parsed, existing)
        assertEquals(1, conflicts.playersAlreadyInTournament.size)
        assertEquals("NOVA", conflicts.playersAlreadyInTournament.first().second)
    }

    @Test
    fun blocksDuplicatePlacementsAndAppliesTiebreakers() {
        val dupErr = PointsCalculator.validateMatchResults(
            listOf(
                MatchResultEntry("t1", placement = 1, kills = 5),
                MatchResultEntry("t2", placement = 1, kills = 3),
            )
        )
        assertNotNull(dupErr)
        assertNull(
            PointsCalculator.validateMatchResults(
                listOf(
                    MatchResultEntry("t1", placement = 1, kills = 5),
                    MatchResultEntry("t2", placement = 2, kills = 3),
                )
            )
        )

        val t1 = TeamRecord(id = "t1", teamName = "Team Booyah", mode = "Squad", players = listOf("A"))
        val t2 = TeamRecord(id = "t2", teamName = "Team Kills", mode = "Squad", players = listOf("B"))
        val tournament = Tournament(
            name = "Cup",
            teams = listOf(t1, t2),
            matches = listOf(
                MatchInfo(
                    matchNumber = 1,
                    results = listOf(
                        MatchResultEntry("t1", placement = 1, kills = 0), // 12 + 0 = 12, 1 Booyah
                        MatchResultEntry("t2", placement = 2, kills = 3), // 9 + 3 = 12, 0 Booyahs
                    ),
                )
            ),
        )
        val standings = PointsCalculator.calculateStandings(tournament)
        assertEquals("Team Booyah", standings[0].teamName)
        assertEquals(12, standings[0].totalPoints)
        assertEquals("Team Kills", standings[1].teamName)
    }

    @Test
    fun buildsGroupLinkReplyAndRoomMessage() {
        val match = MatchInfo(
            matchNumber = 2,
            label = "Bermuda",
            whatsappGroupLink = "https://chat.whatsapp.com/ABC123",
            roomId = "1234567",
            roomPassword = "999",
            scheduledTime = "8:30 PM IST",
        )
        val reply = match.buildGroupLinkReply("Weekend Cup", "JSR☠Pirates")
        assertTrue(reply.contains("JSR☠Pirates"))
        assertTrue(reply.contains("https://chat.whatsapp.com/ABC123"))

        val room = match.buildRoomDetailsMessage("Weekend Cup")
        assertTrue(room.contains("Room ID: 1234567"))
        assertTrue(room.contains("Password: 999"))
        assertTrue(room.contains("Time: 8:30 PM IST"))
    }

    @Test
    fun avoidsDuplicateSoloLabel() {
        assertEquals("Solo", Tournament(name = "Solo", mode = "Solo").displayLabel.substringBefore(" · "))
        assertEquals("Sunday 8 PM Solo", Tournament(name = "Sunday 8 PM Solo", mode = "Solo").displayLabel.substringBefore(" · "))
        assertEquals("Weekend Cup (Squad)", Tournament(name = "Weekend Cup", mode = "Squad").displayLabel.substringBefore(" · "))
    }

    @Test
    fun createsTournamentOrSingleMatchWithRequestedMatchCount() {
        val tourney = Tournament.createWithMatchCount(
            name = "Weekend Cup",
            mode = "Squad",
            isSingleMatch = false,
            matchCount = 4,
        )
        assertEquals(4, tourney.matches.size)
        assertEquals(false, tourney.isSingleMatch)
        assertEquals("Weekend Cup (Squad) · 4 Matches", tourney.displayLabel)

        val single = Tournament.createWithMatchCount(
            name = "Solo",
            mode = "Solo",
            isSingleMatch = true,
            matchCount = 5,
        )
        assertEquals(1, single.matches.size)
        assertEquals(true, single.isSingleMatch)
        assertEquals("Solo · 1 Match", single.displayLabel)
    }

    @Test
    fun deletesMatchUnassignsTeamsAndRenumbers() {
        val m1 = MatchInfo(id = "m1", matchNumber = 1)
        val m2 = MatchInfo(id = "m2", matchNumber = 2, results = listOf(MatchResultEntry("t1", 1, 5)))
        val m3 = MatchInfo(id = "m3", matchNumber = 3)
        val t1 = TeamRecord(id = "t1", teamName = "Alpha", mode = "Squad", players = listOf("A"), assignedMatchId = "m2")
        val tourney = Tournament(name = "Cup", teams = listOf(t1), matches = listOf(m1, m2, m3))

        val after = tourney.removeMatch("m2")
        assertEquals(2, after.matches.size)
        assertEquals(listOf(1, 2), after.matches.map { it.matchNumber })
        assertNull(after.teams.first().assignedMatchId)

        // Never deletes the last remaining match
        val singleAfter = after.removeMatch("m1").removeMatch("m3")
        assertEquals(1, singleAfter.matches.size)
    }
}
