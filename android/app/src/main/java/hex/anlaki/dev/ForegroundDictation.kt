package hex.anlaki.dev

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT

/** One recording controlled by either an activity or the system assistant window. */
internal class ForegroundDictation(
    private val context: Context,
    private val listener: (Dictation.State) -> Unit,
) {
    var isActive = false
        private set

    fun start(deliver: (String) -> Unit): String? {
        if (active || Dictation.previewing || Dictation.recording || Dictation.state.phase == Dictation.Phase.Transcribing) {
            return "akiHex is already busy"
        }
        isActive = true
        active = true
        HexAccessibilityService.instance?.refreshBubble()
        Dictation.arm(context)
        if (!Dictation.start(deliver)) {
            val message = Dictation.state.message ?: "Couldn't start recording"
            close()
            return message
        }
        Dictation.listen(listener)
        return null
    }

    fun close() {
        if (!isActive) return
        Dictation.unlisten(listener)
        isActive = false
        when {
            !DictationService.running -> Dictation.disarm()
            Dictation.state.phase == Dictation.Phase.Transcribing -> {
                // Invalidate pending inference when the recording UI is dismissed.
                Dictation.disarm()
                Dictation.arm(context)
            }
            else -> Dictation.cancel()
        }
        active = false
        HexAccessibilityService.instance?.refreshBubble()
    }

    companion object {
        var active = false
            private set
    }
}

internal class RecordingPanel(context: Context, cancel: () -> Unit, openSettings: () -> Unit) {
    private val bubble = DotScope(context).apply {
        val settings = Settings(context)
        shape = BubbleShape.of(settings.bubbleShape)
        size = BubbleSize.of(settings.bubbleSize)
        contentDescription = "Listening. Tap to stop, hold to cancel"
        setOnClickListener { Dictation.finish() }
        setOnLongClickListener { cancel(); true }
    }
    private val ui = Ui(context)
    private val settingsButton = ui.button("Settings", small = false, onClick = openSettings).apply {
        minimumHeight = ui.px(48)
    }
    val view = ui.vertical {
        gravity = Gravity.CENTER
        addView(bubble, WRAP_CONTENT, WRAP_CONTENT)
        addView(ui.space(20))
        addView(settingsButton, WRAP_CONTENT, WRAP_CONTENT)
    }

    fun update(state: Dictation.State) {
        bubble.update(state)
        val processing = state.phase == Dictation.Phase.Transcribing
        settingsButton.isEnabled = !processing
        val width = if (processing) DotScope.PROCESSING_WIDTH else DotScope.RECORDING_WIDTH
        if (bubble.pillWidth != width) bubble.pillWidth = width
    }
}
