package com.example.ime

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.WhisperKeyApp
import com.example.core.asr.AsrConfig
import com.example.core.asr.AsrMode
import com.example.core.asr.AsrState
import com.example.core.asr.EngineBackend
import com.example.core.asr.EngineProfile
import com.example.core.asr.HybridAsrEngine
import com.example.core.asr.PostProcessOptions
import com.example.core.asr.ProcessedOutput
import com.example.core.asr.SupportedLanguages
import com.example.core.asr.TextPostProcessor
import com.example.core.data.SnippetRuleEntity
import com.example.core.data.TranscriptEntity
import com.example.core.data.UserPreferences
import com.example.core.data.WhisperKeyRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * System-wide Input Method Editor for WhisperKey.
 * Uses native Android Views for instantaneous cold-start latency inside any app's text field,
 * while sharing the live Room database, DataStore preferences, and OnDeviceSpeechAsrEngine.
 */
class WhisperInputMethodService : InputMethodService() {

    companion object {
        const val EXTRA_REQUEST_MIC = "com.example.EXTRA_REQUEST_MIC"
    }

    // Obsidian Acoustic Palette matching Theme.kt
    private val bgCanvas = 0xFF0C0F14.toInt()
    private val bgSurface = 0xFF151B24.toInt()
    private val bgKey = 0xFF1D2532.toInt()
    private val bgKeySpecial = 0xFF141A23.toInt()
    private val strokeSubtle = 0xFF273142.toInt()
    private val accentMint = 0xFF22E3B6.toInt()
    private val accentCoral = 0xFFFF5A5F.toInt()
    private val accentAmber = 0xFFFFB547.toInt()
    private val textPrimary = 0xFFF2F5F9.toInt()
    private val textSecondary = 0xFF93A1B5.toInt()
    private val textDark = 0xFF07110E.toInt()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repeatHandler = Handler(Looper.getMainLooper())

    private lateinit var repository: WhisperKeyRepository
    private lateinit var asrEngine: HybridAsrEngine

    private var currentPrefs: UserPreferences = UserPreferences()
    private var enabledRules: List<SnippetRuleEntity> = emptyList()

    // View references
    private var rootLayout: LinearLayout? = null
    private var modeBadgeView: TextView? = null
    private var latencyBadgeView: TextView? = null
    private var langChipView: TextView? = null
    private var snippetsContainer: LinearLayout? = null
    private var snippetsScroll: HorizontalScrollView? = null
    private var voiceStageContainer: LinearLayout? = null
    private var permissionBanner: LinearLayout? = null
    private var statusHintView: TextView? = null
    private var partialPreviewView: TextView? = null
    private var waveformView: WaveformMeterView? = null
    private var micButton: FrameLayout? = null
    private var micLabelView: TextView? = null
    private var keyboardContainer: LinearLayout? = null
    private var enterActionButton: TextView? = null
    private var toggleKbButton: ImageButton? = null

