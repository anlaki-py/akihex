package hex.anlaki.dev

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * Hex for Android's one window. The page keeps what people change: the
 * status, setup while anything is missing, the bubble, dictation and recent
 * dictations. Clean-up steps, practice, full history and the rarely changed
 * settings live in sheets or under Advanced, as desktop Hex hides them.
 */
class SettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var settings: Settings
    private lateinit var root: LinearLayout

    private lateinit var statusDot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusLine: TextView
    private lateinit var statusAction: LinearLayout
    private lateinit var setupSection: View
    private val shortcut by lazy { DictationShortcut(this) }
    private var pinned = false
    private lateinit var activationCard: Ui.Card
    private lateinit var setupCard: Ui.Card
    private lateinit var stage: DotScope
    private lateinit var vocabularyValue: TextView
    private lateinit var cleanupRow: Ui.Row
    private lateinit var recentCard: Ui.Card
    private lateinit var modelRow: Ui.Row
    private lateinit var soundsRow: Ui.Row
    private lateinit var syncRow: Ui.Row
    private lateinit var advanced: View
    private lateinit var advancedChevron: ImageView
    private lateinit var footer: TextView
    private val modelListener: () -> Unit = { refresh() }
    /** The user went to the accessibility settings once; if Hex is still off there, Android may have greyed it out. */
    private var askedAccessibility = false
    private var stageWidth: ValueAnimator? = null

    private var shown: List<Any?>? = null
    private val listener: (Dictation.State) -> Unit = { state ->
        stage.update(state)
        if (state.shape != shown) {
            shown = state.shape
            refresh()
            followPill(state.phase)
        }
    }
    private val vocabularyListener: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        ui = Ui(this)
        settings = Settings(this)
        settings.reconcileBoot()
        Dictation.init(this)
        askedAccessibility = savedInstanceState?.getBoolean("askedAccessibility") ?: false
        window.decorView.setBackgroundColor(ui.t.window)
        root = ui.vertical { setPadding(ui.px(16), ui.px(16), ui.px(16), ui.px(36)) }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(ui.t.window)
            addView(root)
            // Android 15+ draws edge to edge: keep clear of the system bars and keyboard.
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        })
        build()
        if (savedInstanceState?.getBoolean("advanced") == true) toggleAdvanced()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("askedAccessibility", askedAccessibility)
        outState.putBoolean("advanced", advanced.visibility == View.VISIBLE)
    }

    override fun onResume() {
        super.onResume()
        shown = null
        Dictation.listen(listener)
        ModelTasks.listen(modelListener)
        Vocabulary.listen(vocabularyListener)
        Vocabulary.sync(this, minGapMs = 30_000)
        refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Some launchers show pin confirmation without pausing this activity.
        if (!hasFocus) return
        thread(name = "hex-shortcut-status") {
            val isPinned = shortcut.isPinned()
            runOnUiThread {
                if (!isDestroyed && hasWindowFocus() && isPinned != pinned) {
                    pinned = isPinned
                    refresh()
                }
            }
        }
    }

    override fun onPause() {
        Dictation.unlisten(listener)
        ModelTasks.unlisten(modelListener)
        Vocabulary.unlisten(vocabularyListener)
        super.onPause()
    }

    // --- Page -----------------------------------------------------------------

    private fun build() {
        val t = ui.t
        root.addView(ui.horizontal {
            setPadding(ui.px(4), ui.px(4), ui.px(4), ui.px(16))
            addView(ui.icon(R.drawable.hex_mark, 24))
            addView(View(context), LinearLayout.LayoutParams(ui.px(12), 1))
            addView(ui.text("akiHex settings", 22f, ui.semibold))
        })

        statusDot = ui.statusDot(t.faint)
        statusTitle = ui.title("")
        statusLine = ui.description("")
        statusAction = ui.horizontal()
        root.addView(ui.card().apply {
            row(ui.horizontal {
                setPadding(ui.px(16), ui.px(14), ui.px(14), ui.px(14))
                addView(ui.vertical {
                    addView(ui.horizontal {
                        addView(statusDot)
                        addView(View(context), LinearLayout.LayoutParams(ui.px(10), 1))
                        addView(statusTitle)
                    })
                    addView(statusLine.apply { setPadding(ui.px(18), ui.px(4), 0, 0) })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(View(context), LinearLayout.LayoutParams(ui.px(12), 1))
                addView(statusAction)
            })
        })

        setupCard = ui.card()
        setupSection = ui.vertical {
            addView(ui.section("Set up"))
            addView(setupCard)
        }
        root.addView(setupSection)

        activationCard = ui.card()
        root.addView(ui.section("More ways to dictate"))
        root.addView(activationCard)

        // Bubble: what it looks like and when it shows.
        root.addView(ui.section("Bubble"))
        stage = DotScope(this).apply {
            shape = BubbleShape.of(settings.bubbleShape)
            size = BubbleSize.of(settings.bubbleSize)
            contentDescription = "Bubble preview"
            showsReadyWhenOff = true
        }
        root.addView(ui.card().apply {
            row(FrameLayout(context).apply {
                minimumHeight = ui.px(108)
                addView(stage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                addView(ui.button("Preview") { Dictation.preview() }, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.BOTTOM,
                ).apply { setMargins(0, 0, ui.px(12), ui.px(12)) })
            })
            row(ui.row("Background reliability", "Restart options and service status", R.drawable.hex_icon_refresh,
                trailing = chevron()) { reliabilitySheet() })
            row(ui.row("Shape", trailing = ui.iconSegmented(
                BubbleShape.entries.map { Triple(it.name, it.icon, it.label) }, BubbleShape.of(settings.bubbleShape).name,
            ) {
                settings.bubbleShape = it
                restyle()
            }))
            row(ui.row("Size", trailing = ui.segmented(
                BubbleSize.entries.map { it.name to it.label }, BubbleSize.of(settings.bubbleSize).name,
            ) {
                settings.bubbleSize = it
                restyle()
            }))
            row(ui.row("Show accessibility bubble", below = ui.segmented(
                listOf("keyboard" to "While typing", "always" to "Always"), settings.bubbleVisibility,
            ) {
                settings.bubbleVisibility = it
                HexAccessibilityService.instance?.refreshBubble()
            }))
        })

        // Dictation: what Hex writes.
        root.addView(ui.section("Dictation"))
        val vocabulary = ui.sheetValue("")
        vocabularyValue = vocabulary.getChildAt(0) as TextView
        modelRow = ui.row("Speech model", "", R.drawable.hex_icon_wave, trailing = chevron()) { modelSheet() }
        cleanupRow = ui.row("Clean-up", "", R.drawable.hex_icon_sparkles, trailing = chevron()) { cleanupSheet() }
        root.addView(ui.card().apply {
            val pause = ui.segmented(
                listOf("800" to "0.8 s", "1500" to "1.5 s", "2000" to "2 s", "3000" to "3 s"),
                settings.pauseMs.toString(),
            ) { settings.pauseMs = it.toInt() }
            val pauseRow = ui.row("Pause length", below = pause)
            pauseRow.visibility = if (settings.autoStop) View.VISIBLE else View.GONE
            row(ui.row("Auto-stop", "Finish after a pause. Cancel if no speech starts in 5 seconds. Hold to talk always waits for release.",
                R.drawable.hex_icon_timer, trailing = ui.switch(settings.autoStop) {
                    settings.autoStop = it
                    pauseRow.visibility = if (it) View.VISIBLE else View.GONE
                }))
            row(pauseRow)
            row(modelRow)
            row(ui.row("Vocabulary", icon = R.drawable.hex_icon_book, trailing = vocabulary) { vocabularySheet() })
            row(cleanupRow)
            row(ui.row("Practice", "Try the bubble without leaving akiHex", R.drawable.hex_icon_mic, trailing = chevron()) { practiceSheet() })
        })

        root.addView(ui.horizontal {
            setPadding(ui.px(4), ui.px(24), ui.px(4), ui.px(8))
            addView(ui.text("Recent", 15f, ui.medium, t.muted), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.text("Show all", 13f, ui.medium, t.accent).apply { setOnClickListener { historySheet() } })
        })
        recentCard = ui.card()
        root.addView(recentCard)

        // Advanced, collapsed: the settings people rarely change.
        advancedChevron = ui.icon(R.drawable.hex_chevron, 14, t.muted)
        root.addView(ui.horizontal {
            setPadding(ui.px(4), ui.px(24), ui.px(4), ui.px(8))
            addView(ui.text("Advanced", 15f, ui.medium, t.muted))
            addView(View(context), LinearLayout.LayoutParams(ui.px(6), 1))
            addView(advancedChevron)
            setOnClickListener { toggleAdvanced() }
        })
        soundsRow = ui.row("Sounds", "", R.drawable.hex_icon_speaker, trailing = chevron()) { soundsSheet() }
        syncRow = ui.row("Desktop sync", "", R.drawable.hex_icon_refresh, trailing = chevron()) { syncSheet() }
        advanced = ui.card().apply {
            visibility = View.GONE
            row(soundsRow)
            row(ui.row("Insert text", "Paste uses the clipboard", R.drawable.hex_icon_paste, below = ui.segmented(
                listOf("auto" to "Type", "paste" to "Paste"), settings.insertMode,
            ) { settings.insertMode = it }))
            row(ui.row("Lower other audio", icon = R.drawable.hex_icon_volume, trailing = ui.switch(settings.duckAudio) {
                settings.duckAudio = it
            }))
            row(syncRow)
            row(ui.row("CPU threads", icon = R.drawable.hex_icon_zap, below = ui.segmented(
                listOf("0" to "Auto", "2" to "2", "4" to "4", "6" to "6"), settings.threads.toString(),
            ) {
                settings.threads = it.toInt()
                if (DictationService.running) toast("Applies when akiHex next turns on")
            }))
        }
        root.addView(advanced)

        footer = ui.text("", 12f, ui.regular, t.faint).apply {
            setPadding(ui.px(4), ui.px(22), ui.px(4), ui.px(8))
            setLineSpacing(0f, 1.4f)
            setOnClickListener { aboutSheet() }
        }
        root.addView(footer)
    }

    private fun chevron() = ui.icon(R.drawable.hex_chevron, 16, ui.t.muted)

    private fun toggleAdvanced() {
        val open = advanced.visibility != View.VISIBLE
        advanced.visibility = if (open) View.VISIBLE else View.GONE
        advancedChevron.animate().rotation(if (open) 90f else 0f).setDuration(150).start()
    }

    private fun restyle() {
        stage.shape = BubbleShape.of(settings.bubbleShape)
        stage.size = BubbleSize.of(settings.bubbleSize)
        HexAccessibilityService.instance?.restyleBubble()
    }

    /** The preview pill widens and narrows with the phase, as the bubble does. */
    private fun followPill(phase: Dictation.Phase) {
        if (stage.shape != BubbleShape.Pill) return
        val target = when (phase) {
            Dictation.Phase.Recording -> DotScope.RECORDING_WIDTH
            Dictation.Phase.Transcribing -> DotScope.PROCESSING_WIDTH
            else -> DotScope.REST_WIDTH
        }
        if (target == stage.pillWidth) return
        stageWidth?.cancel()
        stageWidth = ValueAnimator.ofFloat(stage.pillWidth, target).apply {
            duration = 260
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener { stage.pillWidth = it.animatedValue as Float }
            start()
        }
    }

    // --- State ----------------------------------------------------------------

    private fun refresh() {
        if (!::footer.isInitialized) return
        val t = ui.t
        val state = Dictation.state
        val activation = activationSettings()
        val missing = setupSteps(activation).filterNot { it.done() }
        val ready = !needsSetup(Dictation.micAllowed(), ModelStore.isVerified(this))
        showActivation(activation)

        val (dot, title, line) = when {
            state.phase == Dictation.Phase.Loading -> Triple(t.accent, "Starting", "Loading the speech model…")
            state.phase == Dictation.Phase.Recording && !Dictation.previewing -> Triple(t.danger, "Listening", "Tap the bubble to stop")
            state.phase == Dictation.Phase.Transcribing && !Dictation.previewing -> Triple(t.accent, "Transcribing", "")
            !ready -> Triple(t.faint, "Off", "Finish setting up below")
            settings.enabled && HexAccessibilityService.instance == null -> Triple(t.faint, "Bubble paused", "Check Accessibility settings")
            settings.enabled && !DictationService.running -> Triple(t.success, "Bubble on", "Tap the bubble to load the model and dictate")
            DictationService.running && activation.accessibility -> Triple(t.success, "Bubble on", "Tap the bubble, or hold it to talk")
            activation.assistant -> Triple(t.success, "Assistant ready", "Use your phone’s assistant shortcut to dictate")
            activation.shortcut -> Triple(t.success, "Shortcut ready", "Launch akiHex Dictate to start recording")
            else -> Triple(t.success, "Ready", "Tap the akiHex app icon to dictate")
        }
        statusDot.background = ui.rounded(dot, 4f)
        statusTitle.text = title
        val message = state.message ?: line
        statusLine.text = message
        statusLine.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
        statusAction.removeAllViews()
        if (settings.enabled || DictationService.running) {
            statusAction.addView(ui.button("Turn off bubble") { DictationService.stop(this); later { refresh() } })
        } else if (activation.canShowBubble && ready) {
            statusAction.addView(ui.button("Turn on bubble", primary = true) { turnOn() })
        }
        statusAction.visibility = if (statusAction.childCount == 0) View.GONE else View.VISIBLE

        setupCard.removeAllViews()
        missing.forEach { step -> setupCard.row(step.row()) }
        setupSection.visibility = if (missing.isEmpty()) View.GONE else View.VISIBLE

        vocabularyValue.text = when (val terms = Vocabulary.entries(this).size) {
            0 -> "None"
            1 -> "1 term"
            else -> "$terms terms"
        }
        cleanupRow.describe(cleanupSummary())
        modelRow.describe(ModelTasks.status ?: if (ModelStore.isVerified(this)) ModelStore.active(this).name else "Choose a model")

        soundsRow.describe(if (settings.sounds) Sounds.Set.of(settings.soundSet).label else "Off")
        syncRow.describe(if (Vocabulary.paired(this)) Vocabulary.status(this) else "Off")

        recentCard.removeAllViews()
        val items = History.items(this).take(3)
        if (items.isEmpty()) recentCard.row(ui.row("Nothing yet", "Your dictations show here"))
        items.forEach { recentCard.row(historyRow(it)) }

        footer.text = "${getString(R.string.app_name)} ${versionName()} · About"
    }

    private fun cleanupSummary(): String {
        val on = listOfNotNull(
            "Formatting".takeIf { settings.spokenFormatting },
            "Symbols".takeIf { settings.spokenSymbols },
            "Fillers".takeIf { settings.fillerWords },
            settings.replacements().size.takeIf { it > 0 }?.let { if (it == 1) "1 replacement" else "$it replacements" },
            "No final period".takeIf { settings.removeFinalPeriod },
            "Lowercase".takeIf { settings.lowercaseOutput },
        )
        return if (on.isEmpty()) "Off" else on.joinToString(" · ")
    }

    private fun historyRow(item: History.Item) = ui.horizontal {
        setPadding(ui.px(16), ui.px(12), ui.px(14), ui.px(12))
        gravity = Gravity.TOP
        addView(ui.text(item.text, 14f).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        History.ago(item.at).takeIf { it.isNotEmpty() }?.let {
            addView(View(context), LinearLayout.LayoutParams(ui.px(12), 1))
            addView(ui.text(it, 12f, ui.regular, ui.t.faint))
        }
        background = ui.pressable(ui.t.surface, 0f)
        setOnClickListener {
            Inserter.copy(this@SettingsActivity, item.text)
            toast("Copied")
        }
    }

    private fun versionName() = packageManager.getPackageInfo(packageName, 0).versionName

    private fun turnOn() {
        // Check now, not at the last refresh: setup may have finished meanwhile.
        val activation = activationSettings()
        if (!activation.canShowBubble || needsSetup(Dictation.micAllowed(), ModelStore.isVerified(this))) {
            refresh()
            toast("Finish setting up first")
            return
        }
        settings.rememberBoot()
        settings.enabled = true
        if (!DictationService.start(this)) {
            settings.noteRecovery("Service start declined")
            toast("Tap the bubble to retry")
        }
        HexAccessibilityService.instance?.refreshBubble()
        later { refresh() }
    }

    // --- Setup ----------------------------------------------------------------

    private inner class SetupStep(
        val title: String,
        val description: String,
        val icon: Int,
        val action: String,
        val done: () -> Boolean,
        val run: () -> Unit,
    ) {
        fun row() = ui.row(title, description, icon, below = ui.button(action) { run() })
    }

    private fun activationSettings() = Activation(
        assistant = isHexAssistant(),
        accessibility = accessibilityOn(),
        pinned = pinned,
        external = settings.externalShortcuts,
        bubbleWanted = settings.enabled,
    )

    private fun showActivation(activation: Activation) {
        activationCard.removeAllViews()
        val shortcutHelp = if (activation.pinned) {
            "akiHex Dictate is pinned. Tap it to start recording."
        } else {
            "Tap akiHex Dictate to record without changing your default assistant."
        }
        activationCard.row(ui.row("Home screen shortcut", shortcutHelp, R.drawable.hex_icon_wave,
            below = ui.button("Add to home screen") {
                thread(name = "hex-pin-shortcut") {
                    if (!shortcut.requestPin()) runOnUiThread {
                        toast("This launcher couldn’t add the shortcut. Try External shortcuts.")
                    }
                }
            }))
        activationCard.row(ui.row("External shortcuts",
            "Allow other apps to start a visible recording. Select akiHex Dictate (DictateActivity) in your shortcut app.",
            R.drawable.hex_icon_zap, trailing = ui.switch(activation.external) {
                settings.externalShortcuts = it
                refresh()
            }.apply { contentDescription = "Allow external shortcuts" }))
        val assistantHelp = when {
            !activation.assistant -> "Choose akiHex as your default digital assistant to start recording with your phone’s shortcut."
            activation.accessibility -> "On · Tap the recording bubble to insert text. If there’s no field, akiHex copies it."
            else -> "On · Tap the recording bubble to copy text to the clipboard."
        }
        activationCard.row(ui.row("Digital assistant", assistantHelp, R.drawable.hex_icon_mic,
            below = ui.button("Default apps") {
                runCatching { startActivity(Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                    .onFailure { toast("Open Settings › Apps › Default apps › Digital assistant app") }
            }))
        val restricted = !activation.accessibility && askedAccessibility && Build.VERSION.SDK_INT >= 33
        val accessHelp = when {
            activation.accessibility -> "On · Dictation goes into the focused field, even when the persistent bubble is off."
            restricted -> "Greyed out? In App info, open ⋮ › Allow restricted settings."
            else -> "Enable automatic insertion and the optional persistent bubble."
        }
        activationCard.row(ui.row("Accessibility", accessHelp, R.drawable.hex_icon_hand,
            below = ui.button(if (restricted) "App info" else "Accessibility settings") {
                askedAccessibility = !restricted
                if (restricted) {
                    startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } else {
                    startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }))
    }

    private fun setupSteps(activation: Activation): List<SetupStep> {
        return listOfNotNull(
            SetupStep("Microphone", "Records only while you dictate", R.drawable.hex_icon_mic, "Allow",
                { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
                { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }),
            if (activation.needsBackgroundSetup && Build.VERSION.SDK_INT >= 33) SetupStep("Notifications", "Optional · Show when akiHex is on", R.drawable.hex_icon_bell, "Allow",
                { checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED },
                { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2) }) else null,
            if (activation.needsBackgroundSetup) SetupStep("Battery", "Optional · Reduce background restrictions for the bubble", R.drawable.hex_icon_zap, "Allow",
                { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) },
                {
                    runCatching { startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
                        .onFailure { openAppInfo() }
                }) else null,
            SetupStep("Speech model",
                ModelTasks.status ?: "Download Parakeet, browse Hugging Face or import a GGUF",
                R.drawable.hex_icon_wave, "Choose",
                { ModelStore.isVerified(this) },
                { modelSheet() }),
        )
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun accessibilityOn(): Boolean {
        val enabled = AndroidSettings.Secure.getString(contentResolver, AndroidSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val name = ComponentName(this, HexAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == name }
    }

    private val importRequest = 10

    private fun pickModel() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching { startActivityForResult(intent, importRequest) }
            .onFailure { toast("Couldn't open the file picker") }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != importRequest || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val app = applicationContext
        ModelTasks.start(app, "Importing") { progress -> ModelStore.prepareImport(app, uri, progress) }
    }

    // --- Sheets ---------------------------------------------------------------

    private fun openAppInfo() {
        runCatching { startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            .onFailure { toast("Open Settings › Apps › akiHex") }
    }

    private fun reliabilitySheet() {
        val sheet = Sheet(this, ui, "Background reliability", listOf(
            "After a restart or update, Android must reconnect Accessibility. Tap the bubble to start dictating. akiHex never records on boot.",
        ))
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val notifications = getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
        val guidance = when (Build.MANUFACTURER.lowercase()) {
            "samsung" -> "If akiHex disappears, check Background usage limits and remove akiHex from Sleeping apps."
            "xiaomi", "redmi", "poco" -> "If akiHex disappears, check Background autostart and Battery saver for akiHex."
            "oppo", "oneplus", "realme", "vivo", "huawei", "honor" -> "If akiHex disappears, check Auto-launch and background activity for akiHex."
            else -> "If akiHex disappears, check background battery usage in App info."
        }
        val service = ui.row("Dictation service", "")
        val engine = ui.row("Speech engine", "")
        val connection = ui.row("Accessibility", "")
        val event = ui.row("Last background event", "")
        val status: (Dictation.State) -> Unit = { state ->
            connection.describe(if (HexAccessibilityService.instance != null) "Connected" else "Disconnected")
            service.describe(when {
                DictationService.running -> "Running"
                settings.enabled -> "Waiting for a bubble press"
                else -> "Bubble off"
            })
            engine.describe(state.message ?: when (state.phase) {
                Dictation.Phase.Off -> "Unloaded"
                Dictation.Phase.Loading -> "Loading"
                else -> if (state.engine == null) "Loading" else "Loaded"
            })
            event.describe(settings.recoveryEvent?.let { "$it · ${History.ago(settings.recoveryTime)}" } ?: "None yet")
        }
        sheet.body.addView(ui.card().apply {
            row(ui.row("Restore bubble after reboot", "Only if the bubble was on", trailing = ui.switch(settings.restoreAfterReboot) {
                settings.rememberBoot()
                settings.restoreAfterReboot = it
            }))
            row(connection)
            row(service)
            row(engine)
            row(ui.row("Battery optimization", if (battery) "Exempt" else "Active"))
            row(ui.row("Notifications", if (notifications) "Allowed" else "Off"))
            row(event)
            row(ui.row(Build.MANUFACTURER, guidance))
        })
        var previous: List<Any?>? = null
        val listener: (Dictation.State) -> Unit = {
            if (previous != it.shape) {
                previous = it.shape
                status(it)
            }
        }
        Dictation.listen(listener)
        sheet.setOnDismissListener { Dictation.unlisten(listener) }
        sheet.actions(listOf(ui.button("App info") { sheet.dismiss(); openAppInfo() }), listOf(ui.button("Done") { sheet.dismiss() }))
        sheet.show()
    }

    private fun cleanupSheet() {
        val sheet = Sheet(this, ui, "Clean-up", listOf("Runs on every dictation, top to bottom"))
        val tryInput = ui.field("Um, open code shipped the akiHex app today hashtag launch.")
        val tryResult = ui.text("", 15f, ui.medium)
        val update = { preview(tryInput, tryResult) }
        val replaceRow = ui.row("Replace words", replacementSummary(), step = 4, trailing = chevron())
        replaceRow.setOnClickListener {
            replacementsSheet {
                replaceRow.describe(replacementSummary())
                update()
            }
        }
        sheet.body.addView(ui.card().apply {
            row(ui.row("Spoken formatting", "New line, open quote, close quote", step = 1, trailing = ui.switch(settings.spokenFormatting) {
                settings.spokenFormatting = it
                update()
            }))
            row(ui.row("Spoken symbols", "Hashtag, underscore, at sign", step = 2, trailing = ui.switch(settings.spokenSymbols) {
                settings.spokenSymbols = it
                update()
            }))
            row(ui.row("Remove filler words", "Um, uh, er", step = 3, trailing = ui.switch(settings.fillerWords) {
                settings.fillerWords = it
                update()
            }))
            row(replaceRow)
            row(ui.row("Lowercase output", "Includes names and replacements", step = 5, trailing = ui.switch(settings.lowercaseOutput) {
                settings.lowercaseOutput = it
                update()
            }))
            row(ui.row("Remove final period", "Keep other punctuation and ellipses", step = 6, trailing = ui.switch(settings.removeFinalPeriod) {
                settings.removeFinalPeriod = it
                update()
            }))
            row(ui.vertical {
                setPadding(ui.px(16), ui.px(12), ui.px(16), ui.px(14))
                addView(ui.horizontal {
                    addView(ui.text("Try", 14f, ui.medium, ui.t.muted), LinearLayout.LayoutParams(ui.px(36), ViewGroup.LayoutParams.WRAP_CONTENT))
                    addView(tryInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                })
                addView(ui.horizontal {
                    setPadding(0, ui.px(10), 0, 0)
                    addView(ui.text("→", 14f, ui.medium, ui.t.faint), LinearLayout.LayoutParams(ui.px(36), ViewGroup.LayoutParams.WRAP_CONTENT))
                    addView(tryResult, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                })
            })
        })
        tryInput.addTextChangedListener(watcher(update))
        update()
        sheet.setOnDismissListener { refresh() }
        sheet.actions(emptyList(), listOf(ui.button("Done") { sheet.dismiss() }))
        sheet.show()
    }

    private fun replacementSummary(): String {
        val rules = settings.replacements()
        return if (rules.isEmpty()) "None yet" else rules.take(3).joinToString(" · ") { (a, b) -> "$a → ${b.ifEmpty { "(nothing)" }}" }
    }

    private fun practiceSheet() {
        val sheet = Sheet(this, ui, "Practice", listOf("Tap the field, then use the bubble, or Dictate"))
        val field = ui.field("Dictated text appears here").apply {
            minLines = 3
            gravity = Gravity.TOP
        }
        var temporary = false
        val button = ui.button("Dictate") {
            when {
                Dictation.recording -> Dictation.finish()
                !Dictation.micAllowed() || !ModelStore.isVerified(this) -> toast("Set up the microphone and speech model first")
                !Dictation.previewing -> {
                    if (!Dictation.armed) {
                        temporary = true
                        Dictation.arm(this)
                    }
                    Dictation.start { text ->
                        val at = field.selectionEnd.coerceAtLeast(0)
                        val current = field.text.toString()
                        field.text.insert(at, Inserter.spaced(current.substring(0, at), current.substring(at), text))
                    }
                }
            }
        }
        val reflectRecording: (Dictation.State) -> Unit = {
            val label = if (Dictation.recording) "Stop" else "Dictate"
            if (button.text != label) button.text = label
        }
        Dictation.listen(reflectRecording)
        sheet.body.addView(field)
        sheet.actions(listOf(button), listOf(ui.button("Done") { sheet.dismiss() }))
        sheet.setOnDismissListener {
            Dictation.unlisten(reflectRecording)
            if (!DictationActivity.active) {
                if (temporary && !DictationService.running) Dictation.disarm() else Dictation.cancel()
            }
        }
        sheet.show()
    }

    private fun historySheet() {
        val sheet = Sheet(this, ui, "History", listOf("Tap one to copy it"))
        val card = ui.card()
        val items = History.items(this)
        if (items.isEmpty()) card.row(ui.row("Nothing yet", "Your dictations show here"))
        items.forEach { card.row(historyRow(it)) }
        sheet.body.addView(card)
        sheet.setOnDismissListener { refresh() }
        sheet.actions(
            if (items.isEmpty()) emptyList() else listOf(ui.button("Clear…") { confirmClear(sheet) }),
            listOf(ui.button("Done") { sheet.dismiss() }),
        )
        sheet.show()
    }

    /** Clearing history is two taps: the button turns into a confirmation. */
    private fun confirmClear(sheet: Sheet) {
        val confirm = Sheet(this, ui, "Clear history?", listOf("akiHex keeps your last 50 dictations on this phone"))
        confirm.actions(
            listOf(ui.button("Cancel") { confirm.dismiss() }),
            listOf(ui.button("Clear") {
                History.clear(this)
                confirm.dismiss()
                sheet.dismiss()
            }),
        )
        confirm.show()
    }

    private fun soundsSheet() {
        val sheet = Sheet(this, ui, "Sounds", listOf("Desktop Hex's sounds for start, stop and cancel. Tap a set to hear it"))
        val sets = ui.card()
        val checks = mutableMapOf<Sounds.Set, View>()
        fun mark() = checks.forEach { (set, check) -> check.visibility = if (set.id == settings.soundSet) View.VISIBLE else View.INVISIBLE }
        sheet.body.addView(ui.card().apply {
            row(ui.row("Play sounds", trailing = ui.switch(settings.sounds) {
                settings.sounds = it
                if (it) Sounds.play(this@SettingsActivity, Sounds.Set.of(settings.soundSet), Sounds.Cue.Start)
            }))
        })
        sheet.body.addView(ui.space(12))
        Sounds.Set.entries.forEach { set ->
            val check = ui.icon(R.drawable.hex_check, 18, ui.t.accent)
            checks[set] = check
            sets.row(ui.row(set.label, set.character, trailing = check) {
                settings.soundSet = set.id
                mark()
                Sounds.play(this, set, Sounds.Cue.Start)
                root.postDelayed({ Sounds.play(this, set, Sounds.Cue.Stop) }, 700)
            })
        }
        mark()
        sheet.body.addView(sets)
        sheet.setOnDismissListener { refresh() }
        sheet.actions(emptyList(), listOf(ui.button("Done") { sheet.dismiss() }))
        sheet.show()
    }

    private fun syncSheet() {
        if (!Vocabulary.paired(this)) {
            val sheet = Sheet(this, ui, "Desktop sync", listOf(
                "Optional: keeps this vocabulary in step with desktop Hex on a Linux computer, over Tailscale",
                "To set it up, connect this phone to the computer by USB and run hex-vocab-sync pair there. The project's README has the steps",
            ))
            sheet.actions(emptyList(), listOf(ui.button("Done") { sheet.dismiss() }))
            sheet.show()
            return
        }
        val sheet = Sheet(this, ui, "Desktop sync", listOf(Vocabulary.status(this)))
        sheet.setOnDismissListener { refresh() }
        sheet.actions(
            listOf(ui.button("Unpair") {
                Vocabulary.unpair(this)
                sheet.dismiss()
            }),
            listOf(ui.button("Sync now") {
                Vocabulary.sync(this)
                sheet.dismiss()
            }),
        )
        sheet.show()
    }

    private fun modelSheet() {
        ModelTasks.status?.let { status ->
            if (ModelTasks.canCancel) {
                val busy = Sheet(this, ui, status, listOf("Choose this file again to resume an interrupted download."))
                busy.actions(listOf(ui.button("Cancel download") { ModelTasks.cancel(); busy.dismiss() }),
                    listOf(ui.button("Done") { busy.dismiss() }))
                busy.show()
            } else toast(status)
            return
        }
        val app = applicationContext
        val sheet = Sheet(this, ui, "Speech model", listOf(
            "Import a trusted transcribe.cpp GGUF speech model. A copy stays on this phone.",
        ))
        val card = ui.card()
        card.row(ui.row("Discover models", "Search public speech models on Hugging Face", R.drawable.hex_icon_wave,
            trailing = chevron()) { sheet.dismiss(); ModelBrowser(this, ui).show() })
        ModelStore.pending(this)?.let { file ->
            card.row(ui.row("Interrupted download", file.id + " · " + file.path, below = ui.horizontal {
                addView(ui.button("Resume") { sheet.dismiss(); ModelTasks.download(app, file) })
                addView(ui.button("Discard") {
                    sheet.dismiss()
                    ModelStore.discard(app, file)
                    modelSheet()
                })
            }))
        }
        val active = ModelStore.selectedDigest(this)
        val models = listOf(ModelStore.recommended(this)) + ModelStore.installed(this)
        for (model in models) {
            val selected = model.digest == active && model.verified()
            val size = if (model.file.isFile) model.file.length() / 1_000_000 else 731L
            val detail = listOfNotNull(
                "Active".takeIf { selected },
                if (model.recommended) "Recommended" else model.digest.take(8),
                "$size MB",
                ModelStore.source(this, model)?.replace(Regex("@[0-9a-f]{40}"), ""),
            ).joinToString(" · ")
            val action = when {
                !model.file.isFile -> "Download & use"
                !model.verified() && model.recommended -> "Verify or download"
                else -> "Activate"
            }
            val buttons = if (selected) null else ui.horizontal {
                addView(ui.button(action) {
                    sheet.dismiss()
                    if (model.recommended && !model.verified()) ModelTasks.download(app, ModelStore.builtin, activate = true)
                    else ModelTasks.start(app, "Checking model") { ModelStore.Candidate(model) }
                })
                if (model.file.isFile && model.digest != active) {
                    addView(ui.button("Delete") { confirmDeleteModel(sheet, model) })
                }
            }
            card.row(ui.row(model.name, detail, below = buttons))
        }
        val state = Dictation.state
        card.row(ui.row("Engine", state.engine ?: "Loads when akiHex turns on", R.drawable.hex_icon_terminal))
        state.last?.let {
            card.row(ui.row("Last dictation", "%.1f s of audio in %.2f s".format(it.audioMs / 1000f, it.inferenceMs / 1000f), R.drawable.hex_icon_timer))
        }
        sheet.body.addView(card)
        sheet.actions(
            listOf(ui.button("Import model") { sheet.dismiss(); pickModel() }),
            listOf(ui.button("Done") { sheet.dismiss() }),
        )
        sheet.show()
    }

    private fun confirmDeleteModel(sheet: Sheet, model: SpeechModel) {
        val confirm = Sheet(this, ui, "Delete model?", listOf("Remove ${model.name} from akiHex? The original file is unaffected."))
        confirm.actions(listOf(ui.button("Cancel") { confirm.dismiss() }), listOf(ui.button("Delete") {
            confirm.dismiss()
            sheet.dismiss()
            if (ModelTasks.status == null) {
                runCatching { ModelStore.remove(this, model) }.onFailure { toast("Couldn't delete the model") }
                refresh()
                modelSheet()
            }
        }))
        confirm.show()
    }

    private fun vocabularySheet() {
        val sheet = Sheet(this, ui, "Vocabulary", listOf("Under Sounds like, add what the model writes instead"))
        val sync = ui.description(Vocabulary.status(this))
        val syncLink = ui.text("Sync now", 13f, ui.medium, ui.t.accent).apply { setPadding(ui.px(10), ui.px(6), 0, ui.px(6)) }
        if (Vocabulary.paired(this)) {
            sheet.explainView(ui.horizontal {
                addView(sync, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(syncLink)
            })
        }
        sheet.body.addView(ui.card().apply {
            row(ui.row("Snap to vocabulary", "Bias Parakeet toward these terms", trailing = ui.switch(settings.vocabularyBiasing) {
                settings.vocabularyBiasing = it
            }))
            row(ui.row("Strength", trailing = ui.segmented(
                listOf("light" to "Light", "normal" to "Normal", "strong" to "Strong"), settings.vocabularyBoost,
            ) { settings.vocabularyBoost = it }))
        })
        sheet.body.addView(ui.space(12))
        val rows = ui.vertical()
        fun addRow(term: Term?) {
            val termField = ui.field("Term", term?.term.orEmpty())
            val soundsField = ui.field("Sounds like", term?.soundsLike?.joinToString(", ").orEmpty())
            val row = ui.horizontal { setPadding(0, 0, 0, ui.px(8)) }
            row.addView(termField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f))
            row.addView(View(this), LinearLayout.LayoutParams(ui.px(8), 1))
            row.addView(soundsField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f))
            row.addView(removeButton { rows.removeView(row) })
            row.tag = termField to soundsField
            rows.addView(row)
            if (term == null) termField.requestFocus()
        }
        Vocabulary.entries(this).forEach { addRow(it) }
        if (rows.childCount == 0) addRow(null)
        sheet.body.addView(rows)
        fun collect(): List<Term> = (0 until rows.childCount).mapNotNull { i ->
            val (termField, soundsField) = fields(rows.getChildAt(i))
            val term = termField.text.toString().trim()
            if (term.isEmpty()) null
            else Term(term, soundsField.text.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() })
        }
        // Only a sync asked for here rebuilds the rows, so a background sync
        // never discards what is being typed.
        var requested = false
        syncLink.setOnClickListener {
            Vocabulary.save(this, collect(), notify = false)
            requested = true
            Vocabulary.sync(this)
            sync.text = "Syncing…"
        }
        val onSync: () -> Unit = {
            sync.text = Vocabulary.status(this)
            if (requested) {
                requested = false
                rows.removeAllViews()
                Vocabulary.entries(this).forEach { addRow(it) }
                if (rows.childCount == 0) addRow(null)
            }
        }
        Vocabulary.listen(onSync)
        sheet.setOnDismissListener {
            Vocabulary.unlisten(onSync)
            refresh()
        }
        sheet.actions(
            listOf(ui.button("Add term") { addRow(null) }),
            listOf(ui.button("Done") {
                Vocabulary.save(this, collect(), notify = false)
                Vocabulary.sync(this)
                sheet.dismiss()
            }),
        )
        sheet.show()
    }

    private fun replacementsSheet(onDone: () -> Unit) {
        val sheet = Sheet(this, ui, "Replace words", listOf("Matches ignore case. An empty output removes the phrase"))
        val rows = ui.vertical()
        fun addRow(rule: Pair<String, String>?) {
            val heard = ui.field("Heard", rule?.first.orEmpty())
            val output = ui.field("Output", rule?.second.orEmpty())
            val row = ui.horizontal { setPadding(0, 0, 0, ui.px(8)) }
            row.addView(heard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(ui.text("→", 15f, ui.regular, ui.t.faint).apply { setPadding(ui.px(8), 0, ui.px(8), 0) })
            row.addView(output, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(removeButton { rows.removeView(row) })
            row.tag = heard to output
            rows.addView(row)
            if (rule == null) heard.requestFocus()
        }
        settings.replacements().forEach { addRow(it) }
        if (rows.childCount == 0) addRow(null)
        sheet.body.addView(rows)
        sheet.actions(
            listOf(ui.button("Add rule") { addRow(null) }),
            listOf(ui.button("Done") {
                settings.setReplacements((0 until rows.childCount).map { i ->
                    val (heard, output) = fields(rows.getChildAt(i))
                    heard.text.toString() to output.text.toString()
                })
                sheet.dismiss()
                onDone()
            }),
        )
        sheet.show()
    }

    private fun aboutSheet() {
        val sheet = Sheet(this, ui, "About", listOf(
            "An unofficial Android port of Hex. Speech is transcribed on this phone and never leaves it",
        ))
        val card = ui.card()
        card.row(ui.row("Hex", "Anomaly · MIT License", R.drawable.hex_mark))
        card.row(ui.row("transcribe.cpp", "Speech engine · MIT License", R.drawable.hex_icon_terminal))
        card.row(ui.row("Parakeet Unified English", "NVIDIA · CC-BY-4.0", R.drawable.hex_icon_wave))
        card.row(ui.row("Inter, IBM Plex Mono", "SIL Open Font License 1.1", R.drawable.hex_icon_text_tool))
        sheet.body.addView(card)
        sheet.actions(emptyList(), listOf(ui.button("Done") { sheet.dismiss() }))
        sheet.show()
    }

    // --- Helpers --------------------------------------------------------------

    /** The two text fields a sheet row keeps in its tag. */
    @Suppress("UNCHECKED_CAST")
    private fun fields(row: View) = row.tag as Pair<EditText, EditText>

    private fun removeButton(onClick: () -> Unit) = ui.icon(R.drawable.hex_icon_circle_x, 20, ui.t.muted).apply {
        layoutParams = LinearLayout.LayoutParams(ui.px(40), ui.px(40))
        setPadding(ui.px(10), ui.px(10), ui.px(10), ui.px(10))
        contentDescription = "Remove"
        setOnClickListener { onClick() }
    }

    private fun preview(input: EditText, output: TextView) {
        val text = input.text.toString().ifEmpty { input.hint.toString() }
        output.text = runCatching { HexCore.process(text, settings.textSteps()) }.getOrElse { "—" }
    }

    private fun watcher(onChange: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = onChange()
    }

    private fun later(block: () -> Unit) = root.postDelayed(block, 350)

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

}
