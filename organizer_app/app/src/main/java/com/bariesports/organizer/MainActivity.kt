package com.bariesports.organizer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var repo: OrganizerRepository
    private lateinit var store: OrganizerStore

    private lateinit var spinnerTournament: Spinner
    private lateinit var btnNewTournament: MaterialButton
    private lateinit var btnEditPoints: MaterialButton
    private lateinit var contentContainer: LinearLayout
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var scrollView: android.widget.ScrollView
    private lateinit var toolbar: com.google.android.material.appbar.MaterialToolbar
    private lateinit var tournamentStrip: LinearLayout

    private var currentTab: Int = R.id.nav_teams
    private var selectedMatchId: String? = null
    private var suppressSpinnerCallback = false

    private val scanScreenshotsLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        val t = activeTournament() ?: return@registerForActivityResult
        val activeMatch = t.matches.firstOrNull { it.id == selectedMatchId } ?: t.matches.firstOrNull() ?: return@registerForActivityResult
        toast("Scanning ${uris.size} screenshot${if (uris.size == 1) "" else "s"} offline...")
        MlKitScanner.scanScreenshots(
            context = this,
            uris = uris,
            teams = t.teams,
            onComplete = { rows ->
                runOnUiThread {
                    if (rows.isEmpty()) {
                        MaterialAlertDialogBuilder(this)
                            .setTitle("No results found")
                            .setMessage("ML Kit could not read any placement rows from those screenshots. Try clearer, uncropped Free Fire match result screenshots, or enter results manually.")
                            .setPositiveButton("OK", null)
                            .show()
                    } else {
                        showScanReviewDialog(t, activeMatch, rows)
                    }
                }
            },
            onError = { msg ->
                runOnUiThread {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Scan failed")
                        .setMessage(msg)
                        .setPositiveButton("OK", null)
                        .show()
                }
            },
        )
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(store.toJsonString().toByteArray(Charsets.UTF_8))
            } ?: error("Could not open file for writing.")
        }.onSuccess {
            toast("Backup exported.")
        }.onFailure { err ->
            toast("Export failed: ${err.message}")
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val raw = contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: error("Could not read file.")
            OrganizerStore.fromJsonString(raw)
        }.onSuccess { imported ->
            MaterialAlertDialogBuilder(this)
                .setTitle("Import backup?")
                .setMessage(
                    "Replace current offline data with this backup?\n" +
                        "Tournaments: ${imported.tournaments.size}"
                )
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Import") { _, _ ->
                    store = imported
                    selectedMatchId = activeTournament()?.matches?.firstOrNull()?.id
                    saveAndRefresh()
                    toast("Backup imported.")
                }
                .show()
        }.onFailure { err ->
            MaterialAlertDialogBuilder(this)
                .setTitle("Invalid backup file")
                .setMessage(err.message ?: "Could not parse JSON backup.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        val rootLayout = findViewById<LinearLayout>(R.id.rootLayout)
        scrollView = findViewById(R.id.scrollView)
        toolbar = findViewById(R.id.toolbar)
        tournamentStrip = findViewById(R.id.tournamentStrip)
        bottomNav = findViewById(R.id.bottomNav)

        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))

            // Keep team names & inputs fully visible above the keyboard
            bottomNav.visibility = if (imeVisible) View.GONE else View.VISIBLE
            val compactHeader = imeVisible && currentTab == R.id.nav_results
            toolbar.visibility = if (compactHeader) View.GONE else View.VISIBLE
            tournamentStrip.visibility = if (compactHeader) View.GONE else View.VISIBLE
            insets
        }

        repo = OrganizerRepository(this)
        store = repo.load()
        selectedMatchId = activeTournament()?.matches?.firstOrNull()?.id

        spinnerTournament = findViewById(R.id.spinnerTournament)
        btnNewTournament = findViewById(R.id.btnNewTournament)
        btnEditPoints = findViewById(R.id.btnEditPoints)
        contentContainer = findViewById(R.id.contentContainer)
        bottomNav = findViewById(R.id.bottomNav)

        btnNewTournament.setOnClickListener { showNewTournamentDialog() }
        btnEditPoints.setOnClickListener { showEditPointsDialog() }

        spinnerTournament.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressSpinnerCallback) return
                val picked = store.tournaments.getOrNull(position) ?: return
                if (picked.id != store.activeTournamentId) {
                    store = store.copy(activeTournamentId = picked.id)
                    selectedMatchId = picked.matches.firstOrNull()?.id
                    repo.save(store)
                    renderCurrentTab()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        bottomNav.setOnItemSelectedListener { item ->
            currentTab = item.itemId
            renderCurrentTab()
            true
        }

        refreshTournamentSpinner()
        renderCurrentTab()
    }

    private fun activeTournament(): Tournament? {
        return store.tournaments.firstOrNull { it.id == store.activeTournamentId }
            ?: store.tournaments.firstOrNull()
    }

    private fun updateActiveTournament(transform: (Tournament) -> Tournament) {
        val active = activeTournament() ?: return
        val updated = transform(active)
        store = store.copy(
            tournaments = store.tournaments.map { if (it.id == updated.id) updated else it },
            activeTournamentId = updated.id,
        )
        saveAndRefresh()
    }

    private fun saveAndRefresh() {
        repo.save(store)
        refreshTournamentSpinner()
        renderCurrentTab()
    }

    private fun refreshTournamentSpinner() {
        suppressSpinnerCallback = true
        val names = store.tournaments.map { it.displayLabel }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, names).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spinnerTournament.adapter = adapter
        val idx = store.tournaments.indexOfFirst { it.id == store.activeTournamentId }.coerceAtLeast(0)
        spinnerTournament.setSelection(idx, false)
        suppressSpinnerCallback = false
    }

    private fun renderCurrentTab() {
        contentContainer.removeAllViews()
        val t = activeTournament()
        if (t == null) {
            contentContainer.addView(makeBody("Tap + New to create a tournament."))
            return
        }
        when (currentTab) {
            R.id.nav_teams -> renderTeamsTab(t)
            R.id.nav_matches -> renderMatchesTab(t)
            R.id.nav_results -> renderResultsTab(t)
            R.id.nav_standings -> renderStandingsTab(t)
        }
    }

    // -------------------------------------------------------------------------
    // TAB 1: TEAMS & PASTE REGISTRATION
    // -------------------------------------------------------------------------
    private fun renderTeamsTab(t: Tournament) {
        contentContainer.addView(makeHeading("Registered Teams (${t.teams.size})"))
        contentContainer.addView(
            makeButton("Paste Registration Message", primary = true) {
                showPasteRegistrationDialog(t)
            }
        )
        contentContainer.addView(spacer(14))

        if (t.teams.isEmpty()) {
            contentContainer.addView(
                makeMuted("No teams yet. Tap \"Paste Registration Message\" above to add your first team.")
            )
            return
        }

        val matchesById = t.matches.associateBy { it.id }
        t.teams.forEach { team ->
            val card = makeCard()
            val inner = cardLayout()
            inner.addView(makeSubHeading(team.teamName))

            inner.addView(makeMuted("${team.mode}  •  All matches"))
            inner.addView(spacer(6))
            inner.addView(makeBody(team.players.mapIndexed { i, p -> "${i + 1}. $p" }.joinToString("\n")))
            inner.addView(spacer(10))

            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(makeSmallButton("Edit") { showEditTeamDialog(t, team) })
            row.addView(hSpacer(8))
            row.addView(
                makeSmallButton("Copy Reply") {
                    val m = matchesById[team.assignedMatchId]
                    copyText("Bari Esports Reply", t.buildGroupLinkReply(team.teamName, m?.displayTitle))
                    toast("Reply with group link copied.")
                }
            )
            row.addView(hSpacer(8))
            row.addView(
                makeSmallButton("Delete", danger = true) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Delete ${team.teamName}?")
                        .setMessage("This also removes the team's match results.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            updateActiveTournament { cur ->
                                cur.copy(
                                    teams = cur.teams.filterNot { it.id == team.id },
                                    matches = cur.matches.map { m ->
                                        m.copy(results = m.results.filterNot { it.teamId == team.id })
                                    },
                                )
                            }
                        }
                        .show()
                }
            )
            inner.addView(row)
            card.addView(inner)
            contentContainer.addView(card)
        }
    }

    private fun showPasteRegistrationDialog(t: Tournament) {
        val input = EditText(this).apply {
            hint = "Paste the BARI ESPORTS REG message here..."
            minLines = 7
            gravity = Gravity.TOP or Gravity.START
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#9A8C91"))
            setPadding(24, 24, 24, 24)
            setBackgroundColor(Color.parseColor("#120E11"))
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Paste Registration")
            .setView(wrapPadding(input))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Parse & Review", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text?.toString().orEmpty()
                when (val result = RegistrationParser.parse(raw)) {
                    is ParseResult.Malformed -> {
                        MaterialAlertDialogBuilder(this)
                            .setTitle("Malformed message")
                            .setMessage(result.errors.joinToString("\n• ", prefix = "• "))
                            .setPositiveButton("OK", null)
                            .show()
                    }
                    is ParseResult.Success -> {
                        dialog.dismiss()
                        showConfirmParsedTeamDialog(t, result.data)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showConfirmParsedTeamDialog(t: Tournament, parsed: ParsedRegistration) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val summary = buildString {
            appendLine("Mode: ${parsed.mode}")
            appendLine("Team: ${parsed.teamName}")
            appendLine("Typed tournament: ${parsed.tournamentName}")
            appendLine()
            parsed.players.forEachIndexed { i, p -> appendLine("${i + 1}. $p") }
        }
        layout.addView(makeBody(summary.trimEnd()))

        // Let organizer pick which tournament this registration belongs to
        layout.addView(spacer(12))
        layout.addView(makeMuted("Add to tournament:"))
        val tourneySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                store.tournaments.map { it.displayLabel },
            )
            val matchIdx = store.tournaments.indexOfFirst {
                it.name.trim().equals(parsed.tournamentName.trim(), ignoreCase = true)
            }
            val defaultIdx = if (matchIdx >= 0) matchIdx else store.tournaments.indexOfFirst { it.id == t.id }.coerceAtLeast(0)
            setSelection(defaultIdx)
        }
        layout.addView(tourneySpinner)

        val warnView = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.warning_text))
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.warning_bg))
            setPadding(24, 20, 24, 20)
            textSize = 13f
            visibility = View.GONE
        }
        layout.addView(spacer(10))
        layout.addView(warnView)

        fun selectedTarget(): Tournament = store.tournaments.getOrNull(tourneySpinner.selectedItemPosition) ?: t

        fun refreshForTarget(dialog: androidx.appcompat.app.AlertDialog?) {
            val target = selectedTarget()
            val conflicts = RegistrationParser.checkConflicts(parsed, target.teams)
            if (conflicts.hasAny) {
                val warnings = buildString {
                    if (conflicts.duplicateTeamName) {
                        appendLine("• Team \"${parsed.teamName}\" is already in ${target.displayLabel}.")
                    }
                    if (conflicts.duplicatePlayersInsideTeam.isNotEmpty()) {
                        appendLine("• Duplicate players inside this team: ${conflicts.duplicatePlayersInsideTeam.joinToString(", ")}")
                    }
                    conflicts.playersAlreadyInTournament.forEach { (player, otherTeam) ->
                        appendLine("• Player \"$player\" is already in team \"$otherTeam\".")
                    }
                }
                warnView.text = warnings.trimEnd()
                warnView.visibility = View.VISIBLE
            } else {
                warnView.visibility = View.GONE
            }

            val blocked = conflicts.duplicateTeamName || conflicts.duplicatePlayersInsideTeam.isNotEmpty()
            dialog?.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.apply {
                isEnabled = !blocked
                text = when {
                    blocked -> "Duplicate"
                    conflicts.playersAlreadyInTournament.isNotEmpty() -> "Add Anyway"
                    else -> "Add Team"
                }
            }
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Confirm Team")
            .setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add Team") { _, _ ->
                val target = selectedTarget()
                val conflicts = RegistrationParser.checkConflicts(parsed, target.teams)
                if (conflicts.duplicateTeamName || conflicts.duplicatePlayersInsideTeam.isNotEmpty()) {
                    toast("Duplicate team or player name in this tournament.")
                    return@setPositiveButton
                }
                val newTeam = TeamRecord(
                    teamName = parsed.teamName,
                    mode = parsed.mode,
                    players = parsed.players,
                    assignedMatchId = null,
                )
                store = store.copy(
                    tournaments = store.tournaments.map {
                        if (it.id == target.id) it.copy(teams = it.teams + newTeam) else it
                    },
                    activeTournamentId = target.id,
                )
                saveAndRefresh()
                toast("Added ${newTeam.teamName} to ${target.displayLabel}")
            }
            .create()

        tourneySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                refreshForTarget(dialog)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        dialog.setOnShowListener { refreshForTarget(dialog) }
        dialog.show()
    }

    private fun showEditTeamDialog(t: Tournament, team: TeamRecord) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etTeam = EditText(this).apply {
            hint = "Team name"
            setText(team.teamName)
            setTextColor(Color.WHITE)
        }
        val etPlayers = EditText(this).apply {
            hint = "One player per line"
            minLines = 4
            setText(team.players.joinToString("\n"))
            setTextColor(Color.WHITE)
        }
        layout.addView(makeMuted("Team name"))
        layout.addView(etTeam)
        layout.addView(spacer(8))
        layout.addView(makeMuted("Players (one per line)"))
        layout.addView(etPlayers)

        MaterialAlertDialogBuilder(this)
            .setTitle("Edit Team")
            .setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val newName = etTeam.text?.toString()?.trim().orEmpty()
                val newPlayers = etPlayers.text?.toString()
                    ?.split("\n")
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty()
                if (newName.isEmpty() || newPlayers.isEmpty()) {
                    toast("Team name and at least one player are required.")
                    return@setPositiveButton
                }
                val dupName = t.teams.any {
                    it.id != team.id && RegistrationParser.normalizeKey(it.teamName) == RegistrationParser.normalizeKey(newName)
                }
                if (dupName) {
                    toast("Another team already has that name.")
                    return@setPositiveButton
                }
                updateActiveTournament { cur ->
                    cur.copy(
                        teams = cur.teams.map {
                            if (it.id == team.id) it.copy(teamName = newName, players = newPlayers, assignedMatchId = null)
                            else it
                        }
                    )
                }
                toast("Team updated.")
            }
            .show()
    }

    // -------------------------------------------------------------------------
    // TAB 2: MATCHES (GROUP LINK + ROOM ID/PASSWORD/TIME)
    // -------------------------------------------------------------------------
    private fun renderMatchesTab(t: Tournament) {
        val targetLabel = if (t.isSingleMatch) "Single Match" else "Matches (${t.matches.size})"
        contentContainer.addView(makeHeading(targetLabel))
        if (!t.isSingleMatch) {
            contentContainer.addView(
                makeButton("+ Add Match", primary = true) {
                    val nextNum = (t.matches.maxOfOrNull { it.matchNumber } ?: 0) + 1
                    val newMatch = MatchInfo(matchNumber = nextNum)
                    selectedMatchId = newMatch.id
                    updateActiveTournament { cur -> cur.copy(matches = cur.matches + newMatch) }
                }
            )
        } else {
            contentContainer.addView(makeMuted("This event is set to a single match."))
        }
        contentContainer.addView(spacer(14))

        // Single WhatsApp group link for the entire tournament
        val linkCard = makeCard()
        val linkInner = cardLayout()
        linkInner.addView(makeSubHeading("WhatsApp Group Link"))
        linkInner.addView(
            makeMuted(
                if (t.whatsappGroupLink.isBlank()) "No group link saved yet." else "Group link saved"
            )
        )
        linkInner.addView(spacer(8))
        val linkRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        linkRow.addView(makeSmallButton(if (t.whatsappGroupLink.isBlank()) "Add Link" else "Edit Link") { showEditGroupLinkDialog(t) })
        linkRow.addView(hSpacer(8))
        linkRow.addView(
            makeSmallButton("Copy Reply") {
                copyText("Bari Esports Group Link", t.buildGroupLinkReply())
                toast("Group link reply copied.")
            }
        )
        linkInner.addView(linkRow)
        linkCard.addView(linkInner)
        contentContainer.addView(linkCard)

        t.matches.sortedBy { it.matchNumber }.forEach { match ->
            val assignedTeams = t.teams.filter { it.assignedMatchId == match.id }
            val card = makeCard()
            val inner = cardLayout()

            val headerRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleView = makeSubHeading(match.displayTitle).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            headerRow.addView(titleView)
            if (t.matches.size > 1) {
                headerRow.addView(
                    MaterialButton(this, null, android.R.attr.borderlessButtonStyle).apply {
                        text = "Delete"
                        textSize = 12f
                        minWidth = 0
                        minimumWidth = 0
                        setPadding(12, 0, 0, 0)
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.error_text))
                        setOnClickListener { confirmDeleteMatch(t, match, assignedTeams.size) }
                    }
                )
            }
            inner.addView(headerRow)
            inner.addView(makeMuted("Teams: ${t.teams.size}"))
            if (match.roomId.isNotBlank() || match.scheduledTime.isNotBlank()) {
                inner.addView(makeMuted("Time: ${match.scheduledTime.ifBlank { "TBA" }}  •  Room: ${match.roomId.ifBlank { "TBA" }}"))
            }
            inner.addView(spacer(10))

            val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row1.addView(makeSmallButton("Edit Details") { showEditMatchDialog(t, match) })
            row1.addView(hSpacer(8))
            row1.addView(
                makeSmallButton("Copy Room Message") {
                    copyText("Bari Esports Room Details", match.buildRoomDetailsMessage(t.name))
                    toast("Room message copied.")
                }
            )
            inner.addView(row1)

            card.addView(inner)
            contentContainer.addView(card)
        }
    }

    private fun confirmDeleteMatch(t: Tournament, match: MatchInfo, assignedCount: Int) {
        val details = buildString {
            append("Delete ${match.displayTitle}?")
            if (assignedCount > 0) {
                append("\n\n$assignedCount assigned team${if (assignedCount == 1) "" else "s"} will be set to Unassigned.")
            }
            if (match.results.isNotEmpty()) {
                append("\nSaved results for this match will also be removed.")
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete match")
            .setMessage(details)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                val updated = t.removeMatch(match.id)
                if (selectedMatchId == match.id) {
                    selectedMatchId = updated.matches.firstOrNull()?.id
                }
                updateActiveTournament { it.removeMatch(match.id) }
                toast("Deleted ${match.displayTitle}.")
            }
            .show()
    }

    private fun showEditGroupLinkDialog(t: Tournament) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etLink = EditText(this).apply {
            hint = "https://chat.whatsapp.com/..."
            setText(t.whatsappGroupLink)
            setTextColor(Color.WHITE)
        }
        layout.addView(makeMuted("One WhatsApp group link for this whole event"))
        layout.addView(etLink)

        MaterialAlertDialogBuilder(this)
            .setTitle("WhatsApp Group Link")
            .setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                updateActiveTournament { cur ->
                    cur.copy(whatsappGroupLink = etLink.text?.toString()?.trim().orEmpty())
                }
                toast("Group link saved.")
            }
            .show()
    }

    private fun showEditMatchDialog(t: Tournament, match: MatchInfo) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etLabel = EditText(this).apply {
            hint = "Optional label (e.g. Bermuda / Group A)"
            setText(match.label)
            setTextColor(Color.WHITE)
        }
        val etTime = EditText(this).apply {
            hint = "Match time (e.g. 8:30 PM IST)"
            setText(match.scheduledTime)
            setTextColor(Color.WHITE)
        }
        val etRoomId = EditText(this).apply {
            hint = "Room ID"
            setText(match.roomId)
            setTextColor(Color.WHITE)
        }
        val etRoomPass = EditText(this).apply {
            hint = "Room password"
            setText(match.roomPassword)
            setTextColor(Color.WHITE)
        }

        layout.addView(makeMuted("Label"))
        layout.addView(etLabel)
        layout.addView(spacer(8))
        layout.addView(makeMuted("Scheduled time"))
        layout.addView(etTime)
        layout.addView(spacer(8))
        layout.addView(makeMuted("Room ID"))
        layout.addView(etRoomId)
        layout.addView(spacer(8))
        layout.addView(makeMuted("Password"))
        layout.addView(etRoomPass)

        MaterialAlertDialogBuilder(this)
            .setTitle("Edit ${match.displayTitle}")
            .setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                updateActiveTournament { cur ->
                    cur.copy(
                        matches = cur.matches.map {
                            if (it.id == match.id) {
                                it.copy(
                                    label = etLabel.text?.toString()?.trim().orEmpty(),
                                    scheduledTime = etTime.text?.toString()?.trim().orEmpty(),
                                    roomId = etRoomId.text?.toString()?.trim().orEmpty(),
                                    roomPassword = etRoomPass.text?.toString()?.trim().orEmpty(),
                                )
                            } else {
                                it
                            }
                        }
                    )
                }
                toast("Match saved.")
            }
            .show()
    }

    // -------------------------------------------------------------------------
    // TAB 3: MATCH RESULTS ENTRY
    // -------------------------------------------------------------------------
    private fun renderResultsTab(t: Tournament) {
        contentContainer.addView(makeHeading("Enter Match Results"))
        val sortedMatches = t.matches.sortedBy { it.matchNumber }
        val activeMatch = sortedMatches.firstOrNull { it.id == selectedMatchId } ?: sortedMatches.firstOrNull()
        if (activeMatch == null) {
            contentContainer.addView(makeMuted("No matches yet. Open the Matches tab and tap \"+ Add Match\"."))
            return
        }
        selectedMatchId = activeMatch.id

        val matchSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                sortedMatches.map { it.displayTitle },
            )
            setSelection(sortedMatches.indexOfFirst { it.id == activeMatch.id }.coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val m = sortedMatches.getOrNull(position) ?: return
                    if (m.id != selectedMatchId) {
                        selectedMatchId = m.id
                        renderCurrentTab()
                    }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        contentContainer.addView(matchSpinner)
        contentContainer.addView(spacer(10))

        contentContainer.addView(
            makeSmallButton("Scan Result Screenshots (Offline ML Kit)") {
                scanScreenshotsLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        )
        contentContainer.addView(spacer(10))

        val teamsForMatch = t.teams
        if (teamsForMatch.isEmpty()) {
            contentContainer.addView(makeMuted("No teams yet. Open the Teams tab and paste a registration message."))
            return
        }

        val existingByTeam = activeMatch.results.associateBy { it.teamId }
        val inputs = mutableListOf<Triple<TeamRecord, EditText, EditText>>()

        teamsForMatch.forEachIndexed { idx, team ->
            val existing = existingByTeam[team.id]
            val card = makeCard()
            val inner = cardLayout()
            inner.addView(makeSubHeading(team.teamName))

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val tilPlace = TextInputLayout(this).apply {
                hint = "Finishing position"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val etPlace = TextInputEditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                imeOptions = EditorInfo.IME_ACTION_NEXT
                setText(existing?.placement?.toString().orEmpty())
                setTextColor(Color.WHITE)
            }
            tilPlace.addView(etPlace)

            val tilKills = TextInputLayout(this).apply {
                hint = "Kills"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val etKills = TextInputEditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                imeOptions = if (idx == teamsForMatch.lastIndex) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
                setText(existing?.kills?.toString().orEmpty())
                setTextColor(Color.WHITE)
            }
            tilKills.addView(etKills)

            row.addView(tilPlace)
            row.addView(hSpacer(12))
            row.addView(tilKills)
            inner.addView(row)

            val focusListener = View.OnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    scrollView.post {
                        scrollView.smoothScrollTo(0, (card.top - 16).coerceAtLeast(0))
                    }
                }
            }
            etPlace.onFocusChangeListener = focusListener
            etKills.onFocusChangeListener = focusListener

            card.addView(inner)
            contentContainer.addView(card)
            inputs.add(Triple(team, etPlace, etKills))
        }

        contentContainer.addView(spacer(10))
        contentContainer.addView(
            makeButton("Save Match Results", primary = true) {
                val entries = mutableListOf<MatchResultEntry>()
                for ((team, etPlace, etKills) in inputs) {
                    val placeStr = etPlace.text?.toString()?.trim().orEmpty()
                    val killsStr = etKills.text?.toString()?.trim().orEmpty()
                    if (placeStr.isEmpty() && killsStr.isEmpty()) continue
                    val place = placeStr.toIntOrNull()
                    val kills = if (killsStr.isEmpty()) 0 else killsStr.toIntOrNull()
                    if (place == null || place < 1) {
                        toast("Enter a valid placement (1+) for ${team.teamName}.")
                        return@makeButton
                    }
                    if (kills == null || kills < 0) {
                        toast("Enter valid kills (0+) for ${team.teamName}.")
                        return@makeButton
                    }
                    entries.add(MatchResultEntry(teamId = team.id, placement = place, kills = kills))
                }
                val err = PointsCalculator.validateMatchResults(entries)
                if (err != null) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Fix results")
                        .setMessage(err)
                        .setPositiveButton("OK", null)
                        .show()
                    return@makeButton
                }
                updateActiveTournament { cur ->
                    cur.copy(
                        matches = cur.matches.map {
                            if (it.id == activeMatch.id) it.copy(results = entries) else it
                        }
                    )
                }
                toast("Results saved (${entries.size} teams).")
            }
        )
    }

    // -------------------------------------------------------------------------
    // OFFLINE ML KIT SCREENSHOT REVIEW (NEVER SAVES GUESSES AUTOMATICALLY)
    // -------------------------------------------------------------------------
    private fun showScanReviewDialog(
        t: Tournament,
        match: MatchInfo,
        scannedRows: List<ReviewedScanRow>,
    ) {
        val scroll = android.widget.ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 12)
        }
        scroll.addView(container)

        val matchedCount = scannedRows.count { it.confidence == MatchConfidence.MATCHED }
        val uncertainCount = scannedRows.count { it.confidence == MatchConfidence.UNCERTAIN }
        val unmatchedCount = scannedRows.count { it.confidence == MatchConfidence.UNMATCHED }
        container.addView(
            makeMuted(
                "Matched: $matchedCount  •  Uncertain: $uncertainCount  •  Unmatched: $unmatchedCount\n" +
                    "Check every row below before saving. Unmatched rows are skipped."
            )
        )
        container.addView(spacer(12))

        val teamLabels = listOf("— Skip / Unmatched —") + t.teams.map { it.teamName }
        data class ReviewRowHolder(
            val teamSpinner: Spinner,
            val etPlace: EditText,
            val etKills: EditText,
        )
        val holders = mutableListOf<ReviewRowHolder>()

        for (row in scannedRows) {
            val strokeHex = when (row.confidence) {
                MatchConfidence.MATCHED -> "#2E9D57"
                MatchConfidence.UNCERTAIN -> "#C98A00"
                MatchConfidence.UNMATCHED -> "#E53935"
            }
            val badgeLabel = when (row.confidence) {
                MatchConfidence.MATCHED -> "MATCHED"
                MatchConfidence.UNCERTAIN -> "CHECK"
                MatchConfidence.UNMATCHED -> "UNMATCHED"
            }

            val card = MaterialCardView(this).apply {
                setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.surface_dark))
                radius = 18f
                strokeWidth = 3
                strokeColor = Color.parseColor(strokeHex)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = 18 }
            }
            val inner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(24, 18, 24, 18)
            }

            val pct = (row.matchScore * 100).toInt().coerceIn(0, 100)
            val topLine = TextView(this).apply {
                text = if (row.confidence == MatchConfidence.UNMATCHED) {
                    "[$badgeLabel]  OCR: ${row.rawNameText}"
                } else {
                    "[$badgeLabel $pct%]  OCR: ${row.rawNameText}"
                }
                setTextColor(Color.parseColor(strokeHex))
                textSize = 12f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            inner.addView(topLine)
            if (row.note.isNotBlank()) {
                inner.addView(makeMuted(row.note))
            }

            val teamSpinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, teamLabels)
                val idx = t.teams.indexOfFirst { it.id == row.matchedTeamId }
                setSelection(if (idx >= 0) idx + 1 else 0)
            }
            inner.addView(teamSpinner)

            val numRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val tilPlace = TextInputLayout(this).apply {
                hint = "Finishing position"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val etPlace = TextInputEditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(row.placement.toString())
                setTextColor(Color.WHITE)
            }
            tilPlace.addView(etPlace)

            val tilKills = TextInputLayout(this).apply {
                hint = "Kills"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val etKills = TextInputEditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(row.kills.toString())
                setTextColor(Color.WHITE)
            }
            tilKills.addView(etKills)

            numRow.addView(tilPlace)
            numRow.addView(hSpacer(10))
            numRow.addView(tilKills)
            inner.addView(numRow)

            card.addView(inner)
            container.addView(card)
            holders.add(ReviewRowHolder(teamSpinner, etPlace, etKills))
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Review Scanned Results (${match.displayTitle})")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save Verified", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val entries = mutableListOf<MatchResultEntry>()
                val seenTeams = mutableSetOf<String>()
                for (h in holders) {
                    val sel = h.teamSpinner.selectedItemPosition
                    if (sel <= 0) continue // Skip unmatched rows
                    val team = t.teams.getOrNull(sel - 1) ?: continue
                    val place = h.etPlace.text?.toString()?.trim()?.toIntOrNull()
                    val kills = h.etKills.text?.toString()?.trim()?.toIntOrNull() ?: 0
                    if (place == null || place < 1) {
                        toast("Enter a valid finishing position (1+) for ${team.teamName}.")
                        return@setOnClickListener
                    }
                    if (!seenTeams.add(team.id)) {
                        toast("Team \"${team.teamName}\" is selected twice in the review list.")
                        return@setOnClickListener
                    }
                    entries.add(MatchResultEntry(teamId = team.id, placement = place, kills = kills))
                }
                if (entries.isEmpty()) {
                    toast("Select at least one team to save.")
                    return@setOnClickListener
                }
                val err = PointsCalculator.validateMatchResults(entries)
                if (err != null) {
                    toast(err)
                    return@setOnClickListener
                }
                updateActiveTournament { cur ->
                    cur.copy(
                        matches = cur.matches.map {
                            if (it.id == match.id) it.copy(results = entries) else it
                        }
                    )
                }
                dialog.dismiss()
                toast("Saved ${entries.size} verified results.")
            }
        }
        dialog.show()
    }

    // -------------------------------------------------------------------------
    // TAB 4: STANDINGS, PNG EXPORT & BACKUP
    // -------------------------------------------------------------------------
    private fun renderStandingsTab(t: Tournament) {
        val standings = PointsCalculator.calculateStandings(t)
        val matchesWithResults = t.matches.count { it.results.isNotEmpty() }
        val matchLabel = if (matchesWithResults == 0) {
            "NO RESULTS YET"
        } else {
            "$matchesWithResults MATCH${if (matchesWithResults == 1) "" else "ES"} PLAYED"
        }

        contentContainer.addView(makeHeading("Points Table"))
        contentContainer.addView(makeMuted("Tiebreakers: Booyahs → Placement Pts → Kills → Latest Match"))
        contentContainer.addView(spacer(10))

        contentContainer.addView(
            makeButton("Export 1080×1350 PNG & Share", primary = true) {
                exportAndSharePng(t.name, matchLabel, standings)
            }
        )
        contentContainer.addView(spacer(8))

        val backupRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        backupRow.addView(
            makeSmallButton("Export Backup JSON") {
                exportBackupLauncher.launch("bari-esports-backup.json")
            }
        )
        backupRow.addView(hSpacer(8))
        backupRow.addView(
            makeSmallButton("Import Backup JSON") {
                importBackupLauncher.launch(arrayOf("application/json", "*/*"))
            }
        )
        contentContainer.addView(backupRow)
        contentContainer.addView(spacer(14))

        if (standings.isEmpty()) {
            contentContainer.addView(makeMuted("No results yet. Add teams in Teams, then enter scores in Results."))
        } else {
            standings.forEach { row ->
                val card = makeCard()
                val inner = cardLayout()
                inner.addView(makeSubHeading("#${row.rank}  ${row.teamName}  —  ${row.totalPoints} pts"))
                inner.addView(
                    makeMuted(
                        "Booyahs: ${row.booyahs}  •  Kill Pts: ${row.killPoints}  •  Place Pts: ${row.placementPoints}"
                    )
                )
                card.addView(inner)
                contentContainer.addView(card)
            }
        }

        contentContainer.addView(spacer(16))
        contentContainer.addView(makeMuted(getString(R.string.unofficial_disclaimer)))
    }

    private fun exportAndSharePng(tournamentName: String, matchLabel: String, standings: List<StandingRow>) {
        runCatching {
            val bitmap = PointsTableRenderer.render(tournamentName, matchLabel, standings)
            val dir = File(cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "bari-esports-points-table.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bitmap.recycle()
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.onSuccess { shareIntent ->
            startActivity(Intent.createChooser(shareIntent, "Share Points Table"))
        }.onFailure { err ->
            toast("Could not export PNG: ${err.message}")
        }
    }

    // -------------------------------------------------------------------------
    // TOURNAMENT & POINTS DIALOGS
    // -------------------------------------------------------------------------
    private fun showNewTournamentDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val tilName = TextInputLayout(this).apply {
            hint = "Event name *"
        }
        val etName = TextInputEditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setTextColor(Color.WHITE)
        }
        tilName.addView(etName)

        layout.addView(tilName)
        layout.addView(spacer(10))
        layout.addView(makeMuted("Mode"))
        val modeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Squad", "Duo", "Solo"))
        }
        layout.addView(modeSpinner)
        layout.addView(spacer(12))

        layout.addView(makeMuted("Event type"))
        val typeToggle = com.google.android.material.button.MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val btnTournament = com.google.android.material.button.MaterialButton(
            this,
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle,
        ).apply {
            id = View.generateViewId()
            text = "Tournament"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnSingleMatch = com.google.android.material.button.MaterialButton(
            this,
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle,
        ).apply {
            id = View.generateViewId()
            text = "Single match"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        typeToggle.addView(btnTournament)
        typeToggle.addView(btnSingleMatch)
        typeToggle.check(btnTournament.id)
        layout.addView(typeToggle)

        val tilMatchCount = TextInputLayout(this).apply {
            hint = "Number of matches (2–20)"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = 20 }
        }
        val etMatchCount = TextInputEditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("3")
            setTextColor(Color.WHITE)
        }
        tilMatchCount.addView(etMatchCount)
        layout.addView(tilMatchCount)

        typeToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val isSingle = checkedId == btnSingleMatch.id
            tilMatchCount.visibility = if (isSingle) View.GONE else View.VISIBLE
            tilMatchCount.error = null
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("New Event")
            .setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = etName.text?.toString()?.trim().orEmpty()
                if (name.length < 2) {
                    tilName.error = "Please enter an event name."
                    return@setOnClickListener
                }
                val isSingle = typeToggle.checkedButtonId == btnSingleMatch.id
                val matchCount = if (isSingle) {
                    1
                } else {
                    val parsedCount = etMatchCount.text?.toString()?.trim()?.toIntOrNull()
                    if (parsedCount == null || parsedCount < 2 || parsedCount > 20) {
                        tilMatchCount.error = "Enter a number from 2 to 20."
                        return@setOnClickListener
                    }
                    parsedCount
                }
                val mode = modeSpinner.selectedItem.toString()
                val t = Tournament.createWithMatchCount(
                    name = name,
                    mode = mode,
                    isSingleMatch = isSingle,
                    matchCount = matchCount,
                )
                store = store.copy(
                    tournaments = store.tournaments + t,
                    activeTournamentId = t.id,
                )
                selectedMatchId = t.matches.firstOrNull()?.id
                saveAndRefresh()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showEditPointsDialog() {
        val t = activeTournament() ?: return
        val rules = t.pointsRules
        val defaultLine = (1..10).joinToString(",") { rules.pointsForPlacement(it).toString() }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etPlacement = EditText(this).apply {
            hint = "1st to 10th comma-separated"
            setText(defaultLine)
            setTextColor(Color.WHITE)
        }
        val etKill = EditText(this).apply {
            hint = "Points per kill"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(rules.pointsPerKill.toString())
            setTextColor(Color.WHITE)
        }
        layout.addView(makeMuted("Placement pts (1st to 10th, comma-separated; 11th+ = 0)"))
        layout.addView(etPlacement)
        layout.addView(spacer(8))
        layout.addView(makeMuted("Points per kill"))
        layout.addView(etKill)

        MaterialAlertDialogBuilder(this)
            .setTitle("Points rules")
            .setView(layout)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val nums = etPlacement.text?.toString()
                    ?.split(",")
                    ?.mapNotNull { it.trim().toIntOrNull() }
                    .orEmpty()
                val ppk = etKill.text?.toString()?.trim()?.toIntOrNull()
                if (nums.isEmpty() || ppk == null || ppk < 0) {
                    toast("Enter valid numbers.")
                    return@setPositiveButton
                }
                val newMap = nums.mapIndexed { idx, pts -> (idx + 1) to pts }.toMap()
                updateActiveTournament { cur ->
                    cur.copy(pointsRules = PointsRules(placementPoints = newMap, pointsPerKill = ppk))
                }
                toast("Points updated & totals recalculated.")
            }
            .show()
    }

    // -------------------------------------------------------------------------
    // UI HELPERS
    // -------------------------------------------------------------------------
    private fun makeHeading(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
        textSize = 21f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(0, 0, 0, 8)
    }

    private fun makeSubHeading(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
        textSize = 16f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun makeBody(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
        textSize = 14f
    }

    private fun makeMuted(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
        textSize = 13f
    }

    private fun makeCard() = MaterialCardView(this).apply {
        setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.surface_dark))
        radius = 24f
        strokeWidth = 2
        strokeColor = Color.parseColor("#352429")
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = 22 }
    }

    private fun cardLayout() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(30, 26, 30, 26)
    }

    private fun makeButton(label: String, primary: Boolean, onClick: () -> Unit) = MaterialButton(this).apply {
        text = label
        if (primary) {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.accent_red))
            setTextColor(Color.WHITE)
        }
        setOnClickListener { onClick() }
    }

    private fun makeSmallButton(label: String, danger: Boolean = false, onClick: () -> Unit) =
        MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label
            textSize = 12f
            if (danger) {
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.error_text))
            }
            setOnClickListener { onClick() }
        }

    private fun spacer(dp: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, (dp * resources.displayMetrics.density).toInt())
    }

    private fun hSpacer(dp: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams((dp * resources.displayMetrics.density).toInt(), 1)
    }

    private fun wrapPadding(view: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(40, 20, 40, 0)
        addView(view)
    }

    private fun copyText(label: String, text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
