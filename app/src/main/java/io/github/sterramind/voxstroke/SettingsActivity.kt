package io.github.sterramind.voxstroke

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.bottomnavigation.BottomNavigationView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : AppCompatActivity(), ModelMarketFragment.Host {
    private val settingsStore by lazy { AppSettings(this) }
    private lateinit var uiLanguageSpinner: Spinner
    private lateinit var uiThemeSpinner: Spinner
    private lateinit var languageSpinner: Spinner
    private lateinit var modelSpinner: Spinner
    private lateinit var modelStatus: TextView
    private lateinit var itnSwitch: MaterialSwitch
    private lateinit var punctuationSwitch: MaterialSwitch
    private lateinit var autoCorrectionSwitch: MaterialSwitch
    private lateinit var vadSensitivitySpinner: Spinner
    private lateinit var endpointSilenceSpinner: Spinner
    private lateinit var punctuationModeSpinner: Spinner
    private lateinit var sentenceEndPeriodSwitch: MaterialSwitch
    private lateinit var asrProviderSpinner: Spinner
    private lateinit var audioSourceSpinner: Spinner
    private lateinit var echoCancellationSwitch: MaterialSwitch
    private lateinit var modelResidencySpinner: Spinner
    private lateinit var debugModeSwitch: MaterialSwitch
    private lateinit var debugSaveAudioSwitch: MaterialSwitch
    private lateinit var asrServerSwitch: MaterialSwitch
    private lateinit var asrServerBindMode: Spinner
    private lateinit var asrServerBindHost: EditText
    private lateinit var asrServerAddressList: LinearLayout
    private lateinit var remoteAsrSwitch: MaterialSwitch
    private lateinit var remoteAsrBaseUrl: EditText
    private lateinit var remoteAsrToken: EditText

    /** 为 true 时表示开关正在被代码同步，监听器不应据此启动或停止服务。 */
    private var syncingAsrServerSwitch = false

    /** 为 true 时表示远程开关正在被代码同步（警告弹窗取消后的回弹），监听器不应再弹警告。 */
    private var remoteAsrSyncingSwitch = false
    private lateinit var asrServerPort: EditText
    private lateinit var asrServerTokenValue: TextView
    private lateinit var asrServerListenValue: TextView
    private lateinit var asrServerNotificationStatus: TextView
    private lateinit var asrServerRequestNotification: Button
    private lateinit var imeStatus: TextView
    private lateinit var permissionStatus: TextView
    private lateinit var permissionAction: Button
    private lateinit var imeStatusIcon: ImageView
    private lateinit var permissionStatusIcon: ImageView
    private lateinit var generalScroll: View
    private lateinit var advancedScroll: View
    private lateinit var modelMarketContainer: View
    private lateinit var bottomNav: BottomNavigationView

    /** Currently visible page: 0 = general, 1 = advanced, 2 = model market; null before the first showTab. */
    private var shownTab: Int? = null
    private var installedModels: List<CatalogModel> = emptyList()
    private var correctionRules: List<CorrectionRule> = emptyList()
    // The punctuation-mode spinner offers SMART/AUTO/KEEP; OFF is derived from the master switch.
    private var lastPunctuationMode: PunctuationMode = PunctuationMode.SMART
    private val microphonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { renderPermissionState() }
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { renderAsrServerNotificationPermission() }
    private val exportSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(exportSettingsJson().toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, R.string.settings_exported, Toast.LENGTH_SHORT).show()
        } catch (error: Throwable) {
            Log.w(TAG, "SETTINGS_EXPORT_FAILED", error)
            Toast.makeText(
                this,
                getString(R.string.settings_import_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    private val importSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalArgumentException("Empty file")
            val exported = SettingsTransfer.parse(json)
            SettingsTransfer.apply(this, exported)
            showSettings(exported.asr)
            showLlmSettings(exported.llm)
            showRemoteAsrSettings(exported.remote)
            Toast.makeText(this, R.string.settings_imported, Toast.LENGTH_SHORT).show()
        } catch (error: Throwable) {
            Log.w(TAG, "SETTINGS_IMPORT_FAILED", error)
            Toast.makeText(
                this,
                getString(R.string.settings_import_failed, error.message ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    private val importModelLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val definition = ModelManager(this@SettingsActivity).importZip(uri)
                withContext(Dispatchers.Main) {
                    refreshModels(definition.id)
                    Toast.makeText(
                        this@SettingsActivity,
                        getString(R.string.model_import_success, definition.displayName),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            } catch (error: Throwable) {
                Log.w(TAG, "MODEL_IMPORT_FAILED", error)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@SettingsActivity,
                        getString(R.string.model_import_failed, error.message ?: error.javaClass.simpleName),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Process-wide default: a fresh process starts in MODE_NIGHT_UNSPECIFIED, so every activity sets it.
        AppCompatDelegate.setDefaultNightMode(settingsStore.loadUiTheme().appCompatMode)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        configureEdgeToEdge(
            findViewById(R.id.settings_root),
            findViewById(R.id.settings_bottom_nav),
        )
        bindViews()
        populateSpinners()
        bindTabs()
        showSettings(settingsStore.load())
        showLlmSettings(settingsStore.loadLlmSettings())
        bindAsrServerControls()
        bindRemoteAsrControls()
        refreshModels()
        findViewById<Button>(R.id.reset_defaults).setOnClickListener {
            showSettings(AsrSettings.DEFAULT)
            showLlmSettings(LlmSettings())
            showRemoteAsrSettings(RemoteAsrSettings())
            settingsStore.saveRemoteAsrSettings(RemoteAsrSettings())
            settingsStore.saveModelResidency(ModelResidency.RESIDENT)
            modelResidencySpinner.setSelection(ModelResidency.RESIDENT.ordinal)
            applyUiPreferences(UiLanguage.SYSTEM, UiTheme.SYSTEM)
        }
        findViewById<Button>(R.id.export_settings).setOnClickListener {
            exportSettingsLauncher.launch("voxstroke-settings.json")
        }
        findViewById<Button>(R.id.import_settings).setOnClickListener {
            importSettingsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        findViewById<Button>(R.id.import_model).setOnClickListener {
            importModelLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
        }
        findViewById<Button>(R.id.open_model_market).setOnClickListener {
            // Reuse the bottom bar's tab switch so the market page opens in place.
            bottomNav.selectedItemId = R.id.page_model_market
        }
        findViewById<Button>(R.id.edit_correction_rules).setOnClickListener { showCorrectionRulesDialog() }
        findViewById<Button>(R.id.open_debug_logs).setOnClickListener {
            startActivity(Intent(this, DebugSessionsActivity::class.java))
        }
        permissionAction.setOnClickListener { requestMicrophonePermission() }
        findViewById<Button>(R.id.open_ime_settings).setOnClickListener { openInputMethodSettings() }
        bindAboutAndLegal()
        findViewById<View>(R.id.settings_back).setOnClickListener { finish() }

        if (
            savedInstanceState == null &&
            intent.getBooleanExtra(EXTRA_REQUEST_MICROPHONE_PERMISSION, false) &&
            !hasPermission()
        ) {
            requestMicrophonePermission()
        }
    }

    override fun onResume() {
        super.onResume()
        renderImeState()
        renderPermissionState()
        renderAsrServerNotificationPermission()
        syncAsrServerSwitch()
        renderAsrServerListen()
        // 本机地址列表每次进入设置页都重新枚举，反映最新的网络环境。
        renderAsrServerAddressList()
        // Pick up models installed from the model market while this screen was paused.
        refreshModels()
    }

    override fun onPause() {
        settingsStore.save(readSettings())
        settingsStore.saveLlmSettings(readLlmSettings())
        // 远程开关的启用状态只在用户确认警告后写入设置；这里只补交地址与令牌的编辑结果。
        settingsStore.saveRemoteAsrSettings(readRemoteAsrSettings())
        // 开关上的开启状态可能已经过期（服务刚被通知栏的「停止服务」停掉），过期的开启状态不能写回设置。
        val asrServer = readAsrServerSettings()
        settingsStore.saveAsrServerSettings(
            if (asrServer.enabled && asrServerSwitchIsStale()) asrServer.copy(enabled = false) else asrServer,
        )
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 通知栏收起后窗口重新拿到焦点；这段时间里服务可能已经被通知栏的「停止服务」停掉。
        if (hasFocus) syncAsrServerSwitch()
    }

    private fun bindViews() {
        uiLanguageSpinner = findViewById(R.id.ui_language)
        uiThemeSpinner = findViewById(R.id.ui_theme)
        languageSpinner = findViewById(R.id.recognition_language)
        modelSpinner = findViewById(R.id.model_spinner)
        modelStatus = findViewById(R.id.model_status)
        itnSwitch = findViewById(R.id.use_itn)
        punctuationSwitch = findViewById(R.id.use_punctuation)
        autoCorrectionSwitch = findViewById(R.id.use_auto_correction)
        vadSensitivitySpinner = findViewById(R.id.vad_sensitivity)
        endpointSilenceSpinner = findViewById(R.id.endpoint_silence)
        punctuationModeSpinner = findViewById(R.id.punctuation_mode)
        sentenceEndPeriodSwitch = findViewById(R.id.sentence_end_period)
        asrProviderSpinner = findViewById(R.id.asr_provider)
        audioSourceSpinner = findViewById(R.id.audio_source)
        echoCancellationSwitch = findViewById(R.id.echo_cancellation)
        modelResidencySpinner = findViewById(R.id.model_residency)
        debugModeSwitch = findViewById(R.id.debug_mode)
        debugSaveAudioSwitch = findViewById(R.id.debug_save_audio)
        asrServerSwitch = findViewById(R.id.asr_server_enabled)
        asrServerPort = findViewById(R.id.asr_server_port)
        asrServerBindMode = findViewById(R.id.asr_server_bind_mode)
        asrServerBindHost = findViewById(R.id.asr_server_bind_host)
        asrServerAddressList = findViewById(R.id.asr_server_address_list)
        remoteAsrSwitch = findViewById(R.id.remote_asr_enabled)
        remoteAsrBaseUrl = findViewById(R.id.remote_asr_base_url)
        remoteAsrToken = findViewById(R.id.remote_asr_token)
        asrServerTokenValue = findViewById(R.id.asr_server_token_value)
        asrServerListenValue = findViewById(R.id.asr_server_listen_value)
        asrServerNotificationStatus = findViewById(R.id.asr_server_notification_status)
        asrServerRequestNotification = findViewById(R.id.asr_server_request_notification)
        imeStatus = findViewById(R.id.ime_status)
        permissionStatus = findViewById(R.id.permission_status)
        permissionAction = findViewById(R.id.grant_permission)
        imeStatusIcon = findViewById(R.id.ime_status_icon)
        permissionStatusIcon = findViewById(R.id.permission_status_icon)
        generalScroll = findViewById(R.id.settings_scroll)
        advancedScroll = findViewById(R.id.advanced_scroll)
        modelMarketContainer = findViewById(R.id.model_market_container)
    }

    /** Bottom bar with three pages: index 0 = general, 1 = advanced, 2 = model market. Only one is attached at a time. */
    private fun bindTabs() {
        bottomNav = findViewById(R.id.settings_bottom_nav)
        bottomNav.setOnItemSelectedListener { item ->
            showTab(
                when (item.itemId) {
                    R.id.page_advanced -> 1
                    R.id.page_model_market -> 2
                    else -> 0
                },
            )
            true
        }
        showTab(
            when (bottomNav.selectedItemId) {
                R.id.page_advanced -> 1
                R.id.page_model_market -> 2
                else -> 0
            },
        )
    }

    private fun showTab(position: Int) {
        // Re-read the model list when the user comes back to the general page: models
        // may have been switched, installed or deleted on the market tab meanwhile.
        val returnToGeneral = position == 0 && shownTab != null && shownTab != 0
        shownTab = position
        generalScroll.visibility = if (position == 0) View.VISIBLE else View.GONE
        advancedScroll.visibility = if (position == 1) View.VISIBLE else View.GONE
        // The market fragment is added once and only shown/hidden afterwards, so a
        // download in progress survives tab switches; the view keeps its state.
        modelMarketContainer.visibility = if (position == 2) View.VISIBLE else View.GONE
        if (returnToGeneral) refreshModels()
        if (position == 2) {
            // A freshly added fragment renders on its own onResume; an existing one
            // re-renders here so external changes (imports, installs) show up.
            ensureModelMarketFragment()?.refreshIfShown()
        }
    }

    /** The model market switched, installed or deleted the active model; follow the store. */
    override fun onMarketActiveModelChanged(modelId: String) {
        val index = installedModels.indexOfFirst { it.id == modelId }
        if (index >= 0) {
            modelSpinner.setSelection(index)
        } else {
            // The cached list is stale (e.g. the market deleted the active model); reload it.
            refreshModels(modelId)
        }
    }

    /** Adds [ModelMarketFragment] the first time its tab is shown; returns it when it already existed. */
    private fun ensureModelMarketFragment(): ModelMarketFragment? {
        val fragmentManager = supportFragmentManager
        fragmentManager.findFragmentById(R.id.model_market_container)?.let { return it as? ModelMarketFragment }
        fragmentManager.beginTransaction()
            .add(R.id.model_market_container, ModelMarketFragment())
            .commitNow()
        return null
    }

    private fun populateSpinners() {
        uiLanguageSpinner.setEntries(R.array.ui_language_labels)
        uiThemeSpinner.setEntries(R.array.ui_theme_labels)
        languageSpinner.setEntries(R.array.recognition_language_labels)
        vadSensitivitySpinner.setEntries(R.array.vad_sensitivity_labels)
        endpointSilenceSpinner.setEntries(R.array.endpoint_silence_labels)
        asrProviderSpinner.setLabels(
            listOf(
                getString(R.string.provider_cpu),
                getString(R.string.provider_qnn),
                getString(R.string.provider_nnapi),
            )
        )
        punctuationModeSpinner.setLabels(
            listOf(
                getString(R.string.punctuation_mode_smart),
                getString(R.string.punctuation_mode_auto),
                getString(R.string.punctuation_mode_keep),
            )
        )
        audioSourceSpinner.setLabels(
            listOf(
                getString(R.string.audio_source_voice_recognition),
                getString(R.string.audio_source_voice_communication),
            )
        )
        modelResidencySpinner.setLabels(
            listOf(
                getString(R.string.model_residency_resident),
                getString(R.string.model_residency_immediate),
                getString(R.string.model_residency_5m),
                getString(R.string.model_residency_30m),
            )
        )
        modelResidencySpinner.setSelection(ModelResidency.entries.indexOf(settingsStore.loadModelResidency()))
        modelResidencySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                // 驻留档位立即生效：写入偏好后由输入法服务的设置监听器感知并重排空闲排程。
                settingsStore.saveModelResidency(
                    ModelResidency.entries[position.coerceIn(ModelResidency.entries.indices)]
                )
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        punctuationModeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                lastPunctuationMode = PUNCTUATION_MODES.getOrElse(position) { PunctuationMode.SMART }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        punctuationSwitch.setOnCheckedChangeListener { _, checked ->
            // The mode picker is only meaningful while the master switch is on.
            punctuationModeSpinner.isEnabled = checked
            // Re-show the mode the user last picked when the master switch turns back on.
            if (checked) {
                punctuationModeSpinner.setSelection(
                    PUNCTUATION_MODES.indexOf(lastPunctuationMode).coerceAtLeast(0)
                )
            }
        }
        uiLanguageSpinner.setSelection(UiLanguage.entries.indexOf(currentUiLanguage(this)))
        uiThemeSpinner.setSelection(UiTheme.entries.indexOf(settingsStore.loadUiTheme()))
        uiLanguageSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyUiPreferences(
                    language = UiLanguage.entries[position.coerceIn(UiLanguage.entries.indices)],
                    theme = settingsStore.loadUiTheme(),
                )
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        uiThemeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyUiPreferences(
                    language = currentUiLanguage(this@SettingsActivity),
                    theme = UiTheme.entries[position.coerceIn(UiTheme.entries.indices)],
                )
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun Spinner.setEntries(arrayResource: Int) {
        adapter = ArrayAdapter.createFromResource(
            this@SettingsActivity,
            arrayResource,
            android.R.layout.simple_spinner_item,
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun Spinner.setLabels(labels: List<String>) {
        adapter = ArrayAdapter(
            this@SettingsActivity,
            android.R.layout.simple_spinner_item,
            labels,
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun showSettings(settings: AsrSettings) {
        languageSpinner.setSelection(RecognitionLanguage.entries.indexOf(settings.language))
        // The ITN switch is hidden: inverse text normalization follows the punctuation master switch.
        // The master switch is the single source for punctuation on/off; the mode picker is
        // greyed out (but still visible) while it is off.
        val punctuationEnabled = settings.usePunctuation
        itnSwitch.isChecked = punctuationEnabled
        punctuationSwitch.isChecked = punctuationEnabled
        punctuationModeSpinner.isEnabled = punctuationEnabled
        lastPunctuationMode = settings.punctuationMode.takeIf { it != PunctuationMode.OFF }
            ?: PunctuationMode.SMART
        punctuationModeSpinner.setSelection(
            PUNCTUATION_MODES.indexOf(lastPunctuationMode).coerceAtLeast(0)
        )
        asrProviderSpinner.setSelection(PROVIDER_CODES.indexOf(settings.provider).coerceAtLeast(0))
        audioSourceSpinner.setSelection(AUDIO_SOURCE_MODES.indexOf(settings.audioSource).coerceAtLeast(0))
        echoCancellationSwitch.isChecked = settings.echoCancellation
        sentenceEndPeriodSwitch.isChecked = settings.sentenceEndPeriod
        debugModeSwitch.isChecked = settings.debugModeEnabled
        debugSaveAudioSwitch.isChecked = settings.debugSaveAudio
        autoCorrectionSwitch.isChecked = settings.useAutoCorrection
        correctionRules = settings.correctionRules
        vadSensitivitySpinner.setSelection(VAD_THRESHOLDS.nearestIndex(settings.vadThreshold))
        endpointSilenceSpinner.setSelection(ENDPOINT_SILENCE_SECONDS.nearestIndex(settings.vadMinSilenceSeconds))
        val modelIndex = installedModels.indexOfFirst { it.id == settings.modelId }
        if (modelIndex >= 0) modelSpinner.setSelection(modelIndex)
    }

    private fun readSettings(): AsrSettings {
        val stored = settingsStore.load()
        val punctuationOn = punctuationSwitch.isChecked
        return AsrSettings(
            language = RecognitionLanguage.entries[languageSpinner.selectedItemPosition.coerceIn(RecognitionLanguage.entries.indices)],
            // Bound to the punctuation master switch; the standalone ITN switch is hidden.
            useInverseTextNormalization = punctuationOn,
            vadThreshold = VAD_THRESHOLDS[vadSensitivitySpinner.selectedItemPosition.coerceIn(VAD_THRESHOLDS.indices)],
            vadMinSilenceSeconds = ENDPOINT_SILENCE_SECONDS[
                endpointSilenceSpinner.selectedItemPosition.coerceIn(ENDPOINT_SILENCE_SECONDS.indices)
            ],
            modelId = installedModels.getOrNull(modelSpinner.selectedItemPosition)?.id
                ?: stored.modelId,
            usePunctuation = punctuationOn,
            useAutoCorrection = autoCorrectionSwitch.isChecked,
            correctionRules = correctionRules,
            // The stored mode never becomes "off": the master switch decides effective off.
            punctuationMode = lastPunctuationMode,
            sentenceEndPeriod = sentenceEndPeriodSwitch.isChecked,
            capitalization = stored.capitalization,
            provider = PROVIDER_CODES.getOrNull(asrProviderSpinner.selectedItemPosition) ?: "cpu",
            numThreads = stored.numThreads,
            audioSource = AUDIO_SOURCE_MODES.getOrElse(audioSourceSpinner.selectedItemPosition) {
                AudioSourceMode.VOICE_RECOGNITION
            },
            echoCancellation = echoCancellationSwitch.isChecked,
            debugModeEnabled = debugModeSwitch.isChecked,
            debugSaveAudio = debugSaveAudioSwitch.isChecked,
        )
    }

    private fun refreshModels(preferredId: String? = null) {
        modelStatus.setText(R.string.model_status_loading)
        lifecycleScope.launch(Dispatchers.IO) {
            val manager = ModelManager(this@SettingsActivity)
            val models = manager.installedAsrModels()
            val punctuationInstalled = runCatching { manager.punctuationModel() }.isSuccess
            withContext(Dispatchers.Main) {
                installedModels = models
                modelSpinner.isEnabled = models.isNotEmpty()
                modelSpinner.adapter = ArrayAdapter(
                    this@SettingsActivity,
                    android.R.layout.simple_spinner_item,
                    models.map { it.displayName },
                ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
                modelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        renderModelStatus(models.getOrNull(position), punctuationInstalled)
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                }
                val targetId = preferredId ?: settingsStore.load().modelId
                val targetIndex = models.indexOfFirst { it.id == targetId }
                if (targetIndex >= 0) modelSpinner.setSelection(targetIndex)
                renderModelStatus(models.getOrNull(modelSpinner.selectedItemPosition), punctuationInstalled)
            }
        }
    }

    private fun renderModelStatus(model: CatalogModel?, punctuationInstalled: Boolean) {
        if (model == null) {
            modelStatus.text = getString(R.string.model_status_error, getString(R.string.status_asr_unavailable))
            return
        }
        modelStatus.text = getString(
            R.string.model_status_ready,
            model.family?.name ?: "CUSTOM",
            model.languages.ifBlank { getString(R.string.status_asr_unavailable) },
            if (punctuationInstalled) getString(R.string.use_punctuation) else getString(R.string.status_asr_unavailable),
        )
    }

    /**
     * Row-based editor: each rule has a "before" field and an "after" field.
     * Rows live in their own container above the "add" button, so a newly added row
     * always lands directly above the button instead of after it.
     */
    private fun showCorrectionRulesDialog() {
        val context = this
        val dp = { value: Int -> (value * resources.displayMetrics.density).toInt() }
        val rows = ArrayList<Pair<EditText, EditText>>()
        val rowsContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        container.addView(rowsContainer)

        fun fieldInput(value: String, hintRes: Int): EditText = EditText(context).apply {
            setText(value)
            hint = context.getString(hintRes)
            isSingleLine = true
            setTextSize(15f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundResource(R.drawable.settings_field_background)
        }

        fun addRow(from: String = "", to: String = "") {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val fromInput = fieldInput(from, R.string.rule_from_hint).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val toInput = fieldInput(to, R.string.rule_to_hint).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val remove = ImageButton(context).apply {
                setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                background = null
                contentDescription = context.getString(R.string.delete_rule)
                setOnClickListener {
                    rows.removeAll { it.first === fromInput }
                    rowsContainer.removeView(row)
                    // Never leave the dialog without an editable row.
                    if (rows.isEmpty()) addRow()
                }
            }
            val gap = Space(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            row.addView(fromInput)
            row.addView(gap)
            row.addView(toInput)
            row.addView(remove)
            rowsContainer.addView(row)
            rows.add(fromInput to toInput)
        }
        correctionRules.forEach { addRow(it.from, it.to) }
        if (correctionRules.isEmpty()) addRow()

        val addButton = Button(context).apply {
            text = context.getString(R.string.add_rule)
            setOnClickListener { addRow() }
        }
        container.addView(addButton)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.correction_rules_title)
            .setMessage(R.string.correction_rules_hint)
            .setView(ScrollView(context).apply { addView(container) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                correctionRules = rows.mapNotNull { (fromInput, toInput) ->
                    val from = fromInput.text.toString().trim()
                    val to = toInput.text.toString().trim()
                    if (from.isEmpty()) null else CorrectionRule(from, to)
                }
                settingsStore.save(readSettings())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        // Keep the focused field visible while the soft keyboard covers the dialog.
        @Suppress("DEPRECATION") // SOFT_INPUT_ADJUST_RESIZE has no WindowInsets-based replacement yet.
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
    }

    private fun showLlmSettings(settings: LlmSettings) {
        findViewById<MaterialSwitch>(R.id.llm_enabled).isChecked = settings.enabled
        findViewById<EditText>(R.id.llm_base_url).setText(settings.baseUrl)
        findViewById<EditText>(R.id.llm_api_key).setText(settings.apiKey)
        findViewById<EditText>(R.id.llm_model).setText(settings.model)
    }

    private fun readLlmSettings(): LlmSettings = LlmSettings(
        enabled = findViewById<MaterialSwitch>(R.id.llm_enabled).isChecked,
        baseUrl = findViewById<EditText>(R.id.llm_base_url).text.toString().trim(),
        apiKey = findViewById<EditText>(R.id.llm_api_key).text.toString().trim(),
        model = findViewById<EditText>(R.id.llm_model).text.toString().trim(),
    )

    // ===== 远程语音服务（openspec remote-asr-service）=====

    /** 恢复已保存的远程服务设置并挂开关监听；开关的启用状态以设置存储为准。 */
    private fun bindRemoteAsrControls() {
        showRemoteAsrSettings(settingsStore.loadRemoteAsrSettings())
        remoteAsrSwitch.setOnCheckedChangeListener { _, checked ->
            if (remoteAsrSyncingSwitch) return@setOnCheckedChangeListener
            if (checked) {
                showRemoteAsrWarningDialog()
            } else {
                // 关闭开关不需要警告，直接落盘。
                settingsStore.saveRemoteAsrSettings(settingsStore.loadRemoteAsrSettings().copy(enabled = false))
            }
        }
    }

    /** 云端传输警告：点「确认」才启用；点「取消」或关闭弹窗都保持关闭并回弹开关。 */
    private fun showRemoteAsrWarningDialog() {
        val revertSwitch = {
            remoteAsrSyncingSwitch = true
            try {
                remoteAsrSwitch.isChecked = false
            } finally {
                remoteAsrSyncingSwitch = false
            }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.remote_asr_warning_title)
            .setMessage(R.string.remote_asr_warning_message)
            .setPositiveButton(R.string.remote_asr_warning_confirm) { _, _ ->
                settingsStore.saveRemoteAsrSettings(settingsStore.loadRemoteAsrSettings().copy(enabled = true))
            }
            .setNegativeButton(R.string.remote_asr_warning_cancel) { _, _ -> revertSwitch() }
            .setOnCancelListener { revertSwitch() }
            .show()
    }

    private fun showRemoteAsrSettings(settings: RemoteAsrSettings) {
        remoteAsrSyncingSwitch = true
        try {
            remoteAsrSwitch.isChecked = settings.enabled
        } finally {
            remoteAsrSyncingSwitch = false
        }
        remoteAsrBaseUrl.setText(settings.baseUrl)
        remoteAsrToken.setText(settings.token)
    }

    /** 启用状态以设置存储为准（警告确认后才写入），地址与令牌取当前编辑框内容。 */
    private fun readRemoteAsrSettings(): RemoteAsrSettings = RemoteAsrSettings(
        enabled = settingsStore.loadRemoteAsrSettings().enabled,
        baseUrl = remoteAsrBaseUrl.text.toString().trim(),
        token = remoteAsrToken.text.toString().trim(),
    )

    // ===== 本地 ASR 服务（openspec phone-asr-http-server）=====

    /** 监听地址与 token 在界面上是只读展示值，开关与端口可编辑。 */
    private fun bindAsrServerControls() {
        val settings = settingsStore.loadAsrServerSettings()
        asrServerSwitch.isChecked = settings.enabled
        asrServerPort.setText(settings.port.toString())
        asrServerBindMode.setLabels(
            listOf(
                getString(R.string.asr_server_bind_mode_auto),
                getString(R.string.asr_server_bind_mode_all),
                getString(R.string.asr_server_bind_mode_custom),
            ),
        )
        asrServerBindMode.setSelection(ASR_BIND_MODES.indexOf(settings.bindMode).coerceAtLeast(0))
        asrServerBindHost.setText(settings.bindHost)
        updateAsrServerBindHostVisibility()
        showAsrServerToken(settingsStore.loadOrCreateAsrServerToken())
        renderAsrServerListen()
        renderAsrServerNotificationPermission()

        // 先从已保存的设置恢复选项，再挂监听器，避免初始化过程触发保存与重启。
        asrServerBindMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyAsrServerBindMode(ASR_BIND_MODES.getOrElse(position) { AsrServerBindMode.AUTO })
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        // 地址输入过程中只刷新提示；真正落盘与重启放在编辑完成或失焦时，与端口输入一致。
        asrServerBindHost.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = renderAsrServerListen()
        })
        asrServerBindHost.setOnEditorActionListener { _, _, _ ->
            applyAsrServerHostChange()
            true
        }
        asrServerBindHost.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) applyAsrServerHostChange()
        }
        renderAsrServerAddressList()

        // 端口输入过程中只刷新地址提示；真正落盘与重启放在编辑完成或失焦时，
        // 避免每敲一个字符就重启一次服务。
        asrServerPort.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = renderAsrServerListen()
        })
        asrServerPort.setOnEditorActionListener { _, _, _ ->
            applyAsrServerPortChange()
            true
        }
        asrServerPort.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) applyAsrServerPortChange()
        }
        findViewById<Button>(R.id.asr_server_token_copy).setOnClickListener { copyAsrServerToken() }
        findViewById<Button>(R.id.asr_server_token_regenerate).setOnClickListener {
            showAsrServerToken(settingsStore.regenerateAsrServerToken())
            Toast.makeText(this, R.string.asr_server_token_regenerated, Toast.LENGTH_LONG).show()
            if (AsrServerService.isRunning) AsrServerService.restart(this)
        }
        findViewById<Button>(R.id.asr_server_request_notification).setOnClickListener {
            requestNotificationPermission()
        }
        findViewById<Button>(R.id.asr_server_battery_settings).setOnClickListener {
            openBatterySettings()
        }
        asrServerSwitch.setOnCheckedChangeListener { _, checked ->
            if (syncingAsrServerSwitch) return@setOnCheckedChangeListener
            settingsStore.saveAsrServerSettings(
                settingsStore.loadAsrServerSettings().copy(enabled = checked),
            )
            applyAsrServerState(checked, showToast = true)
        }
    }

    /**
     * 让开关与真实状态一致，不触发启停：
     * 通知栏的「停止服务」会把设置写成关闭，服务随进程结束后设置里也可能留着过期的「已启用」。
     */
    private fun syncAsrServerSwitch() {
        if (!AsrServerService.isRunning) {
            val current = settingsStore.loadAsrServerSettings()
            if (current.enabled) settingsStore.saveAsrServerSettings(current.copy(enabled = false))
        }
        val enabled = settingsStore.loadAsrServerSettings().enabled
        if (asrServerSwitch.isChecked == enabled) return
        syncingAsrServerSwitch = true
        try {
            asrServerSwitch.isChecked = enabled
        } finally {
            syncingAsrServerSwitch = false
        }
    }

    /** 开关显示开启，但服务已经不在运行，或者设置里的启用状态已经被写成关闭：这个开启状态是过期的。 */
    private fun asrServerSwitchIsStale(): Boolean =
        !AsrServerService.isRunning || !settingsStore.loadAsrServerSettings().enabled

    private fun showAsrServerToken(token: String) {
        asrServerTokenValue.text = token
    }

    private fun renderAsrServerListen() {
        val port = asrServerPort.text.toString().toIntOrNull()
            ?: settingsStore.loadAsrServerSettings().port
        val stored = settingsStore.loadAsrServerSettings()
        val mode = ASR_BIND_MODES.getOrElse(asrServerBindMode.selectedItemPosition) { stored.bindMode }
        val host = if (mode == AsrServerBindMode.CUSTOM) {
            asrServerBindHost.text.toString().trim()
        } else {
            stored.bindHost
        }
        when (val bind = AsrServerBind.resolve(stored.copy(bindMode = mode, bindHost = host), AsrServerBind.localInterfaces())) {
            is AsrServerBindResult.Bound -> {
                asrServerListenValue.text = getString(R.string.asr_server_listen_hint, bind.displayHost, port)
                asrServerListenValue.setTextColor(getColor(R.color.voice_text_secondary))
            }
            is AsrServerBindResult.Invalid -> {
                asrServerListenValue.setText(bind.reason.textRes())
                asrServerListenValue.setTextColor(getColor(R.color.settings_status_warn))
            }
        }
    }

    private fun AsrServerBindError.textRes(): Int = when (this) {
        AsrServerBindError.EMPTY_HOST -> R.string.asr_server_bind_error_empty
        AsrServerBindError.INVALID_FORMAT -> R.string.asr_server_bind_error_invalid
        AsrServerBindError.NOT_ON_INTERFACE -> R.string.asr_server_bind_error_not_local
    }

    /** 切换监听地址模式：保存设置并刷新提示；服务在跑且新设置能解析出地址时才重启。 */
    private fun applyAsrServerBindMode(mode: AsrServerBindMode) {
        updateAsrServerBindHostVisibility()
        val current = settingsStore.loadAsrServerSettings()
        val host = if (mode == AsrServerBindMode.CUSTOM) {
            asrServerBindHost.text.toString().trim()
        } else {
            current.bindHost
        }
        if (current.bindMode == mode && current.bindHost == host) return
        settingsStore.saveAsrServerSettings(current.copy(bindMode = mode, bindHost = host))
        renderAsrServerListen()
        restartAsrServerIfRunning()
    }

    /** 地址编辑完成：非法 IPv4 提示并回退到已保存的值；合法且变化时保存，服务在跑就重启。 */
    private fun applyAsrServerHostChange() {
        val current = settingsStore.loadAsrServerSettings()
        if (current.bindMode != AsrServerBindMode.CUSTOM) return
        val typed = asrServerBindHost.text.toString().trim()
        if (typed.isNotEmpty() && !AsrServerBind.isValidIpv4(typed)) {
            Toast.makeText(this, R.string.asr_server_bind_host_invalid, Toast.LENGTH_LONG).show()
            if (typed != current.bindHost) asrServerBindHost.setText(current.bindHost)
            return
        }
        if (typed == current.bindHost) return
        settingsStore.saveAsrServerSettings(current.copy(bindHost = typed))
        renderAsrServerListen()
        restartAsrServerIfRunning()
    }

    /** 监听设置变化且解析通过时重启服务；解析失败保留旧绑定，原因由设置页显示。 */
    private fun restartAsrServerIfRunning() {
        if (!AsrServerService.isRunning) return
        val resolved = AsrServerBind.resolve(
            settingsStore.loadAsrServerSettings(),
            AsrServerBind.localInterfaces(),
        )
        if (resolved !is AsrServerBindResult.Bound) return
        AsrServerService.restart(this)
        Toast.makeText(this, R.string.asr_server_restarting, Toast.LENGTH_SHORT).show()
    }

    private fun updateAsrServerBindHostVisibility() {
        val mode = ASR_BIND_MODES.getOrElse(asrServerBindMode.selectedItemPosition) { AsrServerBindMode.AUTO }
        asrServerBindHost.visibility = if (mode == AsrServerBindMode.CUSTOM) View.VISIBLE else View.GONE
    }

    /** 列出本机接口的 IPv4 地址；点一下填进地址输入框。每次进入设置页都会重新生成。 */
    private fun renderAsrServerAddressList() {
        asrServerAddressList.removeAllViews()
        val interfaces = AsrServerBind.localInterfaces()
        if (interfaces.isEmpty()) {
            asrServerAddressList.addView(newAddressRow(null, getString(R.string.asr_server_local_addresses_empty)))
            return
        }
        val background = android.util.TypedValue().also {
            theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        }.resourceId
        interfaces.forEach { nic ->
            nic.addresses.forEach { address ->
                asrServerAddressList.addView(newAddressRow(address, "${nic.name}  $address", background))
            }
        }
    }

    /** 「本机地址」列表的一行；address 为 null 时是「未检测到」提示，不可点击。 */
    private fun newAddressRow(address: String?, text: String, background: Int = 0): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(getColor(R.color.voice_text_primary))
            setPadding(0, dp(6), 0, dp(6))
            if (address != null) {
                isClickable = true
                if (background != 0) setBackgroundResource(background)
                setOnClickListener {
                    asrServerBindHost.setText(address)
                    val customIndex = ASR_BIND_MODES.indexOf(AsrServerBindMode.CUSTOM)
                    if (asrServerBindMode.selectedItemPosition != customIndex) {
                        // 先填输入框再切模式，保存「指定地址」时地址已经就位。
                        asrServerBindMode.setSelection(customIndex)
                    } else {
                        applyAsrServerHostChange()
                    }
                }
            }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun renderAsrServerNotificationPermission() {
        val granted = hasNotificationPermission()
        asrServerNotificationStatus.setText(
            if (granted) R.string.asr_server_notification_permission_granted
            else R.string.asr_server_notification_permission_denied,
        )
        asrServerRequestNotification.isEnabled = !granted
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun copyAsrServerToken() {
        val token = asrServerTokenValue.text?.toString().orEmpty()
        if (token.isEmpty()) return
        val copied = runCatching {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("voxstroke_asr_token", token))
        }.isSuccess
        val message = if (copied) R.string.asr_server_token_copied else R.string.asr_server_token_copy_failed
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun openBatterySettings() {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        runCatching { startActivity(intent) }.onFailure {
            // 部分定制系统没有这个页面，退回应用详情。
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
                )
            }
        }
    }

    /** 打开开关后启动服务，关闭时停止服务；改动端口时重启已在运行的服务。 */
    private fun applyAsrServerState(enabled: Boolean, showToast: Boolean) {
        val port = asrServerPort.text.toString().toIntOrNull()
        if (enabled && (port == null || port < MIN_ASR_SERVER_PORT || port > MAX_ASR_SERVER_PORT)) {
            asrServerSwitch.isChecked = false
            Toast.makeText(this, R.string.asr_server_port_invalid, Toast.LENGTH_LONG).show()
            return
        }
        val current = settingsStore.loadAsrServerSettings()
        settingsStore.saveAsrServerSettings(
            current.copy(enabled = enabled, port = port ?: current.port),
        )
        if (enabled) {
            val started = runCatching { AsrServerService.start(this) }.isSuccess
            if (!started) {
                asrServerSwitch.isChecked = false
                Toast.makeText(this, R.string.asr_server_start_failed, Toast.LENGTH_LONG).show()
                return
            }
            if (showToast) {
                Toast.makeText(this, R.string.asr_server_restarting, Toast.LENGTH_SHORT).show()
            }
        } else {
            AsrServerService.stop(this)
        }
        renderAsrServerListen()
    }

    /** 端口编辑完成：保存新端口，服务在跑就重启以绑定到新端口。 */
    private fun applyAsrServerPortChange() {
        val current = settingsStore.loadAsrServerSettings()
        val typed = asrServerPort.text.toString().toIntOrNull()
        if (typed == null || typed < MIN_ASR_SERVER_PORT || typed > MAX_ASR_SERVER_PORT) {
            if (asrServerPort.text.toString().isNotEmpty()) {
                Toast.makeText(this, R.string.asr_server_port_invalid, Toast.LENGTH_LONG).show()
            }
            asrServerPort.setText(current.port.toString())
            return
        }
        if (typed == current.port) return
        settingsStore.saveAsrServerSettings(current.copy(port = typed))
        renderAsrServerListen()
        if (AsrServerService.isRunning) {
            AsrServerService.restart(this)
            Toast.makeText(this, R.string.asr_server_restarting, Toast.LENGTH_SHORT).show()
        }
    }

    private fun readAsrServerSettings(): AsrServerSettings {
        val current = settingsStore.loadAsrServerSettings()
        val port = asrServerPort.text.toString().toIntOrNull() ?: current.port
        return current.copy(
            enabled = asrServerSwitch.isChecked,
            port = port.coerceIn(MIN_ASR_SERVER_PORT, MAX_ASR_SERVER_PORT),
        )
    }

    private fun exportSettingsJson(): String = SettingsTransfer.exportToJson(
        asr = readSettings(),
        uiTheme = settingsStore.loadUiTheme(),
        uiLanguage = currentUiLanguage(this),
        llm = readLlmSettings(),
        remote = readRemoteAsrSettings(),
    )

    // AppCompat recreates the activity itself when either the locales or the night mode change.
    private fun applyUiPreferences(language: UiLanguage, theme: UiTheme) {
        if (language != currentUiLanguage(this)) AppCompatDelegate.setApplicationLocales(language.toLocaleList())
        if (theme != settingsStore.loadUiTheme()) {
            settingsStore.saveUiTheme(theme)
            AppCompatDelegate.setDefaultNightMode(theme.appCompatMode)
        }
    }

    private fun FloatArray.nearestIndex(value: Float): Int {
        var result = 0
        for (index in 1 until size) {
            if (kotlin.math.abs(this[index] - value) < kotlin.math.abs(this[result] - value)) result = index
        }
        return result
    }

    private fun renderImeState() {
        val enabled = isImeEnabled()
        renderStatus(imeStatusIcon, imeStatus, enabled, if (enabled) R.string.ime_enabled else R.string.ime_disabled)
    }

    // Icon and text carry the state; colour only reinforces it for colour-blind users.
    private fun renderStatus(icon: ImageView, label: TextView, ok: Boolean, textRes: Int) {
        val color = getColor(if (ok) R.color.settings_status_ok else R.color.settings_status_warn)
        label.setText(textRes)
        label.setTextColor(color)
        icon.setImageResource(if (ok) R.drawable.ic_check_circle else R.drawable.ic_warning_circle)
        icon.imageTintList = ColorStateList.valueOf(color)
    }

    private fun isImeEnabled(): Boolean {
        val manager = getSystemService(InputMethodManager::class.java)
        return manager.enabledInputMethodList.any { method -> method.packageName == packageName }
    }

    private fun openInputMethodSettings() {
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }

    private fun renderPermissionState() {
        val granted = hasPermission()
        renderStatus(
            permissionStatusIcon,
            permissionStatus,
            granted,
            if (granted) R.string.permission_granted else R.string.permission_explanation,
        )
        permissionAction.visibility = if (granted) View.GONE else View.VISIBLE
    }

    private fun requestMicrophonePermission() {
        microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun hasPermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun bindAboutAndLegal() {
        val packageInfo = packageManager.getPackageInfo(packageName, 0)
        findViewById<TextView>(R.id.about_version).text = getString(
            R.string.about_version,
            packageInfo.versionName,
            packageInfo.longVersionCode,
        )
        findViewById<Button>(R.id.open_github_repository).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_REPOSITORY_URL)))
        }
        findViewById<TextView>(R.id.open_privacy_policy).setOnClickListener {
            openLegalDocument(LegalDocumentActivity.DOCUMENT_PRIVACY)
        }
        findViewById<TextView>(R.id.open_third_party_notices).setOnClickListener {
            openLegalDocument(LegalDocumentActivity.DOCUMENT_THIRD_PARTY)
        }
        findViewById<TextView>(R.id.open_model_attribution).setOnClickListener {
            openLegalDocument(LegalDocumentActivity.DOCUMENT_MODEL)
        }
        findViewById<TextView>(R.id.open_onnx_notices).setOnClickListener {
            openLegalDocument(LegalDocumentActivity.DOCUMENT_ONNX_NOTICES)
        }
    }

    private fun openLegalDocument(document: String) {
        startActivity(
            Intent(this, LegalDocumentActivity::class.java).putExtra(
                LegalDocumentActivity.EXTRA_DOCUMENT,
                document,
            ),
        )
    }

    companion object {
        const val EXTRA_REQUEST_MICROPHONE_PERMISSION = "request_microphone_permission"
        private const val TAG = "Voxstroke"
        /** 1024 以下属于保留端口，普通应用绑定不上。 */
        private const val MIN_ASR_SERVER_PORT = 1024
        private const val MAX_ASR_SERVER_PORT = 65535
        private val PUNCTUATION_MODES = listOf(
            PunctuationMode.SMART,
            PunctuationMode.AUTO,
            PunctuationMode.KEEP,
        )
        private val PROVIDER_CODES = listOf("cpu", "qnn", "nnapi")
        private val AUDIO_SOURCE_MODES = listOf(
            AudioSourceMode.VOICE_RECOGNITION,
            AudioSourceMode.VOICE_COMMUNICATION,
        )
        /** 「监听地址」下拉的选项顺序，与界面上显示的三项一一对应。 */
        private val ASR_BIND_MODES = listOf(
            AsrServerBindMode.AUTO,
            AsrServerBindMode.ALL,
            AsrServerBindMode.CUSTOM,
        )
        private const val GITHUB_REPOSITORY_URL = "https://github.com/sterraMind/voxstroke"
        private val VAD_THRESHOLDS = floatArrayOf(0.15f, AsrSettings.DEFAULT_VAD_THRESHOLD, 0.4f)
        private val ENDPOINT_SILENCE_SECONDS =
            floatArrayOf(0.3f, AsrSettings.DEFAULT_VAD_MIN_SILENCE_SECONDS, 0.7f, 1f, 1.5f)
    }
}
