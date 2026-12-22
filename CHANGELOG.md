# Changelog

## [Unreleased]

## [0.2.1] - 2026-12-22

### Added

- Browse public Hugging Face speech models by name, language or repository and download compatible GGUF files. Downloads show sizes in MB and live progress, check compatibility automatically, and can resume after a restart.
- Import a compatible GGUF file during setup or download the recommended model. Switch between installed models under **Dictation › Speech model**.
- Turn on **Remove final period** under **Dictation › Clean-up** to skip the trailing period.
- Long-press the akiHex icon and tap **akiHex Dictate** to start dictation on supported launchers.

### Changed

- The app is now called akiHex.

### Fixed

- On Android 12 and later, assistant dictation keeps the text field focused so it can insert at the cursor.

## [0.2.0] - 2026-12-20

First stable release of Hex for Android. After a one-time English model download, speech recognition runs offline on your phone.

### Added

- Start dictation from the Hex icon, a home screen or external shortcut, your phone’s assistant shortcut, or the floating bubble.
- Pause for 1.5 seconds to finish hands-free dictation. Adjust the pause or turn off Auto-stop in Dictation. Hold-to-talk finishes on release.
- Copy text to the clipboard or enable Accessibility to insert it at the cursor.
- Customize vocabulary, word replacements, lowercase output, sounds and bubble appearance.
- Restore the bubble after a restart or update and check its status under **Bubble › Background reliability**.

Choose the ARM64 APK for most phones or the universal APK if unsure. If you’re upgrading from beta 1, disable the old bubble and set up the new app separately.
