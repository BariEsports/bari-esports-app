package com.bariesports.register

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class MainActivity : AppCompatActivity() {

    private lateinit var scrollView: ScrollView
    private lateinit var tilTournament: TextInputLayout
    private lateinit var etTournament: TextInputEditText
    private lateinit var toggleMode: MaterialButtonToggleGroup
    private lateinit var tilTeamName: TextInputLayout
    private lateinit var etTeamName: TextInputEditText
    private lateinit var tvPlayersHeader: TextView
    private lateinit var btnAddSub: MaterialButton
    private lateinit var playersContainer: LinearLayout
    private lateinit var tvFormError: TextView
    private lateinit var btnPrepare: MaterialButton
    private lateinit var cardPreview: MaterialCardView
    private lateinit var tvMessagePreview: TextView
    private lateinit var tvSmsInfo: TextView
    private lateinit var btnCopyPreview: MaterialButton
    private lateinit var btnSendWhatsApp: MaterialButton
    private lateinit var btnSendSms: MaterialButton
    private lateinit var tvMissingPhoneWarning: TextView

    private var currentMode: TournamentMode = TournamentMode.SQUAD
    private var preparedMessage: String? = null
    private val playerRows = mutableListOf<PlayerRow>()

    private data class PlayerRow(
        val view: View,
        val tvLabel: TextView,
        val btnRemoveSub: MaterialButton,
        val tilIgn: TextInputLayout,
        val etIgn: TextInputEditText,
        val tilUid: TextInputLayout,
        val etUid: TextInputEditText,
        val isSubstitute: Boolean,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        scrollView = findViewById(R.id.scrollView)
        tilTournament = findViewById(R.id.tilTournament)
        etTournament = findViewById(R.id.etTournament)
        toggleMode = findViewById(R.id.toggleMode)
        tilTeamName = findViewById(R.id.tilTeamName)
        etTeamName = findViewById(R.id.etTeamName)
        tvPlayersHeader = findViewById(R.id.tvPlayersHeader)
        btnAddSub = findViewById(R.id.btnAddSub)
        playersContainer = findViewById(R.id.playersContainer)
        tvFormError = findViewById(R.id.tvFormError)
        btnPrepare = findViewById(R.id.btnPrepare)
        cardPreview = findViewById(R.id.cardPreview)
        tvMessagePreview = findViewById(R.id.tvMessagePreview)
        tvSmsInfo = findViewById(R.id.tvSmsInfo)
        btnCopyPreview = findViewById(R.id.btnCopyPreview)
        btnSendWhatsApp = findViewById(R.id.btnSendWhatsApp)
        btnSendSms = findViewById(R.id.btnSendSms)
        tvMissingPhoneWarning = findViewById(R.id.tvMissingPhoneWarning)

        val regPhone = RegistrationPayload.normalizePhone(BuildConfig.REG_PHONE)
        tvMissingPhoneWarning.visibility = if (regPhone.length < 10) View.VISIBLE else View.GONE

        etTournament.doAfterTextChanged {
            tilTournament.error = null
            invalidatePreview()
        }
        etTeamName.doAfterTextChanged {
            tilTeamName.error = null
            invalidatePreview()
        }

        toggleMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val nextMode = when (checkedId) {
                R.id.btnModeDuo -> TournamentMode.DUO
                R.id.btnModeSolo -> TournamentMode.SOLO
                else -> TournamentMode.SQUAD
            }
            if (nextMode != currentMode) {
                rebuildPlayerRows(nextMode)
            }
        }

        btnAddSub.setOnClickListener { addSubstituteRow() }
        btnPrepare.setOnClickListener { prepareRegistration() }
        btnCopyPreview.setOnClickListener {
            preparedMessage?.let { msg ->
                copyToClipboard(msg)
                Toast.makeText(this, "Message copied.", Toast.LENGTH_SHORT).show()
            }
        }
        btnSendWhatsApp.setOnClickListener { sendOnWhatsApp() }
        btnSendSms.setOnClickListener { sendBySms() }

        rebuildPlayerRows(TournamentMode.SQUAD)
    }

    private fun invalidatePreview() {
        if (preparedMessage != null) {
            preparedMessage = null
            cardPreview.visibility = View.GONE
        }
        tvFormError.visibility = View.GONE
    }

    private fun rebuildPlayerRows(mode: TournamentMode) {
        val oldValues = playerRows.map { it.etIgn.text?.toString().orEmpty() to it.etUid.text?.toString().orEmpty() }
        playersContainer.removeAllViews()
        playerRows.clear()
        currentMode = mode

        for (i in 0 until mode.requiredPlayers) {
            val row = createPlayerRow(isSubstitute = false)
            if (i < oldValues.size) {
                row.etIgn.setText(oldValues[i].first)
                row.etUid.setText(oldValues[i].second)
            }
            playerRows.add(row)
            playersContainer.addView(row.view)
        }
        refreshPlayerLabels()
        invalidatePreview()
    }

    private fun addSubstituteRow() {
        if (playerRows.size >= currentMode.maxPlayers) return
        val row = createPlayerRow(isSubstitute = true)
        playerRows.add(row)
        playersContainer.addView(row.view)
        refreshPlayerLabels()
        invalidatePreview()
    }

    private fun createPlayerRow(isSubstitute: Boolean): PlayerRow {
        val view = LayoutInflater.from(this).inflate(R.layout.item_player_input, playersContainer, false)
        val row = PlayerRow(
            view = view,
            tvLabel = view.findViewById(R.id.tvPlayerLabel),
            btnRemoveSub = view.findViewById(R.id.btnRemoveSub),
            tilIgn = view.findViewById(R.id.tilIgn),
            etIgn = view.findViewById(R.id.etIgn),
            tilUid = view.findViewById(R.id.tilUid),
            etUid = view.findViewById(R.id.etUid),
            isSubstitute = isSubstitute,
        )
        row.etIgn.doAfterTextChanged {
            row.tilIgn.error = null
            invalidatePreview()
        }
        row.etUid.doAfterTextChanged {
            row.tilUid.error = null
            invalidatePreview()
        }
        row.btnRemoveSub.visibility = if (isSubstitute) View.VISIBLE else View.GONE
        row.btnRemoveSub.setOnClickListener {
            playersContainer.removeView(row.view)
            playerRows.remove(row)
            refreshPlayerLabels()
            invalidatePreview()
        }
        return row
    }

    private fun refreshPlayerLabels() {
        var subCount = 0
        playerRows.forEachIndexed { index, row ->
            if (row.isSubstitute) {
                subCount++
                row.tvLabel.text = "Substitute $subCount"
            } else {
                row.tvLabel.text = if (index == 0) "Player 1 (IGL)" else "Player ${index + 1}"
            }
            row.etUid.imeOptions = if (index == playerRows.lastIndex) {
                EditorInfo.IME_ACTION_DONE
            } else {
                EditorInfo.IME_ACTION_NEXT
            }
        }
        tvPlayersHeader.text = "Players (${playerRows.size})"
        btnAddSub.visibility = if (playerRows.size < currentMode.maxPlayers) View.VISIBLE else View.GONE
    }

    private fun prepareRegistration() {
        hideKeyboard()
        tvFormError.visibility = View.GONE

        var valid = true
        val tournamentName = etTournament.text?.toString()?.trim().orEmpty()
        if (tournamentName.length < 2) {
            tilTournament.error = "Enter the tournament name."
            valid = false
        }

        val teamName = etTeamName.text?.toString()?.trim().orEmpty()
        if (teamName.length < 2) {
            tilTeamName.error = "Enter your team name."
            valid = false
        }

        val players = mutableListOf<PlayerEntry>()
        val seenUids = mutableSetOf<String>()
        var duplicateUid: String? = null

        for (row in playerRows) {
            val ign = row.etIgn.text?.toString()?.trim().orEmpty()
            val uid = row.etUid.text?.toString()?.trim().orEmpty()
            if (ign.isEmpty()) {
                row.tilIgn.error = "Enter in-game name."
                valid = false
            }
            if (uid.length < 5 || uid.length > 15 || !uid.all { it.isDigit() }) {
                row.tilUid.error = "UID must be 5 to 15 digits."
                valid = false
            } else if (!seenUids.add(uid)) {
                row.tilUid.error = "Duplicate UID."
                duplicateUid = uid
                valid = false
            }
            players.add(PlayerEntry(inGameName = ign, uid = uid, isSubstitute = row.isSubstitute))
        }

        if (!valid) {
            if (duplicateUid != null) {
                tvFormError.text = "Duplicate UID found: $duplicateUid. Each player needs a unique UID."
                tvFormError.visibility = View.VISIBLE
            }
            return
        }

        val payload = RegistrationPayload(
            tournamentName = tournamentName,
            mode = currentMode,
            teamName = teamName,
            players = players,
        )
        val message = payload.toMessage()
        val estimate = RegistrationPayload.estimateSms(message)

        preparedMessage = message
        tvMessagePreview.text = message
        val partLabel = if (estimate.segments == 1) "part" else "parts"
        val unicodeNote = if (estimate.isUnicode) " (special characters use more SMS parts)" else ""
        tvSmsInfo.text = "${estimate.chars} chars · ~${estimate.segments} SMS $partLabel$unicodeNote. " +
            "Your message may be split into several SMS and your carrier may charge."
        cardPreview.visibility = View.VISIBLE

        scrollView.post {
            scrollView.smoothScrollTo(0, cardPreview.bottom)
        }
    }

    private fun sendOnWhatsApp() {
        val message = preparedMessage ?: return
        val phone = RegistrationPayload.normalizePhone(BuildConfig.REG_PHONE)
        if (phone.length < 10) {
            showMissingPhoneDialog()
            return
        }

        val url = RegistrationPayload.buildWhatsAppUrl(phone, message)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        try {
            startActivity(intent)
        } catch (_: Exception) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Could not open WhatsApp")
                .setMessage(
                    "WhatsApp does not appear to be installed or could not be opened. " +
                        "You can send your registration by SMS or copy the message instead."
                )
                .setNegativeButton("Copy message") { _, _ ->
                    copyToClipboard(message)
                    Toast.makeText(this, "Message copied.", Toast.LENGTH_SHORT).show()
                }
                .setPositiveButton("Send by SMS") { _, _ -> sendBySms() }
                .show()
        }
    }

    private fun sendBySms() {
        val message = preparedMessage ?: return
        val phone = RegistrationPayload.normalizePhone(BuildConfig.REG_PHONE)
        if (phone.length < 10) {
            showMissingPhoneDialog()
            return
        }

        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$phone")
            putExtra("sms_body", message)
        }
        try {
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
            } else {
                showSmsFallbackDialog(phone, message)
            }
        } catch (_: Exception) {
            showSmsFallbackDialog(phone, message)
        }
    }

    private fun showSmsFallbackDialog(phoneDigits: String, message: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Could not open SMS app")
            .setMessage(
                "No messaging app could be opened on this phone.\n\n" +
                    "Copy the message and send it manually to:\n+$phoneDigits"
            )
            .setNegativeButton("Close", null)
            .setPositiveButton("Copy message") { _, _ ->
                copyToClipboard(message)
                Toast.makeText(this, "Message copied.", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showMissingPhoneDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Build configuration missing")
            .setMessage(
                "This build does not have the organizer phone number set. " +
                    "Rebuild with -PREG_PHONE=<country_code_and_number>."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Bari Esports Registration", text))
    }

    private fun hideKeyboard() {
        val view = currentFocus ?: return
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }
}
