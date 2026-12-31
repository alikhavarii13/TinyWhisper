package com.example.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.WhisperKeyApp
import com.example.core.asr.AsrConfig
import com.example.core.asr.AsrState
import com.example.core.asr.EngineBackend
import com.example.core.asr.EngineProfile
import com.example.core.asr.HybridAsrEngine
import com.example.core.asr.PostProcessOptions
import com.example.core.asr.ProcessedOutput
import com.example.core.asr.TextPostProcessor
import com.example.core.data.SnippetRuleEntity
import com.example.core.data.TranscriptEntity
import com.example.core.data.UserPreferences
import com.example.ime.WaveformMeterView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Wispr Flow-style floating voice dictation icon powered by WhisperKey's shared offline
 * TinyASR engine. Floats over any app without replacing the user's keyboard.
 *
 * - Tap the bubble to start/stop offline dictation.
 * - Drag to reposition anywhere; snaps cleanly to the nearest screen edge.
 * - Drag onto the bottom dismiss target (or tap Hide in the notification) to close.
 * - Inserts dictated text straight into the focused input field when the optional
 *   [WhisperAccessibilityService] is enabled, otherwise copies to clipboard with a clear cue.
 */
class FloatingBubbleService : Service() {

    companion object {
        const val ACTION_START = "com.example.overlay.ACTION_START"
        const val ACTION_STOP = "com.example.overlay.ACTION_STOP"
        const val ACTION_TOGGLE = "com.example.overlay.ACTION_TOGGLE"

        private const val CHANNEL_ID = "whisperkey_floating_bubble"
        private const val NOTIFICATION_ID = 4102

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var asrEngine: HybridAsrEngine
    private var latestPrefs = UserPreferences()
    private var latestRules: List<SnippetRuleEntity> = emptyList()

    private var rootView: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var dismissView: FrameLayout? = null
    private var dismissParams: WindowManager.LayoutParams? = null

    private var compactBubble: FrameLayout? = null
    private var expandedPill: LinearLayout? = null
    private var pillIcon: ImageView? = null
    private var pillWaveform: WaveformMeterView? = null
    private var pillText: TextView? = null
    private var toastPill: TextView? = null

    @Volatile
    private var bubbleOwnsSession = false
    private var lastHandledTimestamp = 0L
    private var snapAnimator: ValueAnimator? = null
    private var isOverDismissTarget = false

    private val collapseRunnable = Runnable { showCompactState() }

    private val accentTeal = 0xFF22E3B6.toInt()
    private val bgObsidian = 0xF211151B.toInt()
    private val dangerCoral = 0xFFFF5A5F.toInt()
    private val textPrimary = 0xFFF2F5F9.toInt()
    private val textMuted = 0xFFB7C3D4.toInt()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val container = (application as WhisperKeyApp).container
        asrEngine = HybridAsrEngine(this, container.tinyAsrModelManager, container.sharedTinyAsrEngine)

        createNotificationChannel()
        promoteForeground(withMic = false)

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        _isRunning.value = true
        buildAndAttachOverlay()

        serviceScope.launch {
            container.repository.preferences.collectLatest { prefs ->
                latestPrefs = prefs
                asrEngine.configure(
                    backend = EngineBackend.fromId(prefs.engineBackendId),
                    tinyModelFileName = prefs.selectedTinyAsrModel.ifBlank { null },
                    languageTag = prefs.selectedLanguageTag
                )
            }
        }
        serviceScope.launch {
            container.repository.rules.collectLatest { list ->
                latestRules = list
            }
        }
        serviceScope.launch {
            asrEngine.state.collectLatest { state ->
                if (bubbleOwnsSession) {
                    handleAsrState(state)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                cancelActiveSession()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> {
                if (bubbleOwnsSession) stopDictation() else startDictation()
            }
            else -> {
                promoteForeground(withMic = bubbleOwnsSession)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(collapseRunnable)
        snapAnimator?.cancel()
        cancelActiveSession()
        removeOverlays()
        asrEngine.release()
        serviceScope.cancel()
        _isRunning.value = false
        super.onDestroy()
    }

    private fun promoteForeground(withMic: Boolean) {
        val notification = buildNotification(recording = withMic)
        val specialUseType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        val targetType = if (withMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or specialUseType
        } else {
            specialUseType
        }

        val ok = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, targetType)
        }.isSuccess

        if (!ok && withMic) {
            // Fallback cleanly if OS blocks microphone FGS upgrade
            runCatching {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, specialUseType)
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_bubble),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_bubble_desc)
                setShowBadge(false)
            }
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(recording: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val hideIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, FloatingBubbleService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_float_mic)
            .setContentTitle(if (recording) "WhisperKey is listening…" else "WhisperKey floating icon active")
            .setContentText(
                if (recording) "Tap the floating pill to finish dictating"
                else "Tap the floating mic over any app to dictate offline"
            )
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .addAction(R.drawable.ic_float_close, "Hide", hideIntent)
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildAndAttachOverlay() {
        val density = resources.displayMetrics.density
        val bubbleSize = dp(56)
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val root = FrameLayout(this)

        // 1. Compact circular floating icon (idle state)
        val bubble = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(bgObsidian)
                setStroke((1.75f * density).toInt(), accentTeal)
            }
            elevation = 10f * density
            contentDescription = getString(R.string.cd_dictate_button)

            val icon = ImageView(this@FloatingBubbleService).apply {
                setImageResource(R.drawable.ic_float_mic)
                setColorFilter(accentTeal)
            }
            addView(
                icon,
                FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
            )
        }
        compactBubble = bubble
        root.addView(bubble, FrameLayout.LayoutParams(bubbleSize, bubbleSize))

