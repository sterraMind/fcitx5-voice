package io.github.sterramind.voxstroke

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lists [ModelMarketCatalog.models] and installs them through [ModelDownloadManager].
 * Cards are inflated from item_market_model.xml into a plain LinearLayout so the page
 * does not depend on a RecyclerView. Lives inline as the settings screen's model-market
 * tab and is also hosted by [ModelMarketActivity] for the download notification entry point.
 */
class ModelMarketFragment : Fragment() {
    private lateinit var listContainer: LinearLayout
    private lateinit var emptyView: TextView
    private val cardViews = mutableMapOf<String, CardViews>()
    private val failures = mutableMapOf<String, String>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.fragment_model_market, container, false)
        listContainer = view.findViewById(R.id.market_list)
        emptyView = view.findViewById(R.id.market_empty)
        return view
    }

    override fun onResume() {
        super.onResume()
        // Re-render so installs, deletions and in-flight downloads show their current state.
        renderList()
    }

    /** Hosts call this when the page becomes visible again; no-op until the view exists. */
    fun refreshIfShown() {
        if (view != null) renderList()
    }

    private fun renderList() {
        listContainer.removeAllViews()
        cardViews.clear()
        // Bundled entries first: they ship inside the APK and answer the
        // "自带模型没有出现在市场里" feedback.
        val models = ModelMarketCatalog.bundled + ModelMarketCatalog.models
        emptyView.visibility = if (models.isEmpty()) View.VISIBLE else View.GONE
        models.forEach { addCard(it) }
    }

    private fun addCard(model: MarketModel) {
        val card = layoutInflater.inflate(R.layout.item_market_model, listContainer, false)
        val nameView = card.findViewById<TextView>(R.id.market_item_name)
        val metaView = card.findViewById<TextView>(R.id.market_item_meta)
        val descriptionView = card.findViewById<TextView>(R.id.market_item_description)
        val licenseView = card.findViewById<TextView>(R.id.market_item_license)
        val downloadView = card.findViewById<TextView>(R.id.market_item_download)
        val noteView = card.findViewById<TextView>(R.id.market_item_note)
        val actionsView = card.findViewById<LinearLayout>(R.id.market_item_actions)
        val progressGroup = card.findViewById<LinearLayout>(R.id.market_item_progress)
        val progressBar = card.findViewById<ProgressBar>(R.id.market_item_progress_bar)
        val progressText = card.findViewById<TextView>(R.id.market_item_progress_text)
        val actionButton = card.findViewById<Button>(R.id.market_item_action)
        val secondaryButton = card.findViewById<Button>(R.id.market_item_secondary)
        val currentModelId = AppSettings(requireContext()).load().modelId

        // Start every branch below from the layout's default visibility so a card
        // never inherits a GONE state left by another branch of the same render.
        downloadView.visibility = View.GONE
        noteView.visibility = View.GONE
        progressGroup.visibility = View.GONE
        actionsView.visibility = View.VISIBLE
        actionButton.visibility = View.VISIBLE
        actionButton.isEnabled = true
        secondaryButton.visibility = View.VISIBLE

        nameView.text = model.displayName
        val metaParts = mutableListOf(familyLabel(model.family))
        if (model.languages.isNotBlank()) metaParts.add(model.languages)
        if (model.sizeBytes > 0) metaParts.add(Formatter.formatFileSize(requireContext(), model.sizeBytes))
        metaParts.addAll(model.tags)
        metaView.text = metaParts.filter { it.isNotBlank() }.joinToString(" · ")

        val description =
            if (isChineseUi() && model.descriptionZh.isNotBlank()) model.descriptionZh else model.description
        if (description.isNotBlank()) {
            descriptionView.text = description
        } else {
            descriptionView.visibility = View.GONE
        }
        if (model.licenseUrl.isNotBlank()) {
            licenseView.text = getString(R.string.market_license, model.license)
            licenseView.setOnClickListener { openUrl(model.licenseUrl) }
        } else {
            licenseView.visibility = View.GONE
        }
        if (model.downloadUrl.isNotBlank()) {
            // Bundled models have no per-file download; show where the upstream package lives instead.
            downloadView.text =
                getString(R.string.market_download_url, Uri.parse(model.downloadUrl).host ?: model.downloadUrl)
            downloadView.visibility = View.VISIBLE
            downloadView.setOnClickListener { openUrl(model.downloadUrl) }
        } else {
            downloadView.visibility = View.GONE
        }

        when {
            isBundled(model) -> {
                failures.remove(model.id)
                if (ModelManager(requireContext()).isDisabled(model.id)) {
                    noteView.text = getString(R.string.market_bundled_uninstalled)
                    noteView.visibility = View.VISIBLE
                    noteView.setTextColor(ContextCompat.getColor(requireContext(), R.color.voice_text_secondary))
                    actionButton.text = getString(R.string.market_restore)
                    actionButton.setOnClickListener { restoreModel(model) }
                    // Already uninstalled; deleting it again makes no sense.
                    secondaryButton.visibility = View.GONE
                } else {
                    val isCurrent = currentModelId == model.id
                    noteView.text =
                        if (model.kind == ModelKind.PUNCTUATION) getString(R.string.market_bundled_punctuation) else getString(R.string.market_bundled)
                    noteView.visibility = View.VISIBLE
                    noteView.setTextColor(ContextCompat.getColor(requireContext(), R.color.settings_status_ok))
                    when {
                        // Bundled models live in the APK assets, so switching only
                        // changes the stored modelId; nothing is downloaded.
                        model.kind == ModelKind.ASR && isCurrent -> {
                            // The active model keeps a disabled state marker instead of a switch action.
                            actionButton.text = getString(R.string.active_model)
                            actionButton.isEnabled = false
                        }
                        model.kind == ModelKind.ASR -> {
                            actionButton.text = getString(R.string.market_use_model)
                            actionButton.setOnClickListener { switchToModel(model) }
                        }
                        // Punctuation models have no switch action; they follow the master switch.
                        else -> {
                            actionButton.visibility = View.GONE
                        }
                    }
                    // Same entry point as downloaded models: ModelManager.uninstall(id).
                    secondaryButton.text = getString(R.string.market_delete)
                    secondaryButton.setOnClickListener { confirmDelete(model) }
                }
            }
            model.family == null -> {
                noteView.text = getString(R.string.market_not_installable)
                noteView.visibility = View.VISIBLE
                actionsView.visibility = View.GONE
            }
            ModelDownloadManager.isInstalled(requireContext(), model.id) -> {
                failures.remove(model.id)
                noteView.text = getString(R.string.market_installed)
                noteView.visibility = View.VISIBLE
                noteView.setTextColor(ContextCompat.getColor(requireContext(), R.color.settings_status_ok))
                if (currentModelId == model.id) {
                    // The active model keeps a disabled state marker instead of a switch action.
                    actionButton.text = getString(R.string.active_model)
                    actionButton.isEnabled = false
                } else {
                    actionButton.text = getString(R.string.market_use_model)
                    actionButton.setOnClickListener { switchToModel(model) }
                }
                secondaryButton.text = getString(R.string.market_delete)
                secondaryButton.setOnClickListener { confirmDelete(model) }
            }
            ModelDownloadManager.isDownloading(model.id) -> {
                progressGroup.visibility = View.VISIBLE
                progressBar.isIndeterminate = false
                progressBar.progress = 0
                progressText.text = getString(R.string.market_downloading, 0)
                actionButton.text = getString(R.string.market_cancel)
                actionButton.setOnClickListener {
                    ModelDownloadManager.cancel(model.id)
                    Toast.makeText(
                        requireContext(),
                        R.string.market_cancelled,
                        Toast.LENGTH_SHORT,
                    ).show()
                    renderList()
                }
                secondaryButton.visibility = View.GONE
            }
            else -> {
                val failure = failures[model.id]
                if (failure != null) {
                    noteView.text = getString(R.string.market_download_failed, failure)
                    noteView.visibility = View.VISIBLE
                    actionButton.text = getString(R.string.retry)
                } else {
                    noteView.visibility = View.GONE
                    actionButton.text = getString(R.string.market_download_install)
                }
                actionButton.setOnClickListener { confirmDownload(model) }
                secondaryButton.visibility = View.GONE
            }
        }
        cardViews[model.id] = CardViews(progressGroup, progressBar, progressText)
        listContainer.addView(card)
    }

    private fun onDownloadProgress(progress: ModelDownloadProgress) {
        if (!isAdded) return
        val views = cardViews[progress.modelId] ?: return
        when (progress.status) {
            "downloading" -> {
                views.progressGroup.visibility = View.VISIBLE
                views.progressBar.isIndeterminate = false
                views.progressBar.progress = progress.progressPercent
                views.progressText.text =
                    getString(R.string.market_downloading, progress.progressPercent)
            }
            "verifying" -> {
                views.progressGroup.visibility = View.VISIBLE
                views.progressBar.isIndeterminate = true
                views.progressText.text = getString(R.string.market_verifying)
            }
            "completed" -> {
                failures.remove(progress.modelId)
                renderList()
                Toast.makeText(
                    requireContext(),
                    getString(R.string.market_install_success, displayNameOf(progress.modelId)),
                    Toast.LENGTH_LONG,
                ).show()
            }
            "failed" -> {
                failures[progress.modelId] = progress.errorMessage.orEmpty()
                renderList()
            }
        }
    }

    private fun confirmDownload(model: MarketModel) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.market_download_confirm_title)
            .setMessage(
                getString(
                    R.string.market_download_confirm_message,
                    model.sourceUrl,
                    Formatter.formatFileSize(requireContext(), model.sizeBytes),
                    model.license,
                )
            )
            .setPositiveButton(android.R.string.ok) { _, _ -> startDownload(model) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun startDownload(model: MarketModel) {
        val stat = android.os.StatFs(requireContext().filesDir.absolutePath)
        val freeBytes = stat.availableBytes
        val requiredBytes = ModelDownloadManager.requiredSpaceBytes(model)
        if (freeBytes < requiredBytes) {
            Toast.makeText(
                requireContext(),
                getString(
                    R.string.market_storage_insufficient,
                    Formatter.formatFileSize(requireContext(), requiredBytes),
                    Formatter.formatFileSize(requireContext(), freeBytes),
                ),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        failures.remove(model.id)
        try {
            ModelDownloadManager.download(model, requireContext()) { progress -> onDownloadProgress(progress) }
            renderList()
        } catch (error: Throwable) {
            Log.w(TAG, "MODEL_DOWNLOAD_START_FAILED", error)
            Toast.makeText(
                requireContext(),
                getString(R.string.market_download_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun switchToModel(model: MarketModel) {
        val store = AppSettings(requireContext())
        store.save(store.load().copy(modelId = model.id))
        Toast.makeText(
            requireContext(),
            getString(R.string.market_model_switched, model.displayName),
            Toast.LENGTH_SHORT,
        ).show()
        // Re-render right away: the switched card becomes the disabled active state and
        // the previously active card regains its switch button.
        renderList()
        (activity as? Host)?.onMarketActiveModelChanged(model.id)
    }

    private fun confirmDelete(model: MarketModel) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.market_delete_title)
            .setMessage(if (isBundled(model)) R.string.market_delete_bundled_message else R.string.market_delete_message)
            .setPositiveButton(R.string.market_delete) { _, _ -> deleteModel(model) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun deleteModel(model: MarketModel) {
        lifecycleScope.launch(Dispatchers.IO) {
            val manager = ModelManager(requireContext())
            val result = runCatching { manager.uninstall(model.id) }
            // Resolve the fallback on IO: it may restore the bundled default and verify
            // its assets. Only the active model needs a fallback.
            val fallbackId = if (result.isSuccess && AppSettings(requireContext()).load().modelId == model.id) {
                manager.fallbackAsrModelId()
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                result.onSuccess {
                    fallbackId?.let { newId ->
                        val store = AppSettings(requireContext())
                        store.save(store.load().copy(modelId = newId))
                    }
                    Toast.makeText(
                        requireContext(),
                        R.string.market_model_deleted,
                        Toast.LENGTH_SHORT,
                    ).show()
                    // Let the host re-read the stored model so its own controls follow.
                    fallbackId?.let { (activity as? Host)?.onMarketActiveModelChanged(it) }
                }.onFailure {
                    // Same policy as SettingsActivity uninstall: keep the failure in the log only.
                    Log.w(TAG, "MODEL_DELETE_FAILED", it)
                }
                renderList()
            }
        }
    }

    private fun restoreModel(model: MarketModel) {
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching { ModelManager(requireContext()).restore(model.id) }
            withContext(Dispatchers.Main) {
                result.onSuccess {
                    Toast.makeText(
                        requireContext(),
                        getString(R.string.market_model_restored, model.displayName),
                        Toast.LENGTH_SHORT,
                    ).show()
                }.onFailure { Log.w(TAG, "MODEL_RESTORE_FAILED", it) }
                renderList()
            }
        }
    }

    private fun openUrl(url: String) {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun displayNameOf(modelId: String): String =
        (ModelMarketCatalog.bundled + ModelMarketCatalog.models)
            .firstOrNull { it.id == modelId }?.displayName ?: modelId

    private fun isBundled(model: MarketModel): Boolean =
        model.files.isNotEmpty() && model.files.all { it.urls.isEmpty() }

    private fun isChineseUi(): Boolean {
        val locales = resources.configuration.locales
        return locales != null && !locales.isEmpty && locales[0]?.language == "zh"
    }

    private fun familyLabel(family: ModelFamily?): String = when (family) {
        ModelFamily.SENSE_VOICE -> "SenseVoice"
        ModelFamily.PARAFORMER -> "Paraformer"
        ModelFamily.WHISPER -> "Whisper"
        ModelFamily.FUNASR_NANO -> "FunASR Nano"
        ModelFamily.QWEN3_ASR -> "Qwen3-ASR"
        null -> ""
    }

    /**
     * Hosts that show the active model outside the market (the settings screen's model
     * spinner) implement this to re-read the stored model after a switch or delete.
     */
    interface Host {
        fun onMarketActiveModelChanged(modelId: String)
    }

    private class CardViews(
        val progressGroup: LinearLayout,
        val progressBar: ProgressBar,
        val progressText: TextView,
    )

    private companion object {
        const val TAG = "Voxstroke"
    }
}
