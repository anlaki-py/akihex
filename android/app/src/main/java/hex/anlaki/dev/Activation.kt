package hex.anlaki.dev

/** Launching from the app icon needs no assistant role, shortcut or accessibility service. */
internal fun needsSetup(micAllowed: Boolean, modelVerified: Boolean) = !micAllowed || !modelVerified

/** Foreground dictation works independently of the persistent accessibility bubble. */
internal data class Activation(
    val assistant: Boolean,
    val accessibility: Boolean,
    val pinned: Boolean = false,
    val external: Boolean = false,
    val bubbleWanted: Boolean = false,
) {
    val shortcut get() = pinned || external
    val needsBackgroundSetup get() = accessibility && bubbleWanted
    val canShowBubble get() = accessibility
}
