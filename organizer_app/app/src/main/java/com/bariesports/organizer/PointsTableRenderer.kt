package com.bariesports.organizer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils

/**
 * Renders a crisp 1080x1350 PNG points table directly with Android Canvas.
 * No AI image generation, no Garena logos or artwork.
 */
object PointsTableRenderer {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    fun render(
        tournamentName: String,
        matchLabel: String,
        standings: List<StandingRow>,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Background gradient (dark crimson esports theme)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, HEIGHT.toFloat(),
                Color.parseColor("#1D0B0E"),
                Color.parseColor("#0B0A0D"),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        // Top accent bar
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E53935")
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), 14f, accentPaint)

        // Brand tag
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF6B66")
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.14f
        }
        canvas.drawText("BARI ESPORTS", 56f, 78f, brandPaint)

        // Tournament name (ellipsized if very long)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val ellipsizedTitle = TextUtils.ellipsize(
            tournamentName.ifBlank { "POINTS TABLE" },
            titlePaint,
            (WIDTH - 112).toFloat(),
            TextUtils.TruncateAt.END,
        ).toString()
        canvas.drawText(ellipsizedTitle, 56f, 146f, titlePaint)

        // Subtitle (match number / overall)
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D5C7CB")
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        canvas.drawText("OVERALL STANDINGS  •  $matchLabel", 56f, 192f, subPaint)

        // Table layout bounds
        val tableLeft = 48f
        val tableRight = WIDTH - 48f
        val headerTop = 228f
        val headerHeight = 56f
        val footerTop = HEIGHT - 76f

        // Column X coordinates
        val colRankX = tableLeft + 18f
        val colTeamX = tableLeft + 98f
        val colBooyahX = tableRight - 360f
        val colKillsX = tableRight - 255f
        val colPlaceX = tableRight - 145f
        val colTotalX = tableRight - 20f
        val teamMaxWidth = (colBooyahX - 40f) - colTeamX

        // Table header bar
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B71C1C")
        }
        canvas.drawRoundRect(
            RectF(tableLeft, headerTop, tableRight, headerTop + headerHeight),
            12f, 12f, headerBg,
        )

        val hPaintLeft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val hPaintCenter = Paint(hPaintLeft).apply { textAlign = Paint.Align.CENTER }
        val hPaintRight = Paint(hPaintLeft).apply { textAlign = Paint.Align.RIGHT }

        val hBaseline = headerTop + 37f
        canvas.drawText("#", colRankX, hBaseline, hPaintLeft)
        canvas.drawText("TEAM", colTeamX, hBaseline, hPaintLeft)
        canvas.drawText("BOOYAH", colBooyahX, hBaseline, hPaintCenter)
        canvas.drawText("KILL", colKillsX, hBaseline, hPaintCenter)
        canvas.drawText("PLACE", colPlaceX, hBaseline, hPaintCenter)
        canvas.drawText("TOTAL", colTotalX, hBaseline, hPaintRight)

        // Rows — dynamically scale height to fit many teams cleanly
        val rowsTop = headerTop + headerHeight + 12f
        val availableHeight = footerTop - rowsTop - 16f
        val displayCount = standings.size.coerceAtLeast(1)
        val rawRowStep = availableHeight / displayCount
        val rowStep = rawRowStep.coerceIn(36f, 74f)
        val rowGap = if (rowStep > 50f) 8f else 4f
        val rowHeight = rowStep - rowGap
        val textSize = when {
            rowHeight >= 56f -> 28f
            rowHeight >= 44f -> 24f
            else -> 20f
        }

        val maxRowsVisible = (availableHeight / rowStep).toInt().coerceAtLeast(1)
        val visibleRows = standings.take(maxRowsVisible)

        val rowBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cellText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellNumCenter = Paint(cellText).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            color = Color.parseColor("#E6DCE0")
        }
        val cellTotal = Paint(cellText).apply {
            textAlign = Paint.Align.RIGHT
            color = Color.parseColor("#FF8A80")
        }

        if (visibleRows.isEmpty()) {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#A89AA0")
                this.textSize = 30f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("No teams or match results yet.", WIDTH / 2f, rowsTop + 120f, emptyPaint)
        } else {
            visibleRows.forEachIndexed { idx, row ->
                val top = rowsTop + idx * rowStep
                val bottom = top + rowHeight
                rowBgPaint.color = when (idx) {
                    0 -> Color.parseColor("#3D161A")
                    1, 2 -> Color.parseColor("#2A1519")
                    else -> if (idx % 2 == 0) Color.parseColor("#1A1519") else Color.parseColor("#141013")
                }
                canvas.drawRoundRect(RectF(tableLeft, top, tableRight, bottom), 10f, 10f, rowBgPaint)

                val baseline = top + (rowHeight / 2f) - ((cellText.descent() + cellText.ascent()) / 2f)
                cellText.color = if (idx == 0) Color.parseColor("#FFD54F") else Color.WHITE
                canvas.drawText(row.rank.toString(), colRankX, baseline, cellText)

                cellText.color = Color.WHITE
                val safeTeam = TextUtils.ellipsize(
                    row.teamName,
                    cellText,
                    teamMaxWidth,
                    TextUtils.TruncateAt.END,
                ).toString()
                canvas.drawText(safeTeam, colTeamX, baseline, cellText)

                canvas.drawText(row.booyahs.toString(), colBooyahX, baseline, cellNumCenter)
                canvas.drawText(row.killPoints.toString(), colKillsX, baseline, cellNumCenter)
                canvas.drawText(row.placementPoints.toString(), colPlaceX, baseline, cellNumCenter)
                canvas.drawText(row.totalPoints.toString(), colTotalX, baseline, cellTotal)
            }
        }

        // Footer disclaimer
        val footerLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3B2428")
            strokeWidth = 2f
        }
        canvas.drawLine(tableLeft, footerTop, tableRight, footerTop, footerLine)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#A89AA0")
            this.textSize = 21f
            textAlign = Paint.Align.CENTER
        }
        val extraNote = if (standings.size > maxRowsVisible) "  •  Showing top $maxRowsVisible of ${standings.size}" else ""
        canvas.drawText(
            "Unofficial • Bari Esports • Not affiliated with Garena$extraNote",
            WIDTH / 2f,
            footerTop + 42f,
            footerPaint,
        )

        return bitmap
    }
}
