package hex.anlaki.dev

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivationTest {
    @Test fun appIconOnlyRequiresMicrophoneAndVerifiedModel() {
        assertTrue(needsSetup(micAllowed = false, modelVerified = false))
        assertTrue(needsSetup(micAllowed = false, modelVerified = true))
        assertTrue(needsSetup(micAllowed = true, modelVerified = false))
        assertFalse(needsSetup(micAllowed = true, modelVerified = true))
    }

    @Test fun launcherAloneDoesNotNeedBackgroundSetup() {
        val mode = Activation(assistant = false, accessibility = false)
        assertFalse(mode.shortcut)
        assertFalse(mode.canShowBubble)
        assertFalse(mode.needsBackgroundSetup)
    }

    @Test fun pinnedShortcutNeedsNeitherRoleNorExternalLaunches() {
        val mode = Activation(assistant = false, accessibility = false, pinned = true)
        assertTrue(mode.shortcut)
        assertFalse(mode.external)
        assertFalse(mode.needsBackgroundSetup)
        assertFalse(mode.canShowBubble)
    }

    @Test fun externalShortcutWorksWithoutAPinAndCanBeTurnedOff() {
        val mode = Activation(assistant = false, accessibility = false, external = true)
        assertTrue(mode.shortcut)
        assertFalse(mode.needsBackgroundSetup)
        assertFalse(mode.copy(external = false).shortcut)
    }

    @Test fun automaticInsertionDoesNotRequireBackgroundSetupForShortcuts() {
        val mode = Activation(assistant = false, accessibility = true, pinned = true)
        assertTrue(mode.canShowBubble)
        assertFalse(mode.needsBackgroundSetup)
        assertTrue(mode.copy(pinned = false).needsBackgroundSetup)
    }

    @Test fun assistantWorksWithoutBackgroundPermissions() {
        val mode = Activation(assistant = true, accessibility = false)
        assertFalse(mode.canShowBubble)
        assertFalse(mode.needsBackgroundSetup)
    }

    @Test fun accessibilityAloneKeepsTheExistingBubbleSetup() {
        val mode = Activation(assistant = false, accessibility = true)
        assertTrue(mode.canShowBubble)
        assertTrue(mode.needsBackgroundSetup)
    }

    @Test fun enablingInsertionDoesNotBlockTheAssistant() {
        val mode = Activation(assistant = true, accessibility = true)
        assertTrue(mode.canShowBubble)
        assertFalse(mode.needsBackgroundSetup)
    }
}
