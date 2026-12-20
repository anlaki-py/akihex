package hex.anlaki.dev

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivationTest {
    @Test fun noActivationStillNeedsSetup() {
        val mode = Activation(assistant = false, accessibility = false)
        assertFalse(mode.configured)
        assertFalse(mode.canShowBubble)
        assertFalse(mode.needsBackgroundSetup)
    }

    @Test fun pinnedShortcutNeedsNeitherRoleNorExternalLaunches() {
        val mode = Activation(assistant = false, accessibility = false, pinned = true)
        assertTrue(mode.configured)
        assertFalse(mode.external)
        assertFalse(mode.needsBackgroundSetup)
        assertFalse(mode.canShowBubble)
    }

    @Test fun externalShortcutWorksWithoutAPinAndCanBeTurnedOff() {
        val mode = Activation(assistant = false, accessibility = false, external = true)
        assertTrue(mode.configured)
        assertFalse(mode.needsBackgroundSetup)
        assertFalse(mode.copy(external = false).configured)
    }

    @Test fun automaticInsertionDoesNotRequireBackgroundSetupForShortcuts() {
        val mode = Activation(assistant = false, accessibility = true, pinned = true)
        assertTrue(mode.canShowBubble)
        assertFalse(mode.needsBackgroundSetup)
        assertTrue(mode.copy(pinned = false).needsBackgroundSetup)
    }

    @Test fun assistantWorksWithoutBackgroundPermissions() {
        val mode = Activation(assistant = true, accessibility = false)
        assertTrue(mode.configured)
        assertFalse(mode.canShowBubble)
        assertFalse(mode.needsBackgroundSetup)
    }

    @Test fun accessibilityAloneKeepsTheExistingBubbleSetup() {
        val mode = Activation(assistant = false, accessibility = true)
        assertTrue(mode.configured)
        assertTrue(mode.canShowBubble)
        assertTrue(mode.needsBackgroundSetup)
    }

    @Test fun enablingInsertionDoesNotBlockTheAssistant() {
        val mode = Activation(assistant = true, accessibility = true)
        assertTrue(mode.configured)
        assertTrue(mode.canShowBubble)
        assertFalse(mode.needsBackgroundSetup)
    }
}
