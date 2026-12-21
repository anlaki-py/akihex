# Changelog

## [Unreleased]

### Changed

- Download speech models directly. Compatibility checks run automatically, and a progress panel shows each step.
- The app is now called akiHex.

### Fixed

- The digital assistant keeps the text field focused on Android 12 and later so dictation can insert at the cursor.
- Model downloads now show sizes in MB and fit shorter lists without the large empty space.

### Added

- Browse public Hugging Face speech models by name, language or repository and install GGUF files on your phone.
- Import a compatible GGUF speech model during setup or download the recommended model. Switch models under **Dictation › Speech model**.
- Turn on **Remove final period** under **Dictation › Clean-up** to skip the trailing period.
- Long-press the akiHex icon and tap **akiHex Dictate** to start dictation on supported launchers.

## [0.2.0] - 2026-12-20

First stable release of Hex for Android. After a one-time English model download, speech recognition runs offline on your phone.

### Added

- Start dictation from the Hex icon, a home screen or external shortcut, your phone’s assistant shortcut, or the floating bubble.
- Pause for 1.5 seconds to finish hands-free dictation. Adjust the pause or turn off Auto-stop in Dictation. Hold-to-talk finishes on release.
- Copy text to the clipboard or enable Accessibility to insert it at the cursor.
- Customize vocabulary, word replacements, lowercase output, sounds and bubble appearance.
- Restore the bubble after a restart or update and check its status under **Bubble › Background reliability**.

Choose the ARM64 APK for most phones or the universal APK if unsure. If you’re upgrading from beta 1, disable the old bubble and set up the new app separately.
