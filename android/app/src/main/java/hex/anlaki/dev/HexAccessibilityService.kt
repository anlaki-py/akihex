package hex.anlaki.dev

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Owns the floating bubble (an accessibility overlay, so it needs no
 * draw-over-apps permission and floats above the keyboard) and inserts
 * finished dictations into the focused field.
 */
class HexAccessibilityService : AccessibilityService() {
    internal val pending = PendingPress()
    private var bubble: Bubble? = null
    private var shown: List<Any?>? = null
    private val listener: (Dictation.State) -> Unit = { state ->
        bubble?.render(state)
        // Visibility depends on the phase, not on the 50 Hz level.
        if (state.shape != shown) {
            shown = state.shape
            refreshBubble()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val settings = Settings(this)
        settings.reconcileBoot()
        RestoreReceiver.dismissReminder(this)
        if (settings.enabled) settings.noteRecovery("Accessibility connected")
        instance = this
        Dictation.init(this)
        bubble = Bubble(this, Controls())
        Dictation.listen(listener)
        refreshBubble()
    }

    /** The last field the user focused, clicked or edited: a fallback for editors that hide their input focus. */
    var lastField: AccessibilityNodeInfo? = null
        private set

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
            type == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
            type == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        ) {
            event.source?.takeIf { it.packageName != packageName && Inserter.takesText(it) }?.let { lastField = it }
        }
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            type == AccessibilityEvent.TYPE_VIEW_FOCUSED
        ) {
            refreshBubble()
        }
    }

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bubble?.keepOnScreen()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        main.removeCallbacks(hideLater)
        // An assistant recording has its own stop control.
        if (!ForegroundDictation.active) Dictation.cancel()
        pending.cancel()
        // A temporary disconnect or update is not an explicit Turn off.
        if (DictationService.running) stopService(Intent(this, DictationService::class.java))
        lastField = null
        Dictation.unlisten(listener)
        bubble?.hide()
        bubble = null
        instance = null
        return super.onUnbind(intent)
    }

    /** Settings changed the bubble's shape or size. */
    fun restyleBubble() = bubble?.restyle()

    private fun keyboardOpen(): Boolean =
        runCatching { windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(false)

    /** Shows the bubble while Hex is on and, unless set to always, a keyboard is open. */
    fun refreshBubble() {
        val bubble = bubble ?: return
        main.removeCallbacks(hideLater)
        if (ForegroundDictation.active) bubble.hide()
        else if (bubbleWanted()) bubble.show()
        // Windows change mid-animation, when the keyboard can briefly look
        // closed: hide only once it has stayed closed for a moment.
        else main.postDelayed(hideLater, HIDE_DELAY_MS)
    }

    private fun bubbleWanted(): Boolean {
        val settings = Settings(this)
        val busy = Dictation.state.phase == Dictation.Phase.Recording || Dictation.state.phase == Dictation.Phase.Transcribing
        return settings.enabled && (pending.active(SystemClock.elapsedRealtime()) || busy || settings.bubbleVisibility == "always" || keyboardOpen())
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val hideLater = Runnable { if (!bubbleWanted()) bubble?.hide() }

    /** What the bubble's gestures do. */
    inner class Controls {
        /** Press: start recording, or re-arm Hex if Android stopped it. */
        fun press(): Boolean {
            if (pending.active(SystemClock.elapsedRealtime())) return false
            if (!DictationService.running || !Dictation.armed) {
                val token = SystemClock.elapsedRealtime()
                pending.request(token)
                try {
                    startActivity(Intent(this@HexAccessibilityService, ArmActivity::class.java)
                        .putExtra(ArmActivity.PRESS, token).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return true
                } catch (e: Exception) {
                    pending.cancel()
                    android.widget.Toast.makeText(this@HexAccessibilityService, "Open akiHex to turn it on", android.widget.Toast.LENGTH_SHORT).show()
                }
                return false
            }
            return Dictation.start()
        }

        val listening get() = Dictation.recording || pending.active(SystemClock.elapsedRealtime())

        fun touch(active: Boolean) {
            pending.touching = active
            Dictation.bubbleTouch(active)
        }

        fun finish() {
            pending.cancel()
            Dictation.finish()
        }

        fun cancel() {
            pending.cancel()
            Dictation.cancel()
        }
    }

    companion object {
        private const val HIDE_DELAY_MS = 400L

        @Volatile var instance: HexAccessibilityService? = null
            private set
    }
}
