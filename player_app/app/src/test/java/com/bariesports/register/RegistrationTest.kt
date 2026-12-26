package com.bariesports.register

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationTest {

    @Test
    fun formatsSquadMessagePreservingUnicode() {
        val payload = RegistrationPayload(
            tournamentName = "Weekend Cup #1",
            mode = TournamentMode.SQUAD,
            teamName = "JSR☠Pirates",
            players = listOf(
                PlayerEntry("M♡i&hiRO", "123456789"),
                PlayerEntry("GØJØ98", "987654321"),
                PlayerEntry("Faizu*~king", "555666777"),
                PlayerEntry("BARI_02™", "111222333"),
                PlayerEntry("Sub|Name", "444555666", isSubstitute = true),
            ),
        )

        val msg = payload.toMessage()
        assertTrue(msg.startsWith("BARI ESPORTS REG"))
        assertTrue(msg.contains("Tournament: Weekend Cup #1"))
        assertTrue(msg.contains("Mode: Squad"))
        assertTrue(msg.contains("Team: JSR☠Pirates"))
        assertTrue(msg.contains("1. M♡i&hiRO | 123456789"))
        assertTrue(msg.contains("4. BARI_02™ | 111222333"))
        assertTrue(msg.contains("5. Sub|Name | 444555666 (Sub)"))

        val sms = RegistrationPayload.estimateSms(msg)
        assertTrue(sms.isUnicode)
        assertTrue(sms.segments > 1)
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
}
