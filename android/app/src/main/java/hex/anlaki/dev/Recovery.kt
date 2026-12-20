package hex.anlaki.dev

/** A disabled bubble stays disabled. A package update doesn't change the boot count. */
internal fun restoreBubble(enabled: Boolean, afterReboot: Boolean, savedBoot: Int, boot: Int) =
    enabled && (afterReboot || savedBoot == boot)

/**
 * The foreground activity may arrive after a drag, release, or process death.
 * Only the most recent, still-live press can request microphone capture.
 * All calls are on the main thread.
 */
internal class PendingPress {
    private var requestedAt: Long? = null
    var touching = false

    fun request(now: Long) {
        requestedAt = now
        touching = false
    }

    fun active(now: Long) = requestedAt?.let { matches(it, now) } == true

    fun matches(token: Long, now: Long) = requestedAt == token && now - token in 0L until TIMEOUT_MS

    fun consume(token: Long, now: Long): Boolean {
        if (!matches(token, now)) return false
        requestedAt = null
        return true
    }

    fun cancel() {
        requestedAt = null
    }

    companion object {
        const val TIMEOUT_MS = 3000L
    }
}
