package com.bariesports.organizer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Geometry-aware OCR line passed from ML Kit (or unit tests). */
data class OcrLineBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/** One parsed row from a single Free Fire result screenshot. */
data class ScannedRow(
    val placement: Int,
    val kills: Int,
    val rawNameText: String,
    val placementInferred: Boolean = false,
)

enum class MatchConfidence {
    MATCHED,
    UNCERTAIN,
    UNMATCHED,
}

/** Merged row across one or more overlapping screenshots, matched to registered teams. */
data class ReviewedScanRow(
    val placement: Int,
    val kills: Int,
    val rawNameText: String,
    val matchedTeamId: String?,
    val confidence: MatchConfidence,
    val matchScore: Double,
    val note: String = "",
)

object ScreenshotResultParser {

    // Matches "12 Eliminations", "1 Elimination", or right-edge clipped "0 Eliminati"
    private val ELIM_REGEX = Regex("(\\d{1,2})\\s*e[l1i]im[a-z]*", RegexOption.IGNORE_CASE)
    private val ELIM_WORD_ONLY = Regex("\\be[l1i]im[a-z]*\\b", RegexOption.IGNORE_CASE)
    private val PURE_NUMBER = Regex("^\\d{1,2}$")
    private val UI_NOISE = setOf("free", "fire", "india", "back", "max", "eliminations", "elimination", "eliminati")

    /**
     * Parses a single 2-column Free Fire India / MAX match result screenshot.
     * Left column holds placements 1..6; right column holds scrolled placements (7..12, 13..18, 19..24, etc.).
     */
    fun parseSingleScreenshot(
        lines: List<OcrLineBox>,
        imageWidth: Float,
        imageHeight: Float,
    ): List<ScannedRow> {
        if (lines.isEmpty() || imageWidth <= 0f || imageHeight <= 0f) return emptyList()

        // Ignore header logo ("FREE FIRE INDIA") and footer ("BACK")
        val contentLines = lines.filter { line ->
            val yNorm = line.centerY / imageHeight
            val low = line.text.trim().lowercase()
            yNorm in 0.16f..0.88f && low !in UI_NOISE
        }

        val splitX = imageWidth * 0.52f
        val leftLines = contentLines.filter { it.centerX < splitX }
        val rightLines = contentLines.filter { it.centerX >= splitX }
        val rowTolerance = imageHeight * 0.048f

        val leftRows = parsePanel(leftLines, isLeftPanel = true, rowTolerance = rowTolerance)
        val rightRows = parsePanel(rightLines, isLeftPanel = false, rowTolerance = rowTolerance)
        return (leftRows + rightRows).sortedBy { it.placement }
    }

