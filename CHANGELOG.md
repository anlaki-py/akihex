# Changelog

## [Unreleased]

### Changed

- Tap the Hex app icon to start dictating. Tap Settings below the bubble to discard the recording and open preferences.
- Hex now uses `hex.anlaki.dev`. This installs separately from beta 1. Run setup again and disable the old bubble before turning on the new one.

### Added

- The bubble can return after a reboot or update. Check **Bubble › Background reliability** for restart options and service status.
- If Android stops Hex, the next bubble press can restart dictation without a second tap.
- Hands-free dictation finishes after a 1.5-second pause and cancels if you don’t speak within 5 seconds. Adjust the pause or turn off Auto-stop in Dictation. Hold-to-talk still finishes on release.
- Pin Hex Dictate to your home screen or enable External shortcuts for third-party launchers. Both work without changing your default assistant.
- Choose Hex as your digital assistant. Use your phone’s assistant shortcut to start dictating and tap the bubble to stop.
- Dictate without Accessibility to copy text to the clipboard. Enable Accessibility for automatic insertion and the optional persistent bubble.
- Turn on Lowercase output in Clean-up to lowercase all dictated text, including replacements.
- Choose a release APK for ARM64 or x86_64. If unsure, download the universal release APK.
- Install the universal debug APK alongside the regular app for troubleshooting.

## [0.2.0] - 2026-12-20

### Added

- Dictate into the current text field with a floating bubble.
- Transcribe speech on your phone after downloading the English model.
- Customize the bubble, sounds, text cleanup and vocabulary.
