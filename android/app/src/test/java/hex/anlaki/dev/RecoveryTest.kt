package hex.anlaki.dev

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryTest {
    @Test fun manualOffWinsOnBootAndUpdate() {
        assertFalse(restoreBubble(false, true, 4, 5))
        assertFalse(restoreBubble(false, true, 4, 4))
    }

    @Test fun rebootOptionDoesNotDisableRecoveryAfterUpdateOrProcessDeath() {
        assertTrue(restoreBubble(true, false, 4, 4))
        assertFalse(restoreBubble(true, false, 4, 5))
        assertTrue(restoreBubble(true, true, 4, 5))
        assertTrue(restoreBubble(true, true, -1, 5))
    }

    @Test fun coldTapCanOnlyStartOneRecording() {
        val press = PendingPress()
        press.request(100)
        press.touching = true
        press.touching = false
        assertTrue(press.consume(100, 240))
        assertFalse(press.touching)
        assertFalse(press.consume(100, 245))
    }

    @Test fun coldHoldPreservesReleaseOnlyMode() {
        val press = PendingPress()
        press.request(100)
        press.touching = true
        assertTrue(press.consume(100, 520))
        assertTrue(press.touching)
    }

    @Test fun delayedActivityCannotStartAfterCancelOrProcessDeath() {
        val press = PendingPress()
        press.request(100)
        press.cancel()
        assertFalse(press.consume(100, 110))
        assertFalse(PendingPress().consume(100, 110))
    }

    @Test fun staleActivityCannotConsumeAnotherPress() {
        val press = PendingPress()
        press.request(100)
        press.request(260)
        assertFalse(press.consume(100, 300))
        assertTrue(press.consume(260, 310))
    }

    @Test fun stalledStartExpires() {
        val press = PendingPress()
        press.request(100)
        assertFalse(press.active(99))
        assertTrue(press.active(3099))
        assertFalse(press.active(3100))
        assertFalse(press.consume(100, 3100))
    }
}
