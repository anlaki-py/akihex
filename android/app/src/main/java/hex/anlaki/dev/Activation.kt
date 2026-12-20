package hex.anlaki.dev

/** Foreground dictation works independently of the persistent accessibility bubble. */
internal data class Activation(
    val assistant: Boolean,
    val accessibility: Boolean,
    val pinned: Boolean = false,
    val external: Boolean = false,
) {
    val shortcut get() = pinned || external
    val configured get() = assistant || accessibility || shortcut
    val needsBackgroundSetup get() = accessibility && !assistant && !shortcut
    val canShowBubble get() = accessibility
}
