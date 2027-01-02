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
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Shows the model market: bundled entries from [ModelMarketCatalog] plus the downloadable
 * entries from the remote catalog document. The catalog is fetched from
 * [ModelMarketCatalog.DEFAULT_CATALOG_URL] (or a user configured mirror) through
 * [ModelMarketCatalogRefresher]; the newest successful fetch is cached by
 * [ModelMarketCatalogStore] and shown first (stale-while-revalidate). Cards are inflated
 * from item_market_model.xml into a plain LinearLayout so the page does not depend on a
 * RecyclerView. Lives inline as the settings screen's model-market tab and is also hosted
 * by [ModelMarketActivity] for the download notification entry point.
 */
class ModelMarketFragment : Fragment() {
    private lateinit var listContainer: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var errorGroup: LinearLayout
    private lateinit var errorDetail: TextView
    private lateinit var retryButton: Button
    private lateinit var refreshButton: Button
    private lateinit var urlInput: EditText
    private val cardViews = mutableMapOf<String, CardViews>()
    private val failures = mutableMapOf<String, String>()
    private lateinit var catalogStore: ModelMarketCatalogStore
    private lateinit var catalogRefresher: ModelMarketCatalogRefresher

    /** Downloadable entries from the remote catalog, empty until the first fetch succeeds. */
    private var catalogModels: List<MarketModel> = emptyList()

