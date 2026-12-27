package com.bariesports.register

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationTest {

    @Test
    fun formatsSquadMessageWithoutUidAndPreservesUnicode() {
        val payload = RegistrationPayload(
            tournamentName = "Weekend Cup #1",
            mode = TournamentMode.SQUAD,
            teamName = "JSR☠Pirates",
            players = listOf(
                PlayerEntry("M♡i&hiRO"),
                PlayerEntry("GØJØ98"),
                PlayerEntry("Faizu*~king"),
                PlayerEntry("BARI_02™"),
                PlayerEntry("Sub|Name", isSubstitute = true),
            ),
        )

        val msg = payload.toMessage()
        assertTrue(msg.startsWith("BARI ESPORTS REG"))
        assertTrue(msg.contains("Tournament: Weekend Cup #1"))
        assertTrue(msg.contains("Mode: Squad"))
        assertTrue(msg.contains("Team: JSR☠Pirates"))
        assertTrue(msg.contains("1. M♡i&hiRO"))
        assertTrue(msg.contains("4. BARI_02™"))
        assertTrue(msg.contains("5. Sub|Name (Sub)"))
        assertFalse(msg.contains("UID"))
        assertFalse(msg.contains("| 123"))

        val sms = RegistrationPayload.estimateSms(msg)
        assertTrue(sms.isUnicode)
        assertTrue(sms.segments > 1)
    }

    @Test
    fun detectsDuplicatePlayerNamesCaseInsensitively() {
        val players = listOf(
            PlayerEntry("Alpha"),
            PlayerEntry("  alpha  "),
            PlayerEntry("Bravo"),
        )
        assertEquals("alpha", RegistrationPayload.findDuplicatePlayerName(players))

        val unique = listOf(
            PlayerEntry("JSR☠Pirates"),
            PlayerEntry("BARI_02™"),
        )
        assertNull(RegistrationPayload.findDuplicatePlayerName(unique))
    }

    @Test
    fun asciiMessageUsesGsm7Limit() {
        val sms = RegistrationPayload.estimateSms("BARI ESPORTS REG\nTeam: Alpha")
        assertFalse(sms.isUnicode)
        assertEquals(1, sms.segments)
    }

    @Test
    fun buildsWaMeUrlWithDigitsOnlyAndEncodedText() {
        val url = RegistrationPayload.buildWhatsAppUrl("+91 99999-88888", "Hello Team A & B")
        assertEquals("https://wa.me/919999988888?text=Hello%20Team%20A%20%26%20B", url)
    }

    @Test
    fun soloModeUsesGameNameAsTeamName() {
        val payload = RegistrationPayload(
            tournamentName = "Solo Clash",
            mode = TournamentMode.SOLO,
            teamName = "BARI_02™",
            players = listOf(PlayerEntry("BARI_02™")),
        )
        val msg = payload.toMessage()
        assertTrue(msg.contains("Mode: Solo"))
        assertTrue(msg.contains("Team: BARI_02™"))
        assertTrue(msg.contains("1. BARI_02™"))
    }
}
