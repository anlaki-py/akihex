package hex.anlaki.dev

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast

/** Keep the app in front until the microphone service has entered foreground.
 * The first tap can record immediately while the model loads on its worker. */
class ArmActivity : Activity() {
    private val token by lazy { intent.getLongExtra(PRESS, -1L) }
    private val timeout = Runnable { unavailable() }
    private val startRecording = Runnable { resumePress() }
    private val ready: (Dictation.State) -> Unit = {
        // Wait until the service has finished its own onCreate callback.
        if (DictationService.running && Dictation.armed) window.decorView.post(startRecording)
    }

    private fun resumePress() {
        if (!isFinishing && DictationService.running && Dictation.armed) {
            Dictation.unlisten(ready)
            val pending = HexAccessibilityService.instance?.pending
            if (pending != null && pending.consume(token, SystemClock.elapsedRealtime()) &&
                Settings(this).enabled && !ForegroundDictation.active && !locked()
            ) {
                if (Dictation.start()) {
                    Dictation.bubbleTouch(pending.touching)
                    Settings(this).noteRecovery("Dictation restored on bubble press")
                } else unavailable()
            }
            finish()
        }
    }

    private fun locked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    override fun onResume() {
        super.onResume()
        val pending = HexAccessibilityService.instance?.pending
        val now = SystemClock.elapsedRealtime()
        if (pending?.matches(token, now) != true || locked() || !Settings(this).enabled) {
            finish()
            return
        }
        Dictation.init(this)
        if (!Dictation.micAllowed() || !ModelStore.isPresent(this)) {
            startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        if (!DictationService.start(this)) {
            unavailable()
            return
        }
        window.decorView.postDelayed(timeout, PendingPress.TIMEOUT_MS - (now - token))
        Dictation.listen(ready)
    }

    private fun unavailable() {
        Toast.makeText(this, "Open akiHex to check dictation setup", Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onPause() {
        window.decorView.removeCallbacks(startRecording)
        window.decorView.removeCallbacks(timeout)
        Dictation.unlisten(ready)
        HexAccessibilityService.instance?.pending?.let {
            if (it.matches(token, SystemClock.elapsedRealtime())) it.cancel()
        }
        finish()
        super.onPause()
    }

    companion object {
        const val PRESS = "bubble_press"
    }
}
