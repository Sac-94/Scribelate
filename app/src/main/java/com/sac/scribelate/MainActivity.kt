package com.sac.scribelate

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.transition.AutoTransition
import androidx.transition.TransitionManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.sac.scribelate.api.GeminiTranslateApi
import com.sac.scribelate.data.Languages
import com.sac.scribelate.data.Settings
import com.sac.scribelate.databinding.ActivityMainBinding
import com.sac.scribelate.databinding.BottomSheetHistoryBinding
import com.sac.scribelate.databinding.BottomSheetSettingsBinding
import com.sac.scribelate.databinding.ItemGeminiModelBinding
import com.sac.scribelate.databinding.ItemHistoryBinding
import com.sac.scribelate.databinding.ItemThemeSwatchBinding
import com.sac.scribelate.ui.ThemeManager
import com.sac.scribelate.ui.userMessage
import com.sac.scribelate.util.TextActions
import com.sac.scribelate.util.TranslateLauncher
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The full app: clean audio-first transcription screen, quick language/translation chips,
 * a dedicated Settings bottom sheet, and recent transcription history.
 * Audio shared from a chat app goes to [ShareActivity] instead.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var settings: Settings
    private val viewModel: MainViewModel by viewModels()

    private var lastTranscript = ""
    private var lastTranslation = ""
    private var hasRenderedInitialState = false
    private var settingsDialog: BottomSheetDialog? = null
    private var historyDialog: BottomSheetDialog? = null
    private var languageDialog: AlertDialog? = null
    private var modelDialog: AlertDialog? = null

    private val cancelReopenRunnable = Runnable {
        viewModel.reopenSettingsOnCreate = false
    }

    private val filePickerLauncher =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            if (uris.isNotEmpty()) {
                viewModel.selectAndProcess(uris)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        ThemeManager.applyTo(this, isPopup = false)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        settings = Settings(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyWindowInsets()

        setupClickListeners()
        observeViewModel()
        refreshQuickStatus()
        handleIntent(intent)

        val reopeningSettings = viewModel.consumeReopenSettings()
        if (reopeningSettings) {
            binding.coordinator.post {
                if (!isDestroyed && !isFinishing) {
                    showSettingsSheet()
                }
            }
        }

        splashScreen.setOnExitAnimationListener { splashScreenView ->
            val iconDuration = splashScreenView.iconAnimationDurationMillis
            val iconStart = splashScreenView.iconAnimationStartMillis
            val remainingMs = if ((iconDuration > 0L) && (iconStart > 0L)) {
                (iconDuration - (System.currentTimeMillis() - iconStart)).coerceIn(0L, 650L)
            } else {
                260L
            }

            if (!reopeningSettings) {
                binding.contentColumn.alpha = 0f
                binding.contentColumn.translationY = 24f * resources.displayMetrics.density
            }

            val exitInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            val animators = mutableListOf<Animator>(
                ObjectAnimator.ofFloat(splashScreenView.view, View.ALPHA, 1f, 0f),
            )
            runCatching { splashScreenView.iconView }.getOrNull()?.let { icon ->
                animators += ObjectAnimator.ofFloat(icon, View.SCALE_X, 1f, 1.18f)
                animators += ObjectAnimator.ofFloat(icon, View.SCALE_Y, 1f, 1.18f)
                animators += ObjectAnimator.ofFloat(icon, View.ALPHA, 1f, 0f)
            }

            AnimatorSet().apply {
                playTogether(animators)
                startDelay = remainingMs
                duration = 320L
                interpolator = exitInterpolator
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationStart(animation: Animator) {
                        if (!reopeningSettings) {
                            binding.contentColumn.animate()
                                .alpha(1f)
                                .translationY(0f)
                                .setDuration(340L)
                                .setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                                .start()
                        }
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        splashScreenView.remove()
                    }
                })
                start()
            }
        }
    }

    override fun onDestroy() {
        binding.coordinator.removeCallbacks(cancelReopenRunnable)
        settingsDialog?.dismiss()
        settingsDialog = null
        historyDialog?.dismiss()
        historyDialog = null
        languageDialog?.dismiss()
        languageDialog = null
        modelDialog?.dismiss()
        modelDialog = null
        super.onDestroy()
    }

    /** The share window reopens an already-running app, which delivers the request here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val transcript = intent.getStringExtra(EXTRA_TRANSCRIPT)
        val translation = intent.getStringExtra(EXTRA_TRANSLATION)
        val editKeys = intent.getBooleanExtra(EXTRA_EDIT_KEYS, false)

        // Consume one-shot extras so rotating or switching theme never replays them.
        if (intent.hasExtra(EXTRA_TRANSCRIPT)) intent.removeExtra(EXTRA_TRANSCRIPT)
        if (intent.hasExtra(EXTRA_TRANSLATION)) intent.removeExtra(EXTRA_TRANSLATION)
        if (intent.hasExtra(EXTRA_EDIT_KEYS)) intent.removeExtra(EXTRA_EDIT_KEYS)
        setIntent(intent)

        if (!transcript.isNullOrEmpty()) {
            viewModel.showExternalResult(
                transcript = transcript,
                translation = translation,
                label = getString(R.string.shared_audio_file),
            )
        }
        if (editKeys) {
            showSettingsSheet(focusActiveKey = true)
        }
    }

    /** Android 15+ draws apps edge to edge, so keep scrollable content clear of system bars. */
    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.mainScroll) { view, insets ->
            val types = WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
            val bars = insets.getInsets(types)
            view.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = bars.bottom,
            )
            insets
        }
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.fileLabel.collect { label ->
                        binding.fileName.text = label ?: getString(R.string.no_file_selected)
                        updateFileCardChrome(viewModel.state.value)
                    }
                }
                launch {
                    viewModel.state.collect { state ->
                        renderState(state, animate = hasRenderedInitialState)
                        hasRenderedInitialState = true
                    }
                }
            }
        }
    }

    private fun setupClickListeners() {
        val pickAudio = { filePickerLauncher.launch("audio/*") }
        binding.fileCard.setOnClickListener { pickAudio() }
        binding.pickFileIconButton.setOnClickListener { pickAudio() }
        binding.clearFileButton.setOnClickListener { viewModel.clear() }

        binding.settingsButton.setOnClickListener { showSettingsSheet() }
        binding.setupKeyButton.setOnClickListener { showSettingsSheet(focusActiveKey = true) }
        binding.setupElevenLabsButton.setOnClickListener {
            settings.useTranslateApp = true
            refreshQuickStatus()
            showSettingsSheet(focusActiveKey = true)
        }
        binding.setupGeminiButton.setOnClickListener {
            settings.useTranslateApp = false
            refreshQuickStatus()
            showSettingsSheet(focusActiveKey = true)
        }
        binding.historyButton.setOnClickListener { showHistorySheet() }

        binding.audioLanguageChip.setOnClickListener { showAudioLanguagePicker() }
        binding.translationModeChip.setOnClickListener { showSettingsSheet() }

        binding.processButton.setOnClickListener { startProcessing() }
        binding.clearButton.setOnClickListener { viewModel.clear() }
        binding.cancelButton.setOnClickListener { viewModel.cancelProcessing() }
        binding.retryButton.setOnClickListener { viewModel.retry() }
        binding.fixKeyButton.setOnClickListener { showSettingsSheet(focusActiveKey = true) }
        binding.translationFixKeyButton.setOnClickListener { showSettingsSheet(focusActiveKey = true) }

        binding.copyTranscriptionButton.setOnClickListener {
            TextActions.copy(this, getString(R.string.transcription_label), lastTranscript)
        }
        binding.copyTranslationButton.setOnClickListener {
            TextActions.copy(this, getString(R.string.translation_label), lastTranslation)
        }
        binding.shareButton.setOnClickListener {
            val combined = sequenceOf(lastTranscript, lastTranslation)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
            TextActions.share(this, combined)
        }
        binding.translateAppButton.setOnClickListener { openInGoogleTranslate() }
    }

    private fun startProcessing() {
        if (!viewModel.process()) {
            showMessage(getString(R.string.error_no_file_selected))
        }
    }

    private fun currentSourceLanguageName(): String {
        val sourceOptions = Languages.sourceOptions(getString(R.string.spoken_language_auto))
        return sourceOptions
            .firstOrNull { (_, code) -> code == settings.sourceLanguage }
            ?.first
            ?: getString(R.string.spoken_language_auto)
    }

    private fun refreshQuickStatus() {
        val useGemini = !settings.useTranslateApp
        val missingElevenKey = settings.elevenLabsKey.isBlank()
        val missingGeminiKey = settings.geminiApiKey.isBlank()
        val missingBothKeys = missingElevenKey && missingGeminiKey
        val missingActiveKey = if (useGemini) missingGeminiKey else missingElevenKey

        binding.setupCard.isVisible = missingActiveKey
        if (missingActiveKey) {
            if (missingBothKeys) {
                binding.setupTitle.setText(R.string.setup_both_title)
                binding.setupSubtitle.setText(R.string.setup_both_subtitle)
            } else {
                binding.setupTitle.setText(
                    if (useGemini) R.string.setup_gemini_title else R.string.setup_title,
                )
                binding.setupSubtitle.setText(
                    if (useGemini) R.string.setup_gemini_subtitle else R.string.setup_subtitle,
                )
            }
            binding.setupElevenLabsButton.isVisible = missingBothKeys
            binding.setupGeminiButton.isVisible = missingBothKeys
            binding.setupKeyButton.isVisible = !missingBothKeys
        }

        binding.audioLanguageChip.text =
            getString(R.string.chip_audio_lang, currentSourceLanguageName())

        binding.translationModeChip.setChipIconResource(
            if (useGemini) R.drawable.ic_sparkles else R.drawable.ic_mic,
        )
        binding.translationModeChip.text = when {
            !useGemini -> getString(R.string.chip_translate_app)
            missingActiveKey -> getString(R.string.chip_translate_gemini_no_key)
            else -> getString(
                R.string.chip_translate_gemini,
                Languages.nameForCode(settings.targetLanguage),
            )
        }

        val highlightMissing = useGemini && missingActiveKey
        val chipStroke = MaterialColors.getColor(
            binding.translationModeChip,
            if (highlightMissing) {
                androidx.appcompat.R.attr.colorError
            } else {
                com.google.android.material.R.attr.colorOutline
            },
        )
        val chipIcon = MaterialColors.getColor(
            binding.translationModeChip,
            if (highlightMissing) {
                androidx.appcompat.R.attr.colorError
            } else {
                androidx.appcompat.R.attr.colorPrimary
            },
        )
        binding.translationModeChip.chipStrokeColor = ColorStateList.valueOf(chipStroke)
        binding.translationModeChip.chipIconTint = ColorStateList.valueOf(chipIcon)
    }

    private fun showAudioLanguagePicker(onSelected: (() -> Unit)? = null) {
        if (languageDialog?.isShowing == true) return
        val options = Languages.sourceOptions(getString(R.string.spoken_language_auto))
        val labels = options.map { (name, _) -> name }.toTypedArray()
        val checkedIndex = options.indexOfFirst { (_, code) -> code == settings.sourceLanguage }
            .coerceAtLeast(0)

        languageDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.spoken_language_label)
            .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                settings.sourceLanguage = options.getOrElse(which) { options[0] }.second
                refreshQuickStatus()
                onSelected?.invoke()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .setOnDismissListener { languageDialog = null }
            .show()
    }

    private fun showTargetLanguagePicker(onSelected: (() -> Unit)? = null) {
        if (languageDialog?.isShowing == true) return
        val names = Languages.names().toTypedArray()
        val checkedIndex = Languages.indexOfCode(settings.targetLanguage)

        languageDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.target_language_label)
            .setSingleChoiceItems(names, checkedIndex) { dialog, which ->
                settings.targetLanguage = Languages.codeAt(which)
                refreshQuickStatus()
                onSelected?.invoke()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .setOnDismissListener { languageDialog = null }
            .show()
    }

    private fun showGeminiModelPicker(onSelected: (() -> Unit)? = null) {
        if (modelDialog?.isShowing == true) return
        val activeModel = GeminiTranslateApi.Model.fromId(settings.geminiModel)
        val density = resources.displayMetrics.density
        val padHorizontal = (20 * density).toInt()
        val padTop = (12 * density).toInt()
        val padBottom = (4 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padHorizontal, padTop, padHorizontal, padBottom)
        }
        val scrollView = androidx.core.widget.NestedScrollView(this).apply {
            addView(container)
        }

        val primaryColor = MaterialColors.getColor(
            container,
            androidx.appcompat.R.attr.colorPrimary,
        )
        val primaryContainerColor = MaterialColors.getColor(
            container,
            com.google.android.material.R.attr.colorPrimaryContainer,
        )
        val onPrimaryContainerColor = MaterialColors.getColor(
            container,
            com.google.android.material.R.attr.colorOnPrimaryContainer,
        )
        val surfaceContainerColor = MaterialColors.getColor(
            container,
            com.google.android.material.R.attr.colorSurfaceContainer,
        )
        val onSurfaceColor = MaterialColors.getColor(
            container,
            com.google.android.material.R.attr.colorOnSurface,
        )
        val onSurfaceVariantColor = MaterialColors.getColor(
            container,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
        )
        val outlineColor = MaterialColors.getColor(
            container,
            com.google.android.material.R.attr.colorOutlineVariant,
        )

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.gemini_model_picker_title)
            .setView(scrollView)
            .setNegativeButton(R.string.action_cancel, null)
            .setOnDismissListener { modelDialog = null }
            .create()
        modelDialog = dialog

        val inflater = LayoutInflater.from(this)
        for (model in GeminiTranslateApi.Model.entries) {
            val item = ItemGeminiModelBinding.inflate(inflater, container, false)
            val selected = model == activeModel
            item.modelTitle.setText(model.labelRes)
            item.modelDescription.setText(model.summaryRes)
            item.modelCard.isSelected = selected
            if (selected) {
                item.modelCard.setCardBackgroundColor(primaryContainerColor)
                item.modelCard.strokeWidth = (1.5f * density).toInt()
                item.modelCard.strokeColor = primaryColor
                item.modelTitle.setTextColor(onPrimaryContainerColor)
                item.modelDescription.setTextColor(
                    ColorUtils.setAlphaComponent(onPrimaryContainerColor, 210),
                )
                item.modelCheck.isVisible = true
                item.modelCheck.imageTintList = ColorStateList.valueOf(onPrimaryContainerColor)
            } else {
                item.modelCard.setCardBackgroundColor(surfaceContainerColor)
                item.modelCard.strokeWidth = (1f * density).toInt()
                item.modelCard.strokeColor = outlineColor
                item.modelTitle.setTextColor(onSurfaceColor)
                item.modelDescription.setTextColor(onSurfaceVariantColor)
                item.modelCheck.isVisible = false
            }
            item.modelCard.setOnClickListener {
                settings.geminiModel = model.id
                onSelected?.invoke()
                dialog.dismiss()
            }
            container.addView(item.root)
        }

        dialog.show()
    }

    private fun showSettingsSheet(focusActiveKey: Boolean = false) {
        if (settingsDialog?.isShowing == true) return

        val dialog = BottomSheetDialog(this)
        settingsDialog = dialog
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        @Suppress("DEPRECATION")
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnDismissListener { settingsDialog = null }

        val sheet = BottomSheetSettingsBinding.inflate(LayoutInflater.from(this))
        val primaryColor = MaterialColors.getColor(
            sheet.root,
            androidx.appcompat.R.attr.colorPrimary,
        )
        val primaryContainerColor = MaterialColors.getColor(
            sheet.root,
            com.google.android.material.R.attr.colorPrimaryContainer,
        )
        val onPrimaryContainerColor = MaterialColors.getColor(
            sheet.root,
            com.google.android.material.R.attr.colorOnPrimaryContainer,
        )
        val surfaceContainerColor = MaterialColors.getColor(
            sheet.root,
            com.google.android.material.R.attr.colorSurfaceContainer,
        )
        val onSurfaceColor = MaterialColors.getColor(
            sheet.root,
            com.google.android.material.R.attr.colorOnSurface,
        )
        val onSurfaceVariantColor = MaterialColors.getColor(
            sheet.root,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
        )
        val outlineColor = MaterialColors.getColor(
            sheet.root,
            com.google.android.material.R.attr.colorOutlineVariant,
        )
        val errorColor = MaterialColors.getColor(
            sheet.root,
            androidx.appcompat.R.attr.colorError,
        )
        val density = resources.displayMetrics.density

        fun maskStatus(key: String, missingRes: Int): String = when {
            key.isBlank() -> getString(missingRes)
            key.length >= 4 -> getString(R.string.key_status_saved, key.takeLast(4))
            else -> getString(R.string.key_status_saved_short)
        }

        fun animateSheet() {
            TransitionManager.beginDelayedTransition(
                sheet.settingsSheetContent,
                AutoTransition().apply { duration = 180 },
            )
        }

        fun hideKeyboard(view: View) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        }

        fun refreshKeyStatuses() {
            val elevenKey = settings.elevenLabsKey
            sheet.elevenLabsStatus.text = maskStatus(elevenKey, R.string.key_status_missing)
            sheet.elevenLabsStatus.setTextColor(if (elevenKey.isBlank()) errorColor else primaryColor)
            sheet.elevenLabsToggleButton.setText(
                if (elevenKey.isBlank()) R.string.action_add else R.string.action_edit,
            )
            sheet.elevenLabsClearButton.isVisible = elevenKey.isNotBlank()

            val geminiKey = settings.geminiApiKey
            sheet.geminiStatus.text = maskStatus(geminiKey, R.string.gemini_status_missing)
            sheet.geminiStatus.setTextColor(if (geminiKey.isBlank()) errorColor else primaryColor)
            sheet.geminiToggleButton.setText(
                if (geminiKey.isBlank()) R.string.action_add else R.string.action_edit,
            )
            sheet.geminiClearButton.isVisible = geminiKey.isNotBlank()
        }

        fun setElevenLabsEditorVisible(visible: Boolean, animate: Boolean) {
            if (animate) animateSheet()
            sheet.elevenLabsEditor.isVisible = visible
            sheet.elevenLabsToggleButton.isVisible = !visible
            sheet.elevenLabsCancelButton.isVisible = settings.elevenLabsKey.isNotBlank()
            if (visible) {
                sheet.elevenLabsKey.setText(settings.elevenLabsKey)
                sheet.elevenLabsInput.error = null
            } else {
                hideKeyboard(sheet.elevenLabsKey)
            }
        }

        fun setGeminiEditorVisible(visible: Boolean, animate: Boolean) {
            if (animate) animateSheet()
            sheet.geminiEditor.isVisible = visible
            sheet.geminiToggleButton.isVisible = !visible
            sheet.geminiCancelButton.isVisible = settings.geminiApiKey.isNotBlank()
            if (visible) {
                sheet.geminiApiKey.setText(settings.geminiApiKey)
                sheet.geminiApiInput.error = null
            } else {
                hideKeyboard(sheet.geminiApiKey)
            }
        }

        fun saveElevenLabsKey(): Boolean {
            val key = sheet.elevenLabsKey.text?.toString()?.trim().orEmpty()
            if (key.isEmpty()) {
                sheet.elevenLabsInput.error = getString(R.string.key_required)
                sheet.elevenLabsKey.requestFocus()
                return false
            }
            settings.elevenLabsKey = key
            refreshKeyStatuses()
            refreshQuickStatus()
            setElevenLabsEditorVisible(visible = false, animate = true)
            return true
        }

        fun saveGeminiKey(): Boolean {
            val key = sheet.geminiApiKey.text?.toString()?.trim().orEmpty()
            if (key.isEmpty()) {
                sheet.geminiApiInput.error = getString(R.string.gemini_key_required)
                sheet.geminiApiKey.requestFocus()
                return false
            }
            settings.geminiApiKey = key
            refreshKeyStatuses()
            refreshQuickStatus()
            setGeminiEditorVisible(visible = false, animate = true)
            return true
        }

        fun refreshLanguageRows() {
            sheet.audioLanguageValue.text = currentSourceLanguageName()
            sheet.targetLanguageValue.text = Languages.nameForCode(settings.targetLanguage)
        }

        fun refreshGeminiModelRow() {
            val model = GeminiTranslateApi.Model.fromId(settings.geminiModel)
            sheet.geminiModelValue.setText(model.shortLabelRes)
            sheet.geminiModelDesc.setText(model.summaryRes)
        }

        fun styleChoiceCard(
            card: MaterialCardView,
            icon: ImageView,
            check: ImageView,
            title: TextView,
            subtitle: TextView,
            selected: Boolean,
        ) {
            card.isSelected = selected
            if (selected) {
                card.setCardBackgroundColor(primaryContainerColor)
                card.strokeWidth = (1.5f * density).toInt()
                card.strokeColor = primaryColor
                icon.imageTintList = ColorStateList.valueOf(onPrimaryContainerColor)
                check.imageTintList = ColorStateList.valueOf(onPrimaryContainerColor)
                check.isVisible = true
                title.setTextColor(onPrimaryContainerColor)
                subtitle.setTextColor(ColorUtils.setAlphaComponent(onPrimaryContainerColor, 210))
            } else {
                card.setCardBackgroundColor(surfaceContainerColor)
                card.strokeWidth = (1f * density).toInt()
                card.strokeColor = outlineColor
                icon.imageTintList = ColorStateList.valueOf(onSurfaceVariantColor)
                check.isVisible = false
                title.setTextColor(onSurfaceColor)
                subtitle.setTextColor(onSurfaceVariantColor)
            }
        }

        fun refreshEngineCards() {
            val useGemini = !settings.useTranslateApp
            styleChoiceCard(
                card = sheet.translateAppChoiceCard,
                icon = sheet.translateAppChoiceIcon,
                check = sheet.translateAppCheck,
                title = sheet.translateAppChoiceTitle,
                subtitle = sheet.translateAppChoiceSub,
                selected = !useGemini,
            )
            styleChoiceCard(
                card = sheet.geminiChoiceCard,
                icon = sheet.geminiChoiceIcon,
                check = sheet.geminiChoiceCheck,
                title = sheet.geminiChoiceTitle,
                subtitle = sheet.geminiChoiceSub,
                selected = useGemini,
            )
        }

        fun applyModeVisibility(useGemini: Boolean) {
            sheet.elevenLabsSection.isVisible = !useGemini
            sheet.geminiSection.isVisible = useGemini
            sheet.targetLanguageDivider.isVisible = useGemini
            sheet.targetLanguageRow.isVisible = useGemini
        }

        fun selectTranslationEngine(useGemini: Boolean) {
            if (settings.useTranslateApp == !useGemini) return
            animateSheet()
            settings.useTranslateApp = !useGemini
            refreshEngineCards()
            applyModeVisibility(useGemini)
            refreshGeminiModelRow()
            refreshLanguageRows()
            refreshQuickStatus()
            if (useGemini) {
                setElevenLabsEditorVisible(visible = false, animate = false)
                setGeminiEditorVisible(visible = settings.geminiApiKey.isBlank(), animate = false)
            } else {
                setGeminiEditorVisible(visible = false, animate = false)
                setElevenLabsEditorVisible(visible = settings.elevenLabsKey.isBlank(), animate = false)
            }
        }

        // Initial state
        val useGeminiInitially = !settings.useTranslateApp
        refreshEngineCards()
        applyModeVisibility(useGeminiInitially)
        refreshGeminiModelRow()
        refreshKeyStatuses()
        refreshLanguageRows()

        setElevenLabsEditorVisible(
            visible = !useGeminiInitially && (focusActiveKey || settings.elevenLabsKey.isBlank()),
            animate = false,
        )
        setGeminiEditorVisible(
            visible = useGeminiInitially && (focusActiveKey || settings.geminiApiKey.isBlank()),
            animate = false,
        )

        // Mode & Languages
        sheet.translateAppChoiceCard.setOnClickListener {
            selectTranslationEngine(useGemini = false)
        }
        sheet.geminiChoiceCard.setOnClickListener {
            selectTranslationEngine(useGemini = true)
        }

        sheet.geminiModelRow.setOnClickListener {
            showGeminiModelPicker { refreshGeminiModelRow() }
        }
        sheet.audioLanguageRow.setOnClickListener {
            showAudioLanguagePicker { refreshLanguageRows() }
        }
        sheet.targetLanguageRow.setOnClickListener {
            showTargetLanguagePicker { refreshLanguageRows() }
        }

        // ElevenLabs key interactions
        val toggleElevenEditor = {
            setElevenLabsEditorVisible(!sheet.elevenLabsEditor.isVisible, animate = true)
            if (sheet.elevenLabsEditor.isVisible) sheet.elevenLabsKey.requestFocus()
        }
        sheet.elevenLabsRow.setOnClickListener { toggleElevenEditor() }
        sheet.elevenLabsToggleButton.setOnClickListener { toggleElevenEditor() }
        sheet.elevenLabsCancelButton.setOnClickListener {
            setElevenLabsEditorVisible(visible = false, animate = true)
        }
        sheet.elevenLabsClearButton.setOnClickListener {
            settings.elevenLabsKey = ""
            refreshKeyStatuses()
            refreshQuickStatus()
            setElevenLabsEditorVisible(visible = false, animate = true)
        }
        sheet.elevenLabsSaveButton.setOnClickListener { saveElevenLabsKey() }
        sheet.elevenLabsKey.doAfterTextChanged { sheet.elevenLabsInput.error = null }
        sheet.elevenLabsKey.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                saveElevenLabsKey()
                true
            } else {
                false
            }
        }

        // Gemini key interactions
        val toggleGeminiEditor = {
            setGeminiEditorVisible(!sheet.geminiEditor.isVisible, animate = true)
            if (sheet.geminiEditor.isVisible) sheet.geminiApiKey.requestFocus()
        }
        sheet.geminiRow.setOnClickListener { toggleGeminiEditor() }
        sheet.geminiToggleButton.setOnClickListener { toggleGeminiEditor() }
        sheet.geminiCancelButton.setOnClickListener {
            setGeminiEditorVisible(visible = false, animate = true)
        }
        sheet.geminiClearButton.setOnClickListener {
            settings.geminiApiKey = ""
            refreshKeyStatuses()
            refreshQuickStatus()
            setGeminiEditorVisible(visible = false, animate = true)
        }
        sheet.geminiSaveButton.setOnClickListener { saveGeminiKey() }
        sheet.geminiApiKey.doAfterTextChanged { sheet.geminiApiInput.error = null }
        sheet.geminiApiKey.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                saveGeminiKey()
                true
            } else {
                false
            }
        }

        // Appearance: Mode (instant apply)
        val checkedThemeId = when (settings.darkMode) {
            null -> R.id.themeSystemButton
            false -> R.id.themeLightButton
            true -> R.id.themeDarkButton
        }
        sheet.themeToggleGroup.check(checkedThemeId)
        sheet.themeToggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val newDarkMode = when (checkedId) {
                R.id.themeLightButton -> false
                R.id.themeDarkButton -> true
                else -> null
            }
            if (settings.darkMode != newDarkMode) {
                settings.darkMode = newDarkMode
                triggerThemeReopenAndApply {
                    TranscribeApp.applyNightMode(settings)
                }
            }
        }

        // Appearance: Material 3 Color Palettes (instant apply)
        val activePreset = ThemeManager.resolvePreset(settings.colorTheme)
        val swatchInflater = LayoutInflater.from(this)

        for (preset in ThemeManager.availablePresets()) {
            val swatchBinding = ItemThemeSwatchBinding.inflate(
                swatchInflater,
                sheet.themeSwatchContainer,
                false,
            )
            val fillColor = ThemeManager.swatchPreviewColor(this, preset)
            val isSelected = preset == activePreset
            val contrastTint = if (ColorUtils.calculateLuminance(fillColor) > 0.5) {
                Color.BLACK
            } else {
                Color.WHITE
            }

            swatchBinding.swatchCircle.setCardBackgroundColor(fillColor)
            swatchBinding.swatchLabel.setText(preset.labelRes)

            if (isSelected) {
                swatchBinding.swatchCircle.strokeWidth = (3f * density).toInt()
                swatchBinding.swatchCircle.strokeColor = primaryColor
                swatchBinding.swatchIcon.isVisible = true
                swatchBinding.swatchIcon.setImageResource(R.drawable.ic_check)
                swatchBinding.swatchIcon.imageTintList = ColorStateList.valueOf(contrastTint)
                swatchBinding.swatchLabel.setTextColor(primaryColor)
            } else {
                swatchBinding.swatchCircle.strokeWidth = (1.5f * density).toInt()
                swatchBinding.swatchCircle.strokeColor = outlineColor
                if (preset == ThemeManager.Preset.DYNAMIC) {
                    swatchBinding.swatchIcon.isVisible = true
                    swatchBinding.swatchIcon.setImageResource(R.drawable.ic_sparkles)
                    swatchBinding.swatchIcon.imageTintList = ColorStateList.valueOf(contrastTint)
                } else {
                    swatchBinding.swatchIcon.isVisible = false
                }
            }

            swatchBinding.root.setOnClickListener {
                if (preset != activePreset) {
                    settings.colorTheme = preset.id
                    triggerThemeReopenAndApply { recreate() }
                }
            }
            sheet.themeSwatchContainer.addView(swatchBinding.root)
        }

        sheet.doneButton.setOnClickListener {
            // Persist any non-empty key typed into the active open inline editor before closing.
            if (sheet.elevenLabsSection.isVisible && sheet.elevenLabsEditor.isVisible) {
                val typed = sheet.elevenLabsKey.text?.toString()?.trim().orEmpty()
                if (typed.isNotEmpty()) settings.elevenLabsKey = typed
            }
            if (sheet.geminiSection.isVisible && sheet.geminiEditor.isVisible) {
                val typed = sheet.geminiApiKey.text?.toString()?.trim().orEmpty()
                if (typed.isNotEmpty()) settings.geminiApiKey = typed
            }
            refreshQuickStatus()
            dialog.dismiss()
        }

        if (focusActiveKey) {
            dialog.setOnShowListener {
                if (settings.useTranslateApp) {
                    sheet.elevenLabsKey.requestFocus()
                } else {
                    sheet.geminiApiKey.requestFocus()
                }
            }
        }

        dialog.setContentView(sheet.root)
        dialog.show()
    }

    private fun triggerThemeReopenAndApply(applyBlock: () -> Unit) {
        viewModel.reopenSettingsOnCreate = true
        binding.coordinator.removeCallbacks(cancelReopenRunnable)
        applyBlock()
        binding.coordinator.postDelayed(cancelReopenRunnable, 180)
    }

    private fun updateFileCardChrome(state: MainViewModel.State) {
        val working = state is MainViewModel.State.Working
        val hasLabel = viewModel.fileLabel.value != null
        binding.clearFileButton.isVisible = hasLabel && !working
        binding.fileSubtitle.text = when {
            viewModel.hasSelectedFiles -> getString(R.string.file_selected_hint)
            hasLabel -> getString(R.string.file_result_hint)
            else -> getString(R.string.file_picker_hint)
        }
    }

    private fun renderState(state: MainViewModel.State, animate: Boolean) {
        if (animate) {
            TransitionManager.beginDelayedTransition(
                binding.contentColumn,
                AutoTransition().apply { duration = 220 },
            )
        }

        val working = state is MainViewModel.State.Working
        val done = state is MainViewModel.State.Done
        val failed = state is MainViewModel.State.Failed

        updateFileCardChrome(state)

        val showProcessButton = !done || viewModel.hasSelectedFiles
        binding.processButton.isVisible = showProcessButton
        binding.processButton.isEnabled = !working
        binding.processButton.setText(
            when {
                working -> R.string.processing
                done -> R.string.process_audio_again
                else -> R.string.process_audio
            },
        )

        binding.clearButton.isVisible = done || failed
        binding.clearButton.updateLayoutParams<LinearLayout.LayoutParams> {
            if (showProcessButton) {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                weight = 0f
                marginStart = (10 * resources.displayMetrics.density).toInt()
            } else {
                width = 0
                weight = 1f
                marginStart = 0
            }
        }

        binding.progressContainer.isVisible = working
        binding.errorCard.isVisible = failed
        binding.transcriptionCard.isVisible = done
        binding.translateAppButton.isVisible = done

        when (state) {
            is MainViewModel.State.Idle -> {
                lastTranscript = ""
                lastTranslation = ""
                binding.translationCard.isVisible = false
                binding.translationFixKeyButton.isVisible = false
            }

            is MainViewModel.State.Working -> {
                lastTranscript = ""
                lastTranslation = ""
                binding.translationCard.isVisible = false
                binding.translationFixKeyButton.isVisible = false
                binding.progressStatusText.text = if (state.total > 1) {
                    getString(R.string.status_transcribing_n, state.current, state.total)
                } else {
                    getString(R.string.status_transcribing)
                }
            }

            is MainViewModel.State.Done -> {
                lastTranscript = state.transcript
                lastTranslation = state.translation.orEmpty()
                binding.resultText.text = state.transcript

                val hasGeminiOutput = (state.translation != null) || (state.translationError != null)
                binding.translationCard.isVisible = hasGeminiOutput
                if (state.translation != null) {
                    binding.translatedLabel.setText(R.string.translation_label)
                    binding.translatedLabel.setTextColor(
                        MaterialColors.getColor(
                            binding.translatedLabel,
                            androidx.appcompat.R.attr.colorPrimary,
                        ),
                    )
                    binding.translatedText.text = state.translation
                    binding.copyTranslationButton.isVisible = true
                    binding.translationFixKeyButton.isVisible = false
                } else if (state.translationError != null) {
                    binding.translatedLabel.setText(R.string.translation_label)
                    binding.translatedLabel.setTextColor(
                        MaterialColors.getColor(
                            binding.translatedLabel,
                            androidx.appcompat.R.attr.colorError,
                        ),
                    )
                    binding.translatedText.text =
                        getString(R.string.translation_failed, state.translationError)
                    binding.copyTranslationButton.isVisible = false
                    binding.translationFixKeyButton.isVisible = true
                }

                binding.translateAppButton.setText(
                    if (state.translation != null) {
                        R.string.action_translate_in_app
                    } else {
                        R.string.action_translate
                    },
                )
            }

            is MainViewModel.State.Failed -> {
                lastTranscript = ""
                lastTranslation = ""
                binding.translationCard.isVisible = false
                binding.translationFixKeyButton.isVisible = false
                val error = state.error
                binding.errorText.text = error.userMessage(this)
                binding.fixKeyButton.isVisible = error.needsKey
                binding.retryButton.isVisible = error.kind in MainViewModel.RETRYABLE
            }
        }
    }

    private fun openInGoogleTranslate() {
        if (lastTranscript.isBlank()) {
            showMessage(getString(R.string.nothing_to_copy))
            return
        }
        if (!TranslateLauncher.open(this, lastTranscript, settings.targetLanguage)) {
            showMessage(getString(R.string.translate_unavailable))
        }
    }

    private fun showHistorySheet() {
        if (historyDialog?.isShowing == true) return
        val history = settings.history().asReversed() // newest first
        if (history.isEmpty()) {
            showMessage(getString(R.string.history_empty))
            return
        }

        val dialog = BottomSheetDialog(this)
        historyDialog = dialog
        dialog.setOnDismissListener { historyDialog = null }

        val sheetBinding = BottomSheetHistoryBinding.inflate(LayoutInflater.from(this))
        sheetBinding.historyScroll.maxHeightPx = (resources.displayMetrics.heightPixels * 0.55f).toInt()

        val format = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
        val inflater = LayoutInflater.from(this)

        fun populateItems(entries: List<Settings.HistoryEntry>) {
            sheetBinding.historyListContainer.removeAllViews()
            if (entries.isEmpty()) {
                dialog.dismiss()
                return
            }
            for (entry in entries) {
                val itemBinding = ItemHistoryBinding.inflate(
                    inflater,
                    sheetBinding.historyListContainer,
                    false,
                )
                itemBinding.historyFileName.text = entry.file
                itemBinding.historyPreview.text = entry.transcription
                itemBinding.historyTimestamp.text =
                    if (entry.timestamp > 0L) format.format(Date(entry.timestamp)) else ""

                itemBinding.root.setOnClickListener {
                    viewModel.showExternalResult(
                        transcript = entry.transcription,
                        translation = entry.translation.ifEmpty { null },
                        label = entry.file,
                    )
                    dialog.dismiss()
                }
                itemBinding.historyDeleteButton.setOnClickListener {
                    settings.removeHistory(entry)
                    val remaining = settings.history().asReversed()
                    populateItems(remaining)
                    showMessage(getString(R.string.history_item_deleted))
                }
                sheetBinding.historyListContainer.addView(itemBinding.root)
            }
        }

        populateItems(history)

        sheetBinding.clearAllButton.setOnClickListener {
            settings.clearHistory()
            dialog.dismiss()
            showMessage(getString(R.string.history_cleared))
        }

        dialog.setContentView(sheetBinding.root)
        dialog.show()
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.coordinator, message, Snackbar.LENGTH_SHORT).show()
    }

    companion object {
        /** Open with the Settings sheet focused on the API key field. */
        const val EXTRA_EDIT_KEYS = "edit_keys"
        const val EXTRA_TRANSCRIPT = "transcript"
        const val EXTRA_TRANSLATION = "translation"
    }
}