    private var isKeyboardVisible = false
    private var isShifted = false
    private var isSymbolsMode = false
    private var isComposingActive = false
    private var needsSpaceBeforeSession = false
    private var currentEditorImeAction: Int = EditorInfo.IME_ACTION_DONE
    private var activePasswordField = false

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            performBackspace()
            repeatHandler.postDelayed(this, 65L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val appContainer = (application as WhisperKeyApp).container
        repository = appContainer.repository
        asrEngine = HybridAsrEngine(
            this,
            appContainer.tinyAsrModelManager,
            appContainer.sharedTinyAsrEngine
        )

        serviceScope.launch {
            repository.preferences.collectLatest { prefs ->
                currentPrefs = prefs
                updateLanguageBadge()
                asrEngine.configure(
                    backend = EngineBackend.fromId(prefs.engineBackendId),
                    tinyModelFileName = prefs.selectedTinyAsrModel.ifBlank { null },
                    languageTag = prefs.selectedLanguageTag
                )
            }
        }
        serviceScope.launch {
            repository.enabledRules.collectLatest { rules ->
                enabledRules = rules
                rebuildSnippetChips()
            }
        }
        serviceScope.launch {
            asrEngine.state.collectLatest { state ->
                renderAsrState(state)
            }
        }
        serviceScope.launch {
            asrEngine.capabilities.collectLatest { caps ->
                modeBadgeView?.text = when (caps.activeMode) {
                    AsrMode.TINY_ASR -> "TINYASR INT4"
                    AsrMode.ON_DEVICE -> "ON-DEVICE"
                    AsrMode.OFFLINE_PREFERRED -> "OFFLINE"
                    AsrMode.UNAVAILABLE -> "NO ASR"
                }
                modeBadgeView?.setTextColor(
                    when (caps.activeMode) {
                        AsrMode.TINY_ASR -> accentMint
                        AsrMode.ON_DEVICE -> accentMint
                        AsrMode.OFFLINE_PREFERRED -> accentAmber
                        AsrMode.UNAVAILABLE -> accentCoral
                    }
                )
            }
        }
    }

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgCanvas)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(8), dp(6), dp(8), dp(12))
        }

        root.addView(buildTopToolbar())
        root.addView(buildSnippetsStrip())
        root.addView(buildPermissionBanner())
        root.addView(buildVoiceStage())
        root.addView(buildCompactKeyboard())

        rootLayout = root
        refreshPermissionBanner()
        rebuildSnippetChips()
        updateLanguageBadge()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        isComposingActive = false
        val imeOptions = info?.imeOptions ?: 0
        currentEditorImeAction = imeOptions and EditorInfo.IME_MASK_ACTION
        updateEnterKeyLabel()

        val inputType = info?.inputType ?: 0
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val cls = inputType and InputType.TYPE_MASK_CLASS
        activePasswordField = (cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)

        refreshPermissionBanner()
        // Auto-open compact keyboard for password fields; voice stage for normal text fields
        setCompactKeyboardMode(activePasswordField)
        if (!restarting) {
            asrEngine.refreshCapabilities(currentPrefs.selectedLanguageTag)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        repeatHandler.removeCallbacks(backspaceRepeatRunnable)
        val ic = currentInputConnection
        if (isComposingActive) {
            ic?.finishComposingText()
            isComposingActive = false
        }
        if (asrEngine.state.value is AsrState.Listening || asrEngine.state.value is AsrState.Initializing) {
            asrEngine.cancel()
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        repeatHandler.removeCallbacks(backspaceRepeatRunnable)
        asrEngine.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildTopToolbar(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            )
            setPadding(dp(4), 0, dp(2), 0)

            val brandDot = View(this@WhisperInputMethodService).apply {
                background = roundedDrawable(accentMint, dp(4))
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    marginEnd = dp(6)
                }
            }
            addView(brandDot)

            val modeBadge = TextView(this@WhisperInputMethodService).apply {
                text = "ON-DEVICE"
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(accentMint)
                letterSpacing = 0.08f
                background = roundedDrawable(bgSurface, dp(8), strokeSubtle)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
            }
            modeBadgeView = modeBadge
            addView(modeBadge)

            val latencyBadge = TextView(this@WhisperInputMethodService).apply {
                text = "READY"
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(textSecondary)
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            latencyBadgeView = latencyBadge
            addView(latencyBadge)

            // Spacer
            addView(View(this@WhisperInputMethodService).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            })

            // Language pill (cycles quick languages)
            val langChip = TextView(this@WhisperInputMethodService).apply {
                text = SupportedLanguages.byTag(currentPrefs.selectedLanguageTag).shortCode
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(textPrimary)
                gravity = Gravity.CENTER
                minWidth = dp(48)
                minHeight = dp(48)
                background = rippleRoundedDrawable(Color.TRANSPARENT, dp(10))
                setOnClickListener {
                    haptic()
                    cycleLanguage()
                }
            }
            langChipView = langChip
            addView(langChip)

            val kbBtn = ImageButton(this@WhisperInputMethodService).apply {
                setImageResource(android.R.drawable.ic_menu_edit)
                imageTintList = ColorStateList.valueOf(textPrimary)
                contentDescription = getString(R.string.cd_toggle_qwerty)
                background = rippleRoundedDrawable(Color.TRANSPARENT, dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener {
                    haptic()
                    setCompactKeyboardMode(!isKeyboardVisible)
                }
            }
            toggleKbButton = kbBtn
            addView(kbBtn)

            val switchBtn = ImageButton(this@WhisperInputMethodService).apply {
                setImageResource(android.R.drawable.ic_menu_sort_by_size)
                imageTintList = ColorStateList.valueOf(textSecondary)
                contentDescription = getString(R.string.cd_switch_keyboard)
                background = rippleRoundedDrawable(Color.TRANSPARENT, dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener {
                    haptic()
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showInputMethodPicker()
                }
            }
            addView(switchBtn)

            val closeBtn = ImageButton(this@WhisperInputMethodService).apply {
                setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                imageTintList = ColorStateList.valueOf(textSecondary)
                contentDescription = getString(R.string.cd_close_ime)
                background = rippleRoundedDrawable(Color.TRANSPARENT, dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener {
                    haptic()
                    requestHideSelf(0)
                }
            }
            addView(closeBtn)
        }
    }

    private fun buildSnippetsStrip(): HorizontalScrollView {
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), 0)
        }
        scroll.addView(row)
        snippetsScroll = scroll
        snippetsContainer = row
        return scroll
    }

    private fun rebuildSnippetChips() {
        val row = snippetsContainer ?: return
        row.removeAllViews()
        if (enabledRules.isEmpty()) {
            snippetsScroll?.visibility = View.GONE
            return
        }
        snippetsScroll?.visibility = View.VISIBLE
        for (rule in enabledRules.take(10)) {
            val chip = TextView(this).apply {
                text = rule.spokenTrigger
                textSize = 12f
                setTextColor(textPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                minHeight = dp(36)
                background = rippleRoundedDrawable(bgSurface, dp(18), strokeSubtle)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(48)
                ).apply {
                    marginEnd = dp(6)
                    topMargin = dp(0)
                }
                setOnClickListener {
                    haptic()
                    commitWithSmartSpacing(rule.replacement)
                    serviceScope.launch { repository.recordRuleUse(rule.id) }
                }
            }
            row.addView(chip)
        }
    }

    private fun buildPermissionBanner(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(0xFF28171B.toInt(), dp(14), accentCoral)
            setPadding(dp(12), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            visibility = View.GONE

            val label = TextView(this@WhisperInputMethodService).apply {
                text = "Mic permission required for local voice input"
                textSize = 12f
                setTextColor(textPrimary)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            addView(label)

            val grantBtn = TextView(this@WhisperInputMethodService).apply {
                text = "Grant"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(textDark)
                gravity = Gravity.CENTER
                minHeight = dp(48)
                minWidth = dp(68)
                background = rippleRoundedDrawable(accentMint, dp(10))
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener {
                    val launch = Intent(this@WhisperInputMethodService, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra(EXTRA_REQUEST_MIC, true)
                    }
                    runCatching { startActivity(launch) }
                }
            }
            addView(grantBtn)
            permissionBanner = this
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildVoiceStage(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = roundedDrawable(bgSurface, dp(18), strokeSubtle)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            // Live partial / status preview line
            val preview = TextView(this@WhisperInputMethodService).apply {
                text = "Tap the orb and speak into any text field"
                textSize = 13f
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.START
                setPadding(dp(6), dp(2), dp(6), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            partialPreviewView = preview
            addView(preview)

            // Waveform + Central Mic Orb + Status
            val orbRow = LinearLayout(this@WhisperInputMethodService).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(84)
                )
            }

            val waveLeft = WaveformMeterView(this@WhisperInputMethodService).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                    marginEnd = dp(10)
                }
            }
            waveformView = waveLeft
            orbRow.addView(waveLeft)

            val orb = FrameLayout(this@WhisperInputMethodService).apply {
                layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
                background = rippleRoundedDrawable(accentMint, dp(36))
                contentDescription = getString(R.string.cd_dictate_button)

                val innerLabel = TextView(this@WhisperInputMethodService).apply {
                    text = "SPEAK"
                    textSize = 11f
                    typeface = Typeface.MONOSPACE
                    letterSpacing = 0.08f
                    setTextColor(textDark)
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                micLabelView = innerLabel
                addView(innerLabel)

                setOnTouchListener { _, event ->
                    if (currentPrefs.holdToTalkMode) {
                        when (event.action) {
                            MotionEvent.ACTION_DOWN -> {
                                haptic()
                                startDictation()
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                stopDictation()
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
                setOnClickListener {
                    if (!currentPrefs.holdToTalkMode) {
                        haptic()
                        toggleDictation()
                    }
                }
            }
            micButton = orb
            orbRow.addView(orb)

            val hint = TextView(this@WhisperInputMethodService).apply {
                text = "TAP TO\nSPEAK"
                textSize = 10f
                typeface = Typeface.MONOSPACE
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(10)
                }
            }
            statusHintView = hint
            orbRow.addView(hint)

            addView(orbRow)

            // Bottom quick action & punctuation row
            val utilityRow = LinearLayout(this@WhisperInputMethodService).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(50)
                ).apply { topMargin = dp(8) }
            }

            listOf(".", ",", "?", "!").forEach { symbol ->
                utilityRow.addView(buildKeyButton(symbol, bgKey, textPrimary, weight = 0.85f) {
                    commitTextDirect(symbol)
                })
            }

            utilityRow.addView(buildKeyButton("SPACE", bgKey, textSecondary, weight = 2.0f) {
                commitTextDirect(" ")
            })

            utilityRow.addView(buildBackspaceButton(weight = 1.15f))

            val actionBtn = buildKeyButton("↵", accentMint, textDark, weight = 1.25f) {
                performEditorActionOrNewline()
            }
            enterActionButton = actionBtn
            utilityRow.addView(actionBtn)

            addView(utilityRow)
            voiceStageContainer = this
        }
    }

    private fun buildCompactKeyboard(): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            visibility = View.GONE
        }
        keyboardContainer = container
        rebuildKeyboardRows()
        return container
    }

    private fun rebuildKeyboardRows() {
        val container = keyboardContainer ?: return
        container.removeAllViews()

        val rows: List<List<String>> = if (isSymbolsMode) {
            listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/"),
                listOf("=", "*", "\"", "'", ":", ";", "!", "?")
            )
        } else {
            val base = listOf(
                listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
                listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
                listOf("z", "x", "c", "v", "b", "n", "m")
            )
            if (isShifted) base.map { row -> row.map { it.uppercase() } } else base
        }

        rows.forEachIndexed { rowIndex, keys ->
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(50)
                ).apply { bottomMargin = dp(4) }
            }

            if (rowIndex == 2 && !isSymbolsMode) {
                rowLayout.addView(
                    buildKeyButton(
                        if (isShifted) "⇧" else "⇪",
                        if (isShifted) accentMint else bgKeySpecial,
                        if (isShifted) textDark else textPrimary,
                        weight = 1.4f
                    ) {
                        isShifted = !isShifted
                        rebuildKeyboardRows()
                    }
                )
            }

            keys.forEach { key ->
                rowLayout.addView(buildKeyButton(key, bgKey, textPrimary, weight = 1f) {
                    commitTextDirect(key)
                    if (isShifted) {
                        isShifted = false
                        rebuildKeyboardRows()
                    }
                })
            }

            if (rowIndex == 2) {
                rowLayout.addView(buildBackspaceButton(weight = 1.4f))
            }

            container.addView(rowLayout)
        }

        // Bottom row: ?123 | Voice | Space | . | Enter
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(50)
            )
        }
        bottomRow.addView(
            buildKeyButton(if (isSymbolsMode) "ABC" else "?123", bgKeySpecial, textPrimary, weight = 1.3f) {
                isSymbolsMode = !isSymbolsMode
                rebuildKeyboardRows()
            }
        )
        bottomRow.addView(
            buildKeyButton("MIC", accentMint, textDark, weight = 1.35f) {
                setCompactKeyboardMode(false)
                startDictation()
            }
        )
        bottomRow.addView(buildKeyButton("space", bgKey, textSecondary, weight = 3.2f) {
            commitTextDirect(" ")
        })
        bottomRow.addView(buildKeyButton(".", bgKey, textPrimary, weight = 0.85f) {
            commitTextDirect(".")
        })
        bottomRow.addView(buildKeyButton(getEditorActionShortLabel(), accentMint, textDark, weight = 1.4f) {
            performEditorActionOrNewline()
        })

        container.addView(bottomRow)
    }

    private fun buildKeyButton(
        label: String,
        bgColor: Int,
        fgColor: Int,
        weight: Float,
        onTap: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            textSize = if (label.length > 2) 11f else 17f
            typeface = if (label.length > 2) Typeface.MONOSPACE else Typeface.DEFAULT_BOLD
            setTextColor(fgColor)
            gravity = Gravity.CENTER
            background = rippleRoundedDrawable(bgColor, dp(10), strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), weight).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            setOnClickListener {
                haptic()
                onTap()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildBackspaceButton(weight: Float): TextView {
        return TextView(this).apply {
            text = "⌫"
            textSize = 18f
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            contentDescription = getString(R.string.cd_backspace)
            background = rippleRoundedDrawable(bgKeySpecial, dp(10), strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), weight).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            setOnTouchListener { v, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        haptic()
                        performBackspace()
                        repeatHandler.postDelayed(backspaceRepeatRunnable, 360L)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        repeatHandler.removeCallbacks(backspaceRepeatRunnable)
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun setCompactKeyboardMode(showKeyboard: Boolean) {
        isKeyboardVisible = showKeyboard
        voiceStageContainer?.visibility = if (showKeyboard) View.GONE else View.VISIBLE
        keyboardContainer?.visibility = if (showKeyboard) View.VISIBLE else View.GONE
        toggleKbButton?.imageTintList = ColorStateList.valueOf(if (showKeyboard) accentMint else textPrimary)
    }

    private fun refreshPermissionBanner() {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        permissionBanner?.visibility = if (hasMic) View.GONE else View.VISIBLE
    }

    private fun updateLanguageBadge() {
        val option = SupportedLanguages.byTag(currentPrefs.selectedLanguageTag)
        langChipView?.text = option.shortCode
    }

    private fun cycleLanguage() {
        val list = SupportedLanguages.all
        val currentIdx = list.indexOfFirst { it.tag == currentPrefs.selectedLanguageTag }.coerceAtLeast(0)
        val next = list[(currentIdx + 1) % list.size]
        serviceScope.launch {
            repository.preferencesRepository.setLanguageTag(next.tag)
        }
    }

    private fun toggleDictation() {
        when (asrEngine.state.value) {
            is AsrState.Listening, is AsrState.Initializing -> stopDictation()
            else -> startDictation()
        }
    }

    private fun startDictation() {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            refreshPermissionBanner()
            partialPreviewView?.text = "Grant microphone access to dictate offline"
            return
        }
        val ic = currentInputConnection
        val charBefore = ic?.getTextBeforeCursor(1, 0)?.firstOrNull()
        needsSpaceBeforeSession = currentPrefs.autoSpaceBetweenDictations &&
            TextPostProcessor.shouldPrependSpace(charBefore)
        val config = AsrConfig(
            languageTag = currentPrefs.selectedLanguageTag,
            profile = EngineProfile.fromId(currentPrefs.preferredProfileId),
            preferOffline = true,
            enablePartialResults = true
        )
        asrEngine.startListening(config)
    }

    private fun stopDictation() {
        asrEngine.stopListening()
    }

    private fun renderAsrState(state: AsrState) {
        val ic = currentInputConnection
        when (state) {
            AsrState.Idle -> {
                micButton?.background = rippleRoundedDrawable(accentMint, dp(36))
                micLabelView?.text = "SPEAK"
                micLabelView?.setTextColor(textDark)
                waveformView?.resetIdle()
                statusHintView?.text = if (currentPrefs.holdToTalkMode) "HOLD TO\nSPEAK" else "TAP TO\nSPEAK"
                partialPreviewView?.setTextColor(textSecondary)
                partialPreviewView?.text = "Ready for instant offline dictation"
            }

            AsrState.Initializing -> {
                micButton?.background = rippleRoundedDrawable(accentAmber, dp(36))
                micLabelView?.text = "..."
                micLabelView?.setTextColor(textDark)
                statusHintView?.text = "STARTING\nMIC"
                partialPreviewView?.text = "Opening local audio stream..."
            }

            is AsrState.Listening -> {
                micButton?.background = rippleRoundedDrawable(accentCoral, dp(36))
                micLabelView?.text = "STOP"
                micLabelView?.setTextColor(Color.WHITE)
                waveformView?.updateEnergy(state.rmsLevel, active = true, color = accentCoral)
                statusHintView?.text = "LIVE\n${(state.elapsedMs / 1000f).formatOneDecimal()}s"
                if (state.firstPartialMs != null) {
                    latencyBadgeView?.text = "${state.firstPartialMs}ms"
                    latencyBadgeView?.setTextColor(accentMint)
                }
                if (state.partialText.isNotBlank()) {
                    val processed = TextPostProcessor.process(
                        rawText = state.partialText,
                        options = currentPostOptions(),
                        rules = enabledRules,
                        isFinal = false
                    )
                    if (processed is ProcessedOutput.Text) {
                        partialPreviewView?.setTextColor(textPrimary)
                        partialPreviewView?.text = processed.value
                        ic?.setComposingText(processed.value, 1)
                        isComposingActive = true
                    }
                } else {
                    partialPreviewView?.setTextColor(accentMint)
                    partialPreviewView?.text = "Listening..."
                }
            }

            AsrState.Processing -> {
                micButton?.background = rippleRoundedDrawable(accentAmber, dp(36))
                micLabelView?.text = "SYNC"
                micLabelView?.setTextColor(textDark)
                waveformView?.updateEnergy(0.2f, active = true, color = accentAmber)
                statusHintView?.text = "FINALIZING"
            }

            is AsrState.FinalResult -> {
                micButton?.background = rippleRoundedDrawable(accentMint, dp(36))
                micLabelView?.text = "SPEAK"
                micLabelView?.setTextColor(textDark)
                waveformView?.resetIdle()
                val latencyText = state.firstPartialMs?.let { "${it}ms" } ?: "${state.durationMs}ms"
                latencyBadgeView?.text = latencyText
                latencyBadgeView?.setTextColor(accentMint)
                statusHintView?.text = "INSERTED"

                val processed = TextPostProcessor.process(
                    rawText = state.rawText,
                    options = currentPostOptions(),
                    rules = enabledRules,
                    isFinal = true
                )

                when (processed) {
                    is ProcessedOutput.Text -> {
                        if (processed.value.isNotEmpty()) {
                            isComposingActive = false
                            val prefix = if (needsSpaceBeforeSession && processed.value.first().isLetterOrDigit()) " " else ""
                            commitTextDirect(prefix + processed.value)
                            needsSpaceBeforeSession = false
                            partialPreviewView?.setTextColor(textPrimary)
                            partialPreviewView?.text = "Inserted: ${processed.value}"

                            if (currentPrefs.saveTranscriptHistory) {
                                serviceScope.launch {
                                    repository.saveTranscript(
                                        TranscriptEntity(
                                            rawText = state.rawText,
                                            processedText = processed.value,
                                            durationMs = state.durationMs,
                                            firstTokenMs = state.firstPartialMs,
                                            engineMode = state.mode.label,
                                            languageTag = currentPrefs.selectedLanguageTag,
                                            wordCount = TextPostProcessor.countWords(processed.value),
                                            source = "IME"
                                        )
                                    )
                                }
                            }
                        }
                    }

                    ProcessedOutput.DeleteLastWord -> {
                        if (isComposingActive) {
                            ic?.commitText("", 1)
                            isComposingActive = false
                        }
                        deleteLastWord()
                        partialPreviewView?.text = "Deleted last word"
                    }

                    ProcessedOutput.ClearField -> {
                        if (isComposingActive) {
                            ic?.commitText("", 1)
                            isComposingActive = false
                        }
                        clearCurrentField()
                        partialPreviewView?.text = "Cleared field"
                    }
                }
            }

            is AsrState.Error -> {
                if (isComposingActive) {
                    ic?.finishComposingText()
                    isComposingActive = false
                }
                micButton?.background = rippleRoundedDrawable(accentMint, dp(36))
                micLabelView?.text = "SPEAK"
                micLabelView?.setTextColor(textDark)
                waveformView?.resetIdle()
                statusHintView?.text = "RETRY"
                partialPreviewView?.setTextColor(accentCoral)
                partialPreviewView?.text = state.message
            }
        }
    }

    private fun currentPostOptions(): PostProcessOptions = PostProcessOptions(
        autoCapitalize = currentPrefs.autoCapitalize,
        removeFillerWords = currentPrefs.removeFillerWords,
        spokenPunctuation = currentPrefs.spokenPunctuation,
        autoSpaceBetweenDictations = currentPrefs.autoSpaceBetweenDictations
    )

    private fun commitWithSmartSpacing(text: String) {
        val ic = currentInputConnection ?: return
        if (currentPrefs.autoSpaceBetweenDictations && text.isNotEmpty() && text.first().isLetterOrDigit()) {
            val before = ic.getTextBeforeCursor(1, 0)?.firstOrNull()
            if (TextPostProcessor.shouldPrependSpace(before)) {
                ic.commitText(" $text", 1)
                return
            }
        }
        ic.commitText(text, 1)
    }

    private fun commitTextDirect(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun performBackspace() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun deleteLastWord() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        if (before.isEmpty()) return
        val trimmed = before.trimEnd()
        val lastSpace = trimmed.lastIndexOf(' ')
        val countToDelete = if (lastSpace >= 0) before.length - lastSpace - 1 else before.length
        if (countToDelete > 0) {
            ic.deleteSurroundingText(countToDelete, 0)
        }
    }

    private fun clearCurrentField() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(5000, 0)?.length ?: 0
        val after = ic.getTextAfterCursor(5000, 0)?.length ?: 0
        if (before > 0 || after > 0) {
            ic.deleteSurroundingText(before, after)
        }
    }

    private fun performEditorActionOrNewline() {
        val ic = currentInputConnection ?: return
        if (currentEditorImeAction != EditorInfo.IME_ACTION_NONE &&
            currentEditorImeAction != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            ic.performEditorAction(currentEditorImeAction)
        } else {
            ic.commitText("\n", 1)
        }
    }

    private fun getEditorActionShortLabel(): String = when (currentEditorImeAction) {
        EditorInfo.IME_ACTION_SEARCH -> "SRCH"
        EditorInfo.IME_ACTION_SEND -> "SEND"
        EditorInfo.IME_ACTION_GO -> "GO"
        EditorInfo.IME_ACTION_NEXT -> "NEXT"
        EditorInfo.IME_ACTION_DONE -> "DONE"
        else -> "↵"
    }

    private fun updateEnterKeyLabel() {
        enterActionButton?.text = getEditorActionShortLabel()
    }

    private fun haptic() {
        if (!currentPrefs.hapticFeedback) return
        val view = rootLayout ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    private fun roundedDrawable(fill: Int, radiusPx: Int, strokeColor: Int? = null): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(fill)
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }
    }

    private fun rippleRoundedDrawable(fill: Int, radiusPx: Int, strokeColor: Int? = null): RippleDrawable {
        val content = roundedDrawable(fill, radiusPx, strokeColor)
        val mask = roundedDrawable(Color.WHITE, radiusPx)
        return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, mask)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    private fun Float.formatOneDecimal(): String = String.format("%.1f", this)
}
