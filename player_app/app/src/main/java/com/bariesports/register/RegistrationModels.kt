package com.bariesports.register

import java.net.URLEncoder
import kotlin.math.ceil

enum class TournamentMode(
    val label: String,
    val requiredPlayers: Int,
    val maxPlayers: Int,
) {
    SQUAD("Squad", 4, 6),
    DUO("Duo", 2, 3),
    SOLO("Solo", 1, 1),
}

data class PlayerEntry(
    val inGameName: String,
    val uid: String,
    val isSubstitute: Boolean = false,
)

data class SmsEstimate(
    val chars: Int,
    val segments: Int,
    val isUnicode: Boolean,
)

data class RegistrationPayload(
    val tournamentName: String,
    val mode: TournamentMode,
    val teamName: String,
    val players: List<PlayerEntry>,
) {
    /**
     * Short, readable, Unicode-safe message format.
     * The organizer app splits each player line on the *last* `|` so stylish
     * IGNs containing `|` or special symbols survive completely intact.
     */
    fun toMessage(): String {
        val sb = StringBuilder()
        sb.appendLine(HEADER)
        sb.appendLine("Tournament: ${tournamentName.trim()}")
        sb.appendLine("Mode: ${mode.label}")
        sb.appendLine("Team: ${teamName.trim()}")
        players.forEachIndexed { index, player ->
            val subSuffix = if (player.isSubstitute) " (Sub)" else ""
            sb.appendLine("${index + 1}. ${player.inGameName.trim()} | ${player.uid.trim()}$subSuffix")
        }
        return sb.toString().trimEnd()
    }

    companion object {
        const val HEADER = "BARI ESPORTS REG"

        fun normalizePhone(raw: String): String = raw.replace(Regex("[^0-9]"), "")

        fun buildWhatsAppUrl(phoneDigits: String, message: String): String {
            val clean = normalizePhone(phoneDigits)
            val encoded = URLEncoder.encode(message, Charsets.UTF_8.name()).replace("+", "%20")
            return "https://wa.me/$clean?text=$encoded"
        }

        fun estimateSms(text: String): SmsEstimate {
            val isUnicode = text.any { it.code > 127 }
            val chars = if (isUnicode) text.codePointCount(0, text.length) else text.length
            val singleLimit = if (isUnicode) 70 else 160
            val multiLimit = if (isUnicode) 67 else 153
            val segments = if (chars <= singleLimit) 1 else ceil(chars.toDouble() / multiLimit).toInt()
            return SmsEstimate(chars = chars, segments = segments, isUnicode = isUnicode)
        }
    }
}
