package hex.anlaki.dev

import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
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

    private lateinit var panel: RecordingPanel
    private var result: String? = null
    private val recordingSession = ForegroundDictation(this) { state ->
        panel.update(state)
        if (state.phase != Dictation.Phase.Transcribing && !Dictation.recording) {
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
        panel = RecordingPanel(this, ::finish, ::openSettings)
        setContentView(panel.view)
    }

    private fun openSettings() {
        if (isFinishing) return
        recordingSession.close()
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || isFinishing || !::panel.isInitialized || recordingSession.isActive) return
        recordingSession.start { result = it }?.let { message ->
            toast(message)
            if (this is MainActivity) openSettings() else finish()
        }
    }

    override fun onPause() {
        if (recordingSession.isActive) {
            recordingSession.close()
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
}