    /** Fetch time of the cache currently displayed; null means no usable cache exists. */
    private var cachedFetchedAtMs: Long? = null
    private var refreshJob: Job? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.fragment_model_market, container, false)
        listContainer = view.findViewById(R.id.market_list)
        statusView = view.findViewById(R.id.market_status)
        errorGroup = view.findViewById(R.id.market_error_group)
        errorDetail = view.findViewById(R.id.market_error_detail)
        retryButton = view.findViewById(R.id.market_retry)
        refreshButton = view.findViewById(R.id.market_refresh)
        urlInput = view.findViewById(R.id.market_catalog_url_input)
        catalogStore = ModelMarketCatalogStore(File(requireContext().filesDir, CATALOG_CACHE_DIR))
        catalogRefresher = ModelMarketCatalogRefresher(ModelMarketCatalogFetcher(), catalogStore)
        refreshButton.setOnClickListener { startCatalogRefresh() }
        retryButton.setOnClickListener { startCatalogRefresh() }
        view.findViewById<Button>(R.id.market_catalog_source_apply).setOnClickListener { applyCatalogUrlOverride() }
        view.findViewById<Button>(R.id.market_catalog_source_reset).setOnClickListener { resetCatalogUrl() }
        urlInput.setText(currentCatalogUrl())
        return view
    }

    override fun onResume() {
        super.onResume()
        // Re-render so installs, deletions and in-flight downloads show their current state.
        renderList()
        startCatalogRefresh()
    }

    /** Hosts call this when the page becomes visible again; no-op until the view exists. */
    fun refreshIfShown() {
        if (view != null) {
            renderList()
            startCatalogRefresh()
        }
    }

    private fun renderList() {
        listContainer.removeAllViews()
        cardViews.clear()
        // Bundled entries first: they ship inside the APK and answer the
        // "自带模型没有出现在市场里" feedback. Remote entries follow; before the first
        // successful fetch only bundled entries are shown.
        val models = ModelMarketCatalog.bundled + catalogModels
        models.forEach { addCard(it) }
    }

    /**
     * 先旧后新：先把当前地址绑定的缓存渲染出来，再在后台抓取远程目录。
     * 抓取进行中禁止重入；成功后替换列表并覆写缓存，失败时保留当前列表。
     */
    private fun startCatalogRefresh() {
        if (refreshJob?.isActive == true) return
        if (view == null) return
        val url = currentCatalogUrl()
        refreshJob = lifecycleScope.launch {
            val cached = withContext(Dispatchers.IO) { loadCachedCatalog(url) }
            if (!isActive || currentCatalogUrl() != url) return@launch
            if (cached != null) {
                catalogModels = cached.models
                cachedFetchedAtMs = cached.fetchedAtEpochMs
                renderList()
                hideError()
                showStatus(getString(R.string.market_catalog_status_cache, formatTimestamp(cached.fetchedAtEpochMs)))
            } else {
                cachedFetchedAtMs = null
                showStatus(getString(R.string.market_catalog_status_updating))
            }

            setRefreshInProgress(true)
            val result = withContext(Dispatchers.IO) { catalogRefresher.refresh(url, System.currentTimeMillis()) }
            setRefreshInProgress(false)
            if (!isActive || currentCatalogUrl() != url) return@launch
            when (result) {
                is ModelMarketCatalogRefresher.Result.Success -> {
                    catalogModels = filterByAppVersion(result.models)
                    renderList()
                    hideError()
                    showStatus(
                        getString(
                            R.string.market_catalog_status_updated,
                            result.catalogVersion,
                            result.updatedAt,
                        ),
                    )
                    Log.i(TAG, "CATALOG_UPDATED version=${result.catalogVersion} entries=${result.models.size}")
                    result.droppedEntryIds.forEach { Log.w(TAG, "CATALOG_ENTRY_DROPPED id=$it") }
                }
                is ModelMarketCatalogRefresher.Result.Rejected -> {
                    Log.w(TAG, "CATALOG_REJECTED reason=${result.reason}")
                    handleRefreshFailure(result.reason)
                }
                is ModelMarketCatalogRefresher.Result.Failed -> {
                    Log.w(TAG, "CATALOG_FETCH_FAILED reason=${result.reason}")
                    handleRefreshFailure(result.reason)
                }
            }
        }
    }

    private fun handleRefreshFailure(reason: String) {
        if (catalogModels.isEmpty() && cachedFetchedAtMs == null) {
            // 没有可用的缓存：错误状态加重试按钮；可下载区保持为空，不回退到任何写死列表。
            errorDetail.text = getString(R.string.market_catalog_error_no_catalog_detail, reason)
            errorGroup.visibility = View.VISIBLE
            showStatus(null)
        } else {
            hideError()
            showStatus(getString(R.string.market_catalog_status_failed, reason))
        }
    }

    private fun showStatus(text: String?) {
        statusView.text = text.orEmpty()
        statusView.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun hideError() {
        errorGroup.visibility = View.GONE
    }

    private fun setRefreshInProgress(inProgress: Boolean) {
        refreshButton.isEnabled = !inProgress
    }

    private fun currentCatalogUrl(): String =
        AppSettings(requireContext()).loadMarketCatalogUrl().ifBlank { ModelMarketCatalog.DEFAULT_CATALOG_URL }

    private fun loadCachedCatalog(url: String): CachedCatalog? {
        val cached = catalogStore.load(url) ?: return null
        val parsed = try {
            ModelMarketCatalogParser.parse(cached.document)
        } catch (_: Exception) {
            // 缓存内容不合法等同没有缓存；保留文件只影响状态展示。
            return null
        }
        return CachedCatalog(filterByAppVersion(parsed.models), cached.fetchedAtEpochMs)
    }

    /** 跳过要求更高应用版本的目录条目（minAppVersionCode）。 */
    private fun filterByAppVersion(models: List<MarketModel>): List<MarketModel> =
        models.filter { it.minAppVersionCode <= BuildConfig.VERSION_CODE }

    private fun applyCatalogUrlOverride() {
        val input = urlInput.text.toString().trim()
        if (input.isNotEmpty() && !input.startsWith("http://") && !input.startsWith("https://")) {
            Toast.makeText(requireContext(), R.string.market_catalog_source_invalid, Toast.LENGTH_LONG).show()
            return
        }
        AppSettings(requireContext()).saveMarketCatalogUrl(input)
        Toast.makeText(requireContext(), R.string.market_catalog_source_applied, Toast.LENGTH_SHORT).show()
        switchCatalogSource()
    }

    private fun resetCatalogUrl() {
        AppSettings(requireContext()).saveMarketCatalogUrl("")
        urlInput.setText(ModelMarketCatalog.DEFAULT_CATALOG_URL)
        switchCatalogSource()
    }

    private fun switchCatalogSource() {
        // 地址切换后旧列表与旧缓存都不再属于当前地址；清空后按新地址重走缓存→刷新。
        refreshJob?.cancel()
        catalogModels = emptyList()
        cachedFetchedAtMs = null
        renderList()
        startCatalogRefresh()
    }

    private fun formatTimestamp(epochMs: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
            .format(Date(epochMs))

    private data class CachedCatalog(val models: List<MarketModel>, val fetchedAtEpochMs: Long)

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
        (ModelMarketCatalog.bundled + catalogModels)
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
        const val CATALOG_CACHE_DIR = "model_market"
    }
}
