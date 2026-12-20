package hex.anlaki.dev

/**
 * Quiet-room endpoint detection on the recorder's normalized RMS frames. Count
 * samples so partial reads and UI scheduling don't change the pause length.
 * Like Hex's Android SpeechEdges, require a cluster of voiced frames before
 * treating a sound as speech. An isolated tap shouldn't restart the pause.
 */
internal class AutoStop(pauseMs: Int, startSound: Boolean = false) {
    enum class Action { Listen, Finish, Cancel }

    private fun samples(ms: Int) = ms * (Recorder.SAMPLE_RATE / 1000)
    private val pause = samples(pauseMs.coerceIn(800, 3000))
    private val wait = samples(5000)
    private val minimumVoice = samples(120)
    private val gap = samples(200)
    private var elapsed = 0
    private var voiced = 0
    private var lastSound = 0
    private var lastSpeech = 0

    // The start cue is scheduled at 150 ms. Suppress its echo for detection
    // only. All audio, including the first syllable, stays in the recording.
    private val guardEnd = if (startSound) samples(500) else 0

    // While touching the bubble, only the gesture may finish or cancel.
    var touching = false

    fun frame(rms: Float, count: Int): Action {
        val start = elapsed
        elapsed += count
        if (start - lastSound > gap) voiced = 0
        if (rms > 0.004f && (elapsed <= samples(150) || start >= guardEnd)) {
            lastSound = elapsed
            voiced += count
            if (voiced >= minimumVoice) lastSpeech = elapsed
        }

        if (touching) return Action.Listen
        // Allow a word starting just before the deadline to qualify.
        if (voiced in 1 until minimumVoice && elapsed - lastSound <= gap) return Action.Listen
        return when {
            lastSpeech == 0 && elapsed >= wait -> Action.Cancel
            lastSpeech > 0 && elapsed - lastSpeech >= pause -> Action.Finish
            else -> Action.Listen
        }
    }
}
