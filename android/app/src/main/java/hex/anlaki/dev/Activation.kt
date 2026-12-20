package hex.anlaki.dev

/** The assistant can record in the foreground without the persistent bubble. */
internal data class Activation(val assistant: Boolean, val accessibility: Boolean) {
    val configured get() = assistant || accessibility
    val needsBackgroundSetup get() = accessibility && !assistant
    val canShowBubble get() = accessibility
}
