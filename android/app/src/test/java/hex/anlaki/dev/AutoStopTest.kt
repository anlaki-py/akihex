package hex.anlaki.dev

import hex.anlaki.dev.AutoStop.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoStopTest {
    private val detector = AutoStop(1500)

    /** Check every intermediate frame so an early stop also fails the test. */
    private fun feed(ms: Int, level: Float = 0f, expected: Action = Action.Listen, target: AutoStop = detector) {
        var remaining = ms * 16
        while (remaining > 0) {
            val count = minOf(320, remaining)
            remaining -= count
            assertEquals(if (remaining == 0) expected else Action.Listen, target.frame(level, count))
        }
    }

    @Test fun noSpeechCancelsEvenWithRoomNoiseAndOneTap() {
        feed(1000, 0.001f)
        feed(40, 0.1f)
        feed(3960, 0.002f, Action.Cancel)
    }

    @Test fun pauseRunsFromLastSpeechIncludingPartialReads() {
        feed(600, 0.03f)
        feed(1499)
        feed(1, expected = Action.Finish)
    }

    @Test fun resumingJustBeforePauseExpiresRestartsTimer() {
        feed(200, 0.02f)
        feed(1480)
        feed(300, 0.01f)
        feed(1500, expected = Action.Finish)
    }

    @Test fun speechStartingJustBeforeFiveSecondsIsKept() {
        feed(4960)
        feed(200, 0.02f)
        feed(1500, expected = Action.Finish)
    }

    @Test fun heldBubbleDoesNotTimeOutBeforeOrAfterSpeech() {
        detector.touching = true
        feed(6000)
        feed(300, 0.05f)
        feed(6000)
    }

    @Test fun speechBeforeTapReleaseCounts() {
        detector.touching = true
        feed(160, 0.02f)
        detector.touching = false
        feed(1500, expected = Action.Finish)
    }

    @Test fun startCueAloneIsNotSpeech() {
        val sounds = AutoStop(1500, startSound = true)
        feed(160, target = sounds)
        feed(300, 0.06f, target = sounds)
        feed(4540, expected = Action.Cancel, target = sounds)
    }

    @Test fun pauseChoiceIsBoundedAndAnIsolatedClickDoesNotResetIt() {
        for ((setting, duration) in listOf(-1 to 800, 800 to 800, 2000 to 2000, 3000 to 3000, 9999 to 3000)) {
            val custom = AutoStop(setting)
            feed(400, 0.03f, target = custom)
            feed(400, target = custom)
            feed(40, 0.1f, target = custom)
            feed(duration - 440, expected = Action.Finish, target = custom)
        }
    }
}
