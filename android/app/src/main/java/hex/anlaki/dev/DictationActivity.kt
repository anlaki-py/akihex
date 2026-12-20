package hex.anlaki.dev

import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Toast

internal fun Context.isHexAssistant(): Boolean =
    getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)

/** Keep the original launcher component so existing home screen icons still work. */
class MainActivity : DictationActivity() {
    override fun canLaunch() = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
}

class AssistantActivity : DictationActivity() {
    override fun canLaunch() = intent.action == Intent.ACTION_ASSIST && isHexAssistant()
}

/** Android launches app shortcuts as the publishing app, so this activity stays private. */
class PinnedDictationActivity : DictationActivity() {
    override fun canLaunch() = true
}

/** Explicit entry point for activity pickers. Never accept a destination or callback from the caller. */
class DictateActivity : DictationActivity() {
    override fun canLaunch(): Boolean {
        if (Settings(this).externalShortcuts) return true
        Toast.makeText(this, "Enable External shortcuts under More ways to dictate in akiHex settings", Toast.LENGTH_LONG).show()
        return false
    }
}

/** A single foreground dictation. No overlay permission or ongoing service required. */
abstract class DictationActivity : Activity() {
    protected abstract fun canLaunch(): Boolean

    private lateinit var bubble: DotScope
    private lateinit var settingsButton: View
    private var ownsSession = false
    private var result: String? = null
    private val listener: (Dictation.State) -> Unit = { state ->
        bubble.update(state)
        val processing = state.phase == Dictation.Phase.Transcribing
        settingsButton.isEnabled = !processing
        val width = if (processing) DotScope.PROCESSING_WIDTH else DotScope.RECORDING_WIDTH
        if (bubble.pillWidth != width) bubble.pillWidth = width
        if (!processing && !Dictation.recording) {
            state.message?.let { toast(it) }
            if (this is MainActivity && state.phase == Dictation.Phase.Off) openSettings() else finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null || getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !canLaunch()
        ) {
            finish()
            return
        }
        Dictation.init(this)
        if (needsSetup(Dictation.micAllowed(), ModelStore.isVerified(this))) {
            toast("Finish setting up the microphone and speech model in akiHex")
            openSettings()
            return
        }
        val settings = Settings(this)
        bubble = DotScope(this).apply {
            shape = BubbleShape.of(settings.bubbleShape)
            size = BubbleSize.of(settings.bubbleSize)
            contentDescription = "Listening. Tap to stop, hold to cancel"
            setOnClickListener { Dictation.finish() }
            setOnLongClickListener { finish(); true }
        }
        val ui = Ui(this)
        settingsButton = ui.button("Settings", small = false) { openSettings() }.apply {
            minimumHeight = ui.px(48)
        }
        setContentView(ui.vertical {
            gravity = Gravity.CENTER
            addView(bubble, WRAP_CONTENT, WRAP_CONTENT)
            addView(ui.space(20))
            addView(settingsButton, WRAP_CONTENT, WRAP_CONTENT)
        })
    }

    private fun openSettings() {
        if (isFinishing) return
        if (ownsSession) {
            Dictation.unlisten(listener)
            Dictation.cancel()
        }
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || isFinishing || !::bubble.isInitialized || ownsSession) return
        if (active || Dictation.previewing || Dictation.recording || Dictation.state.phase == Dictation.Phase.Transcribing) {
            toast("akiHex is already busy")
            if (this is MainActivity) openSettings() else finish()
            return
        }
        ownsSession = true
        active = true
        HexAccessibilityService.instance?.refreshBubble()
        Dictation.arm(this)
        if (!Dictation.start { result = it }) {
            toast(Dictation.state.message ?: "Couldn't start recording")
            if (this is MainActivity) openSettings() else finish()
            return
        }
        Dictation.listen(listener)
    }

    override fun onPause() {
        if (ownsSession) {
            Dictation.unlisten(listener)
            ownsSession = false
            if (!DictationService.running) {
                Dictation.disarm()
            } else if (Dictation.state.phase == Dictation.Phase.Transcribing) {
                // Dismissed during inference. Invalidate the pending result before rearming.
                Dictation.disarm()
                Dictation.arm(this)
            } else {
                Dictation.cancel()
            }
            active = false
            HexAccessibilityService.instance?.refreshBubble()
            finish()
        }
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        // The recording window has closed and the original editor can receive input again.
        result?.let { Delivery.deliver(applicationContext, it, fromAssistant = true) }
        result = null
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        var active = false
            private set
    }
}