    private fun parsePanel(
        lines: List<OcrLineBox>,
        isLeftPanel: Boolean,
        rowTolerance: Float,
    ): List<ScannedRow> {
        if (lines.isEmpty()) return emptyList()

        // Group OCR lines into horizontal row bands by Y coordinate
        val sortedByY = lines.sortedBy { it.centerY }
        val bands = mutableListOf<MutableList<OcrLineBox>>()
        for (line in sortedByY) {
            val band = bands.lastOrNull()
            if (band == null || abs(line.centerY - band.map { it.centerY }.average().toFloat()) > rowTolerance) {
                bands.add(mutableListOf(line))
            } else {
                band.add(line)
            }
        }

        val results = mutableListOf<ScannedRow>()
        bands.forEachIndexed { bandIdx, band ->
            val ordered = band.sortedBy { it.left }
            val fullRowText = ordered.joinToString(" ") { it.text.trim() }

            // Sum kills across all players in the row (supports solo, duo, or squad lines)
            val killMatches = ELIM_REGEX.findAll(fullRowText).toList()
            val killsTotal = killMatches.sumOf { it.groupValues[1].toIntOrNull() ?: 0 }

            // Find standalone placement badge near left edge of the panel
            var placement: Int? = null
            var inferred = false
            val first = ordered.firstOrNull()
            if (first != null && PURE_NUMBER.matches(first.text.trim())) {
                val n = first.text.trim().toIntOrNull()
                if (n != null && n in 1..48) {
                    placement = n
                }
            } else {
                // Handle leading digit merged with text, e.g. "4 ?xM1887!*" or "13 VT Raghav"
                val leadingMatch = Regex("^(\\d{1,2})\\s+.+").matchEntire(first?.text?.trim().orEmpty())
                val n = leadingMatch?.groupValues?.get(1)?.toIntOrNull()
                if (n != null && n in 1..48) {
                    placement = n
                }
            }

            // Stylized 1/2/3 graphic badges on the left panel are sometimes skipped by OCR
            if (placement == null && isLeftPanel && bandIdx in 0..5) {
                placement = bandIdx + 1
                inferred = true
            }
            if (placement == null) return@forEachIndexed

            // Strip placement badge & "N Eliminations" tokens to keep raw player names
            val cleanedName = ordered
                .mapIndexed { idx, box ->
                    val raw = box.text.trim()
                    if (idx == 0 && PURE_NUMBER.matches(raw)) "" else raw
                }
                .joinToString(" ")
                .replace(ELIM_REGEX, " ")
                .replace(ELIM_WORD_ONLY, " ")
                .replace(Regex("^\\d{1,2}\\s+"), "")
                .replace(Regex("\\s+"), " ")
                .trim()

            // Skip empty noise bands
            if (cleanedName.isEmpty() && killMatches.isEmpty()) return@forEachIndexed

            results.add(
                ScannedRow(
                    placement = placement,
                    kills = killsTotal,
                    rawNameText = cleanedName,
                    placementInferred = inferred,
                )
            )
        }
        return results
    }

    /**
     * Merges overlapping screenshots by placement, flags any conflicting kills,
     * and fuzzy-matches names against registered teams. Never saves automatically.
     */
    fun mergeAndMatch(
        screenshotBatches: List<List<ScannedRow>>,
        teams: List<TeamRecord>,
    ): List<ReviewedScanRow> {
        val grouped = linkedMapOf<Int, MutableList<ScannedRow>>()
        for (batch in screenshotBatches) {
            for (row in batch) {
                grouped.getOrPut(row.placement) { mutableListOf() }.add(row)
            }
        }

        return grouped.entries.sortedBy { it.key }.map { (placement, candidates) ->
            // Prefer the candidate with the longest/most readable name text and non-inferred placement
            val best = candidates.maxWithOrNull(
                compareBy<ScannedRow> { !it.placementInferred }
                    .thenBy { it.rawNameText.length }
                    .thenBy { it.kills }
            )!!

            val distinctKills = candidates.map { it.kills }.distinct()
            val hasKillConflict = distinctKills.size > 1

            val (teamId, score, ambiguous) = findBestTeamMatch(best.rawNameText, teams)
            val notes = mutableListOf<String>()
            if (best.placementInferred) notes.add("Placement inferred from row position")
            if (hasKillConflict) notes.add("Overlapping shots differ on kills: ${distinctKills.joinToString("/")}")
            if (ambiguous) notes.add("Similar score for multiple teams")

            val confidence = when {
                teamId == null || score < 0.35 -> MatchConfidence.UNMATCHED
                hasKillConflict || ambiguous || best.placementInferred || score < 0.78 -> MatchConfidence.UNCERTAIN
                else -> MatchConfidence.MATCHED
            }

            // Pre-select best suggestion for MATCHED and CHECK so the organizer only
            // has to cross-check instead of re-picking every slightly different name.
            // Never auto-saves: user must tap "Save Verified".
            val safeTeamId = if (confidence == MatchConfidence.UNMATCHED) null else teamId

            ReviewedScanRow(
                placement = placement,
                kills = best.kills,
                rawNameText = best.rawNameText.ifBlank { "(unreadable)" },
                matchedTeamId = safeTeamId,
                confidence = confidence,
                matchScore = score,
                note = notes.joinToString(" • "),
            )
        }
    }

