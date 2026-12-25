package org.fcitx.fcitx5.android.voice

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lists the local debug sessions recorded by [DebugRecorder] and lets the user
 * inspect, share, play back, or delete them. Everything stays on the device
 * unless the user explicitly shares an export.
 */
class DebugSessionsActivity : AppCompatActivity() {
    private lateinit var sessionList: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var clearAllButton: Button
    private lateinit var enableCard: View
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        // Process-wide default: a fresh process starts in MODE_NIGHT_UNSPECIFIED, so every activity sets it.
        AppCompatDelegate.setDefaultNightMode(AppSettings(this).loadUiTheme().appCompatMode)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_debug_sessions)
        configureEdgeToEdge(findViewById(R.id.debug_scroll))
        findViewById<View>(R.id.debug_back).setOnClickListener { finish() }
        sessionList = findViewById(R.id.debug_session_list)
        emptyView = findViewById(R.id.debug_empty)
        clearAllButton = findViewById(R.id.debug_clear_all)
        enableCard = findViewById(R.id.debug_enable_card)
        findViewById<Button>(R.id.debug_enable_button).setOnClickListener {
            val store = AppSettings(this)
            store.save(store.load().copy(debugModeEnabled = true))
            renderList()
        }
        clearAllButton.setOnClickListener { confirmClearAll() }
    }

    override fun onResume() {
        super.onResume()
        // Re-render so sessions recorded while this page was open show up.
        renderList()
    }

    private fun renderList() {
        val settings = AppSettings(this).load()
        enableCard.visibility = if (settings.debugModeEnabled) View.GONE else View.VISIBLE
        val sessions = DebugRecorder.listSessions(this)
        emptyView.visibility = if (sessions.isEmpty()) View.VISIBLE else View.GONE
        clearAllButton.visibility = if (sessions.isEmpty()) View.GONE else View.VISIBLE
        sessionList.removeAllViews()
        sessions.forEach { sessionList.addView(buildSessionRow(it)) }
    }

    private fun buildSessionRow(session: DebugRecordingSummary): View {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.settings_card_background)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
            isClickable = true
            isFocusable = true
        }

        val titleView = TextView(this).apply {
            text = "${dateFormat.format(Date(session.createdAtMs))} · " +
                getString(R.string.debug_logs_duration, formatSeconds(session.durationMs))
            setTextColor(getColor(R.color.voice_text_primary))
            setTextSize(15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val subtitleView = TextView(this).apply {
            text = listOf(session.modelId, session.languageCode, session.provider)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            setTextColor(getColor(R.color.voice_text_secondary))
            setTextSize(13f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        }
        val previewView = TextView(this).apply {
            val previewText = session.recognitionText
                .ifBlank { session.rawText }
                .ifBlank { getString(R.string.debug_logs_no_text) }
            text = if (previewText.length > 80) previewText.take(80) + "…" else previewText
            setTextColor(getColor(R.color.voice_text_secondary))
            setTextSize(13f)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        }

        row.addView(titleView)
        row.addView(subtitleView)
        row.addView(previewView)
        row.setOnClickListener { showSessionDialog(session) }
        return row
    }

    private fun showSessionDialog(session: DebugRecordingSummary) {
        val noText = getString(R.string.debug_logs_no_text)
        val message = buildString {
            appendLine(getString(R.string.debug_logs_raw))
            appendLine(session.rawText.ifBlank { noText })
            appendLine()
            appendLine(getString(R.string.debug_logs_final))
            append(session.recognitionText.ifBlank { noText })
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(dateFormat.format(Date(session.createdAtMs)))
            .setMessage(message)
            .setPositiveButton(R.string.debug_logs_share) { _, _ -> shareSession(session) }
            .setNegativeButton(R.string.debug_logs_delete) { _, _ -> deleteSession(session) }
        val wavFile = DebugRecorder.sessionDir(this, session.id)?.let { File(it, "audio.wav") }
        if (wavFile != null && wavFile.isFile) {
            builder.setNeutralButton(R.string.debug_logs_play_audio) { _, _ ->
                playAudio(wavFile, session.id)
            }
        }
        builder.show()
    }

    private fun shareSession(session: DebugRecordingSummary) {
        try {
            val zip = DebugRecorder.exportSessionZip(this, session.id)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", zip)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.debug_logs_share)))
        } catch (error: Throwable) {
            Log.w(TAG, "DEBUG_SHARE_FAILED", error)
            Toast.makeText(
                this,
                getString(R.string.debug_logs_share_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun playAudio(source: File, sessionId: String) {
        try {
            // FileProvider only exposes cacheDir/debug_exports, so stage a copy there first.
            val exportDir = File(cacheDir, "debug_exports").apply { mkdirs() }
            val staged = File(exportDir, "play-$sessionId.wav")
            source.copyTo(staged, overwrite = true)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", staged)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "audio/wav")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (error: Throwable) {
            Log.w(TAG, "DEBUG_AUDIO_PLAY_FAILED", error)
            Toast.makeText(
                this,
                getString(R.string.debug_logs_play_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun deleteSession(session: DebugRecordingSummary) {
        val deleted = DebugRecorder.deleteSession(this, session.id)
        if (deleted) {
            Toast.makeText(this, R.string.debug_logs_deleted, Toast.LENGTH_SHORT).show()
        }
        renderList()
    }

    private fun confirmClearAll() {
        AlertDialog.Builder(this)
            .setTitle(R.string.debug_logs_clear_all)
            .setMessage(R.string.debug_logs_clear_confirm)
            .setPositiveButton(R.string.debug_logs_clear_all) { _, _ ->
                DebugRecorder.clearAll(this)
                Toast.makeText(this, R.string.debug_logs_cleared, Toast.LENGTH_SHORT).show()
                renderList()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun formatSeconds(durationMs: Long): String =
        String.format(Locale.getDefault(), "%.1f", durationMs / 1000.0)

    private companion object {
        const val TAG = "FCITX5-SENSEVOICE"
    }
}