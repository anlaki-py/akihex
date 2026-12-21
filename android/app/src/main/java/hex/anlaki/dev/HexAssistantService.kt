package hex.anlaki.dev

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import android.widget.Toast

internal fun Context.usesAssistantWindow(): Boolean =
    VoiceInteractionService.isActiveService(this, ComponentName(this, HexAssistantService::class.java))

class HexAssistantService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
    }
}

class HexAssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = HexAssistantSession(this)
}

private class HexAssistantSession(private val sessionContext: Context) : VoiceInteractionSession(sessionContext) {
    private var panel: RecordingPanel? = null
    private val recordingSession = ForegroundDictation(sessionContext) { state ->
        panel?.update(state)
        if (state.phase != Dictation.Phase.Transcribing && !Dictation.recording) {
            state.message?.let { toast(it) }
            hide()
        }
    }

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        setUiEnabled(!locked())
    }

    override fun onCreateContentView(): View? {
        window.window?.apply {
            addFlags(LayoutParams.FLAG_NOT_FOCUSABLE)
            clearFlags(LayoutParams.FLAG_ALT_FOCUSABLE_IM or LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
        return null
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        if (locked()) {
            dismiss()
            return
        }
        if (recordingSession.isActive) return
        setUiEnabled(true)
        Dictation.init(sessionContext)
        if (needsSetup(Dictation.micAllowed(), ModelStore.isVerified(sessionContext))) {
            toast("Finish setting up the microphone and speech model in akiHex")
            openSettings()
            return
        }

        val target = Inserter.assistantTarget()
        val controls = RecordingPanel(sessionContext, ::dismiss, ::openSettings)
        panel = controls
        setContentView(FrameLayout(sessionContext).apply {
            addView(controls.view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        })
        recordingSession.start { Delivery.deliverToAssistantTarget(sessionContext, it, target) }?.let {
            toast(it)
            dismiss()
        }
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        // Only the controls receive touch events; the editor and keyboard stay interactive.
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        val view = panel?.view ?: return
        val position = IntArray(2)
        view.getLocationInWindow(position)
        outInsets.touchableRegion.set(position[0], position[1], position[0] + view.width, position[1] + view.height)
    }

    override fun onHide() {
        recordingSession.close()
        panel = null
        super.onHide()
    }

    override fun onDestroy() {
        recordingSession.close()
        super.onDestroy()
    }

    override fun onLockscreenShown() = dismiss()

    private fun dismiss() {
        recordingSession.close()
        hide()
    }

    private fun openSettings() {
        // The system binds this service as the selected assistant and allows it to open setup.
        sessionContext.startActivity(Intent(sessionContext, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        dismiss()
    }

    private fun locked() = sessionContext.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun toast(message: String) = Toast.makeText(sessionContext, message, Toast.LENGTH_SHORT).show()
}