    private fun findBestTeamMatch(
        rawOcrText: String,
        teams: List<TeamRecord>,
    ): Triple<String?, Double, Boolean> {
        if (teams.isEmpty() || rawOcrText.isBlank()) return Triple(null, 0.0, false)
        val ocrNorm = normalizeForMatch(rawOcrText)
        if (ocrNorm.isEmpty()) return Triple(null, 0.0, false)

        // Also keep individual alphanumeric tokens (helps when Korean/symbols split names)
        val ocrTokens = rawOcrText
            .split(Regex("[^A-Za-z0-9@\\$!|]+"))
            .map { normalizeForMatch(it) }
            .filter { it.length >= 2 }

        val scored = teams.map { team ->
            var bestScore = scoreCandidateAgainstOcr(team.teamName, ocrNorm, ocrTokens)
            for (player in team.players) {
                val s = scoreCandidateAgainstOcr(player, ocrNorm, ocrTokens)
                if (s > bestScore) bestScore = s
            }
            team.id to bestScore
        }.sortedByDescending { it.second }

        val top = scored.first()
        val second = scored.getOrNull(1)
        val ambiguous = second != null && top.second >= 0.35 && (top.second - second.second) < 0.08
        return Triple(top.first, top.second, ambiguous)
    }

    /**
     * Scores a plain registered name (e.g. "void") against a noisy/stylish OCR line
     * (e.g. "배드VOID", "xxv0ld fwspratham", "JSR-†Pirates").
     */
    internal fun scoreCandidateAgainstOcr(
        registeredName: String,
        ocrNorm: String,
        ocrTokens: List<String>,
    ): Double {
        val target = normalizeForMatch(registeredName)
        if (target.isEmpty() || ocrNorm.isEmpty()) return 0.0

        // 1. Exact full match
        if (ocrNorm == target) return 1.0

        // 2. Exact substring match (e.g. "void" inside "배드void" or "jsrpirates")
        if (target.length >= 3 && ocrNorm.contains(target)) return 0.94
        if (ocrNorm.length >= 3 && target.contains(ocrNorm)) return 0.88

        // 3. Whole-string similarity
        var best = similarity(ocrNorm, target)

        // 4. Token-level similarity (handles multi-player rows & clan tags)
        for (tok in ocrTokens) {
            if (tok == target) return 0.98
            val s = similarity(tok, target)
            if (s > best) best = s
        }

        // 5. Sliding-window fuzzy substring match (handles "v0ld" / "vo1d" buried inside noisy OCR)
        if (target.length >= 3 && ocrNorm.length > target.length) {
            val minWin = max(2, target.length - 1)
            val maxWin = min(ocrNorm.length, target.length + 1)
            for (winLen in minWin..maxWin) {
                for (start in 0..(ocrNorm.length - winLen)) {
                    val sub = ocrNorm.substring(start, start + winLen)
                    val s = similarity(sub, target)
                    // Slightly discount sliding-window fuzzy hits so exact matches always win
                    val weighted = if (s >= 1.0) 0.94 else s * 0.92
                    if (weighted > best) best = weighted
                }
            }
        }

        return best.coerceIn(0.0, 1.0)
    }

    /** Normalizes stylish Unicode fonts, leetspeak, and common OCR lookalikes. */
    fun normalizeForMatch(input: String): String {
        val pre = input.lowercase()
            .replace("rn", "m")
            .replace("vv", "w")
            .replace("cl", "d")
        val sb = StringBuilder()
        for (ch in pre) {
            val mapped = when (ch) {
                'ø', '0', '°', '¤', '○', 'ⓞ' -> 'o'
                '1', '!', '¡', 'ⓘ', 'ι', 'ı', 'l', '|' -> 'i'
                '3', 'ⓔ', '€', '£' -> 'e'
                '4', '@', 'ⓐ' -> 'a'
                '5', '$', 'ⓢ', '§' -> 's'
                '7', 'ⓣ' -> 't'
                '8', 'ⓑ', 'ß' -> 'b'
                '¢' -> 'c'
                '×' -> 'x'
                else -> ch
            }
            if (mapped in 'a'..'z' || mapped in '0'..'9') {
                sb.append(mapped)
            }
        }
        return sb.toString()
    }

    private fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val dist = levenshtein(a, b)
        val maxLen = max(a.length, b.length)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }
}