        // 2. Expanded floating pill (recording / processing state)
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(bgObsidian)
                setStroke((1.75f * density).toInt(), accentTeal)
            }
            elevation = 12f * density
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        val orbBtn = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accentTeal)
            }
            setOnClickListener {
                performHaptic()
                if (bubbleOwnsSession) stopDictation() else startDictation()
            }
            contentDescription = getString(R.string.cd_dictate_button)
        }
        val orbIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_float_stop)
            setColorFilter(0xFF0C0F14.toInt())
        }
        pillIcon = orbIcon
        orbBtn.addView(orbIcon, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        pill.addView(orbBtn, LinearLayout.LayoutParams(dp(42), dp(42)))

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(8), 0)
        }
        val meter = WaveformMeterView(this)
        pillWaveform = meter
        centerCol.addView(meter, LinearLayout.LayoutParams(dp(138), dp(22)))

        val label = TextView(this).apply {
            text = "Listening…"
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        }
        pillText = label
        centerCol.addView(label, LinearLayout.LayoutParams(dp(168), LinearLayout.LayoutParams.WRAP_CONTENT))
        pill.addView(centerCol, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val cancelBtn = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x33FFFFFF)
            }
            setOnClickListener {
                performHaptic()
                cancelActiveSession()
                showCompactState()
            }
            contentDescription = getString(R.string.action_cancel)
        }
        val closeIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_float_close)
            setColorFilter(textMuted)
        }
        cancelBtn.addView(closeIcon, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        pill.addView(cancelBtn, LinearLayout.LayoutParams(dp(34), dp(34)))

        expandedPill = pill
        root.addView(pill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, dp(54)))

        // 3. Transient confirmation toast pill ("Inserted ✓" / "Copied ✓")
        val statusPill = TextView(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(bgObsidian)
                setStroke((1.5f * density).toInt(), accentTeal)
            }
            elevation = 12f * density
        }
        toastPill = statusPill
        root.addView(statusPill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenW - bubbleSize - dp(12)
            y = (screenH * 0.42f).toInt()
        }

        // Bottom-center drag-to-dismiss target
        val dismissTarget = FrameLayout(this).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xDD1A1F28.toInt())
                setStroke((2f * density).toInt(), dangerCoral)
            }
            elevation = 12f * density
            val xIcon = ImageView(this@FloatingBubbleService).apply {
                setImageResource(R.drawable.ic_float_close)
                setColorFilter(dangerCoral)
            }
            addView(xIcon, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        }
        val dSize = dp(60)
        val dlp = WindowManager.LayoutParams(
            dSize,
            dSize,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(40)
        }

        // Touch handler for dragging + edge snapping + tap-to-dictate
        bubble.setOnTouchListener(createDragTouchListener(lp, bubbleSize, screenW, screenH))

        rootView = root
        params = lp
        dismissView = dismissTarget
        dismissParams = dlp

        runCatching {
            windowManager.addView(dismissTarget, dlp)
            windowManager.addView(root, lp)
        }.onFailure {
            stopSelf()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createDragTouchListener(
        lp: WindowManager.LayoutParams,
        bubbleSize: Int,
        screenW: Int,
        screenH: Int
    ): View.OnTouchListener {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var dragging = false
        val touchSlop = dp(8)

        return View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    initialX = lp.x
                    initialY = lp.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        dismissView?.visibility = View.VISIBLE
                    }
                    if (dragging) {
                        lp.x = (initialX + dx).coerceIn(0, (screenW - bubbleSize).coerceAtLeast(0))
                        lp.y = (initialY + dy).coerceIn(dp(24), (screenH - bubbleSize - dp(24)).coerceAtLeast(dp(24)))
                        runCatching { windowManager.updateViewLayout(rootView, lp) }

                        val centerDistX = abs((lp.x + bubbleSize / 2) - screenW / 2)
                        val nearBottom = (lp.y + bubbleSize) > (screenH - dp(128))
                        val nowOver = nearBottom && centerDistX < dp(72)
                        if (nowOver != isOverDismissTarget) {
                            isOverDismissTarget = nowOver
                            dismissView?.scaleX = if (nowOver) 1.2f else 1f
                            dismissView?.scaleY = if (nowOver) 1.2f else 1f
                            if (nowOver) performHaptic()
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dismissView?.visibility = View.GONE
                    dismissView?.scaleX = 1f
                    dismissView?.scaleY = 1f
                    if (dragging) {
                        if (isOverDismissTarget) {
                            isOverDismissTarget = false
                            performHaptic()
                            stopSelf()
                        } else {
                            snapToEdge(lp, bubbleSize, screenW)
                        }
                    } else {
                        performHaptic()
                        if (bubbleOwnsSession) stopDictation() else startDictation()
                    }
                    dragging = false
                    true
                }

                else -> false
            }
        }
    }

    private fun snapToEdge(lp: WindowManager.LayoutParams, bubbleSize: Int, screenW: Int) {
        val margin = dp(10)
        val targetX = if (lp.x + bubbleSize / 2 < screenW / 2) {
            margin
        } else {
            (screenW - bubbleSize - margin).coerceAtLeast(margin)
        }
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(lp.x, targetX).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                lp.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(rootView, lp) }
            }
            start()
        }
    }

    private fun startDictation() {
        handler.removeCallbacks(collapseRunnable)
        bubbleOwnsSession = true
        promoteForeground(withMic = true)
        showExpandedState("Starting TinyASR…", active = true)

        val config = AsrConfig(
            languageTag = latestPrefs.selectedLanguageTag,
            profile = EngineProfile.fromId(latestPrefs.preferredProfileId),
            preferOffline = true,
            enablePartialResults = true
        )
        asrEngine.startListening(config)
    }

    private fun stopDictation() {
        asrEngine.stopListening()
        pillText?.text = "Finishing…"
        pillWaveform?.updateEnergy(0.25f, active = true, color = 0xFFFFB547.toInt())
    }

    private fun cancelActiveSession() {
        if (bubbleOwnsSession) {
            bubbleOwnsSession = false
            asrEngine.cancel()
            promoteForeground(withMic = false)
        }
    }

    private fun handleAsrState(state: AsrState) {
        when (state) {
            is AsrState.Initializing -> {
                showExpandedState("Starting mic…", active = true)
            }

            is AsrState.Listening -> {
                val preview = state.partialText.trim().ifEmpty { "Listening… tap stop when done" }
                showExpandedState(preview, active = true)
                pillWaveform?.updateEnergy(state.rmsLevel, active = true, color = accentTeal)
            }

            is AsrState.Processing -> {
                showExpandedState("Processing…", active = true)
                pillWaveform?.updateEnergy(0.2f, active = true, color = 0xFFFFB547.toInt())
            }

            is AsrState.FinalResult -> {
                if (state.timestampMs == lastHandledTimestamp) return
                lastHandledTimestamp = state.timestampMs
                bubbleOwnsSession = false
                promoteForeground(withMic = false)

                val options = PostProcessOptions(
                    autoCapitalize = latestPrefs.autoCapitalize,
                    removeFillerWords = latestPrefs.removeFillerWords,
                    spokenPunctuation = latestPrefs.spokenPunctuation,
                    autoSpaceBetweenDictations = latestPrefs.autoSpaceBetweenDictations
                )
                val enabledRules = latestRules.filter { it.isEnabled }
                val processed = TextPostProcessor.process(state.rawText, options, enabledRules, isFinal = true)

                when (processed) {
                    is ProcessedOutput.Text -> {
                        val finalText = processed.value.trim()
                        if (finalText.isEmpty()) {
                            showToastState("No speech detected", isError = true)
                            return
                        }

                        // Try direct insertion into focused text field without replacing keyboard
                        val inserted = WhisperAccessibilityService.insertTextIntoFocusedField(
                            context = this,
                            text = finalText,
                            autoSpace = latestPrefs.autoSpaceBetweenDictations
                        )

                        if (inserted) {
                            showToastState("Inserted ✓", isError = false)
                        } else {
                            // Always copy to clipboard as an effortless fallback
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("WhisperKey", finalText))
                            val hint = if (WhisperAccessibilityService.isConnected()) {
                                "Copied (tap a text field)"
                            } else {
                                "Copied ✓ — paste anywhere"
                            }
                            showToastState(hint, isError = false)
                        }

                        if (latestPrefs.saveTranscriptHistory) {
                            val container = (application as WhisperKeyApp).container
                            serviceScope.launch {
                                container.repository.saveTranscript(
                                    TranscriptEntity(
                                        rawText = state.rawText,
                                        processedText = finalText,
                                        durationMs = state.durationMs,
                                        firstTokenMs = state.firstPartialMs,
                                        engineMode = state.mode.label,
                                        languageTag = latestPrefs.selectedLanguageTag,
                                        wordCount = TextPostProcessor.countWords(finalText),
                                        source = "FLOAT"
                                    )
                                )
                            }
                        }
                    }

                    ProcessedOutput.DeleteLastWord -> {
                        showToastState("Voice command skipped", isError = false)
                    }

                    ProcessedOutput.ClearField -> {
                        showToastState("Voice command skipped", isError = false)
                    }
                }
            }

            is AsrState.Error -> {
                bubbleOwnsSession = false
                promoteForeground(withMic = false)
                showToastState(state.message.take(48), isError = true)
            }

            AsrState.Idle -> Unit
        }
    }

    private fun showExpandedState(text: String, active: Boolean) {
        compactBubble?.visibility = View.GONE
        toastPill?.visibility = View.GONE
        expandedPill?.visibility = View.VISIBLE
        pillText?.text = text
        pillIcon?.setImageResource(if (active) R.drawable.ic_float_stop else R.drawable.ic_float_mic)
        clampOverlayPositionToScreen()
    }

    private fun showToastState(message: String, isError: Boolean) {
        handler.removeCallbacks(collapseRunnable)
        compactBubble?.visibility = View.GONE
        expandedPill?.visibility = View.GONE
        toastPill?.apply {
            text = message
            setTextColor(if (isError) dangerCoral else Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(bgObsidian)
                setStroke((1.5f * resources.displayMetrics.density).toInt(), if (isError) dangerCoral else accentTeal)
            }
            visibility = View.VISIBLE
        }
        clampOverlayPositionToScreen()
        handler.postDelayed(collapseRunnable, 1_900L)
    }

    private fun showCompactState() {
        expandedPill?.visibility = View.GONE
        toastPill?.visibility = View.GONE
        compactBubble?.visibility = View.VISIBLE
        pillWaveform?.resetIdle()
        val lp = params ?: return
        snapToEdge(lp, dp(56), resources.displayMetrics.widthPixels)
    }

    private fun clampOverlayPositionToScreen() {
        val lp = params ?: return
        val root = rootView ?: return
        val screenW = resources.displayMetrics.widthPixels
        root.post {
            val w = root.width.coerceAtLeast(dp(56))
            if (lp.x + w > screenW - dp(8)) {
                lp.x = (screenW - w - dp(8)).coerceAtLeast(dp(8))
                runCatching { windowManager.updateViewLayout(root, lp) }
            }
        }
    }

    private fun removeOverlays() {
        rootView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        dismissView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        rootView = null
        dismissView = null
    }

    private fun performHaptic() {
        if (!latestPrefs.hapticFeedback) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(18L)
                }
            }
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}
