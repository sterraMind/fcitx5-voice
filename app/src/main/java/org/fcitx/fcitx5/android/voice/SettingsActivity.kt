package org.fcitx.fcitx5.android.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.AdapterView
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : AppCompatActivity() {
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
    private lateinit var asrProviderSpinner: Spinner
    private lateinit var debugModeSwitch: MaterialSwitch
    private lateinit var debugSaveAudioSwitch: MaterialSwitch
    private lateinit var imeStatus: TextView
    private lateinit var permissionStatus: TextView
    private lateinit var permissionAction: Button
    private lateinit var imeStatusIcon: ImageView
    private lateinit var permissionStatusIcon: ImageView
    private lateinit var advancedContent: View
    private lateinit var advancedChevron: View
    private var installedModels: List<CatalogModel> = emptyList()
    private var correctionRulesRaw: String = ""
    // The punctuation-mode spinner only offers SMART/AUTO; OFF is derived from the master switch.
    private var lastPunctuationMode: PunctuationMode = PunctuationMode.SMART
    private val microphonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { renderPermissionState() }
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
        configureEdgeToEdge(findViewById(R.id.settings_scroll))
        bindViews()
        populateSpinners()
        showSettings(settingsStore.load())
        refreshModels()
        findViewById<Button>(R.id.reset_defaults).setOnClickListener {
            showSettings(AsrSettings.DEFAULT)
            applyUiPreferences(UiLanguage.SYSTEM, UiTheme.SYSTEM)
        }
        findViewById<Button>(R.id.import_model).setOnClickListener {
            importModelLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
        }
        findViewById<Button>(R.id.uninstall_model).setOnClickListener { uninstallSelectedModel() }
        findViewById<Button>(R.id.open_model_market).setOnClickListener {
            startActivity(Intent(this, ModelMarketActivity::class.java))
        }
        findViewById<Button>(R.id.edit_correction_rules).setOnClickListener { showCorrectionRulesDialog() }
        findViewById<Button>(R.id.open_debug_logs).setOnClickListener {
            startActivity(Intent(this, DebugSessionsActivity::class.java))
        }
        permissionAction.setOnClickListener { requestMicrophonePermission() }
        findViewById<Button>(R.id.open_ime_settings).setOnClickListener { openInputMethodSettings() }
        bindAboutAndLegal()
        findViewById<View>(R.id.settings_back).setOnClickListener { finish() }
        findViewById<View>(R.id.advanced_toggle).setOnClickListener { toggleAdvancedSettings() }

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
        // Pick up models installed from the model market while this screen was paused.
        refreshModels()
    }

    override fun onPause() {
        settingsStore.save(readSettings())
        super.onPause()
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
        asrProviderSpinner = findViewById(R.id.asr_provider)
        debugModeSwitch = findViewById(R.id.debug_mode)
        debugSaveAudioSwitch = findViewById(R.id.debug_save_audio)
        imeStatus = findViewById(R.id.ime_status)
        permissionStatus = findViewById(R.id.permission_status)
        permissionAction = findViewById(R.id.grant_permission)
        imeStatusIcon = findViewById(R.id.ime_status_icon)
        permissionStatusIcon = findViewById(R.id.permission_status_icon)
        advancedContent = findViewById(R.id.advanced_content)
        advancedChevron = findViewById(R.id.advanced_chevron)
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
            )
        )
        punctuationModeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                lastPunctuationMode = if (position == PUNCTUATION_MODE_AUTO_INDEX) {
                    PunctuationMode.AUTO
                } else {
                    PunctuationMode.SMART
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        punctuationSwitch.setOnCheckedChangeListener { _, checked ->
            // Re-show the mode the user last picked when the master switch turns back on.
            if (checked) {
                punctuationModeSpinner.setSelection(
                    if (lastPunctuationMode == PunctuationMode.AUTO) PUNCTUATION_MODE_AUTO_INDEX else 0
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
        itnSwitch.isChecked = settings.usePunctuation
        punctuationSwitch.isChecked = settings.usePunctuation
        lastPunctuationMode = settings.punctuationMode.takeIf { it != PunctuationMode.OFF }
            ?: PunctuationMode.SMART
        punctuationModeSpinner.setSelection(
            if (lastPunctuationMode == PunctuationMode.AUTO) PUNCTUATION_MODE_AUTO_INDEX else 0
        )
        asrProviderSpinner.setSelection(PROVIDER_CODES.indexOf(settings.provider).coerceAtLeast(0))
        debugModeSwitch.isChecked = settings.debugModeEnabled
        debugSaveAudioSwitch.isChecked = settings.debugSaveAudio
        autoCorrectionSwitch.isChecked = settings.useAutoCorrection
        correctionRulesRaw = settings.correctionRules.joinToString("\n") { "${it.from}=>${it.to}" }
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
            correctionRules = TextNormalizer.parseRules(correctionRulesRaw),
            punctuationMode = if (punctuationOn) lastPunctuationMode else PunctuationMode.OFF,
            capitalization = stored.capitalization,
            provider = PROVIDER_CODES.getOrNull(asrProviderSpinner.selectedItemPosition) ?: "cpu",
            numThreads = stored.numThreads,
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
                findViewById<Button>(R.id.uninstall_model).isEnabled = models.isNotEmpty()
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

    private fun uninstallSelectedModel() {
        val model = installedModels.getOrNull(modelSpinner.selectedItemPosition) ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                ModelManager(this@SettingsActivity).uninstall(model.id)
                withContext(Dispatchers.Main) {
                    refreshModels(BundledModels.SENSE_VOICE.id)
                    Toast.makeText(this@SettingsActivity, R.string.model_uninstalled, Toast.LENGTH_SHORT).show()
                }
            } catch (error: Throwable) {
                Log.w(TAG, "MODEL_UNINSTALL_FAILED", error)
            }
        }
    }

    private fun showCorrectionRulesDialog() {
        val input = EditText(this).apply {
            setText(correctionRulesRaw)
            hint = getString(R.string.correction_rules_hint)
            minLines = 3
            maxLines = 8
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.correction_rules_title)
            .setMessage(R.string.correction_rules_hint)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                correctionRulesRaw = input.text.toString()
                settingsStore.save(readSettings())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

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

    private fun toggleAdvancedSettings() {
        val expand = advancedContent.visibility != View.VISIBLE
        advancedContent.visibility = if (expand) View.VISIBLE else View.GONE
        advancedChevron.animate().rotation(if (expand) 180f else 0f).setDuration(200L).start()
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
        private const val TAG = "FCITX5-SENSEVOICE"
        private const val PUNCTUATION_MODE_AUTO_INDEX = 1
        private val PROVIDER_CODES = listOf("cpu", "qnn", "nnapi")
        private const val GITHUB_REPOSITORY_URL = "https://github.com/sterraMind/fcitx5-voice"
        private val VAD_THRESHOLDS = floatArrayOf(0.15f, AsrSettings.DEFAULT_VAD_THRESHOLD, 0.4f)
        private val ENDPOINT_SILENCE_SECONDS =
            floatArrayOf(0.5f, AsrSettings.DEFAULT_VAD_MIN_SILENCE_SECONDS, 1f, 1.5f)
    }
}
