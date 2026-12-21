# akiHex

An unofficial Android port of [Hex](https://github.com/anomalyco/hex), the
local dictation app. Start dictating with a shortcut or a floating bubble. akiHex transcribes on the phone and copies or inserts the text.
After a one-time model download, nothing you say leaves the phone.

This unofficial fork builds independently of the desktop Hex checkout.
App sources and resources live under `android/`. GitHub Actions handles builds and releases.

## Install

The release package is `hex.anlaki.dev`. It installs separately from beta 1.

akiHex requires Android 11 or later, about 1.5 GB of free storage and 2 GB of
available RAM. Choose `arm64-v8a` for most phones or `x86_64` for 64-bit
Intel and AMD devices. The universal APK includes both.

1. Download `hex-android-v<version>-universal.apk` and open it. Allow your browser or
   file manager to install apps when Android asks.
2. Open akiHex, allow microphone access and choose **Speech model**. Download Parakeet Unified English (731 MB) or select **Import model** to use a local `.gguf` file.
3. Tap the regular akiHex app icon to start recording. Pause to finish, tap the bubble to finish early
   or hold it to cancel. Tap **Settings** below the bubble to discard the
   current recording and open preferences.

**Auto-stop** is on by default for hands-free recording, including Practice.
akiHex finishes after 1.5 seconds of quiet following speech. If it hears no speech
in the first 5 seconds, it discards the recording without saving or copying text.
Under **Dictation**, choose a pause of 0.8, 1.5, 2 or 3 seconds, or turn off
Auto-stop to finish manually. Detection uses microphone levels on the phone.
It works best in a quiet room. Sustained background sound can delay stopping.

The app icon works without Accessibility, a pinned shortcut or the assistant
role. Other ways to start recording are optional under **More ways to dictate**.

**Home screen and third-party shortcuts**

Tap **Add to home screen** and confirm in your launcher. On an unlocked phone,
tap **akiHex Dictate** to record, then pause or tap to finish. Hold the bubble to cancel.
akiHex copies your text and shows a confirmation. With Accessibility enabled,
akiHex tries to insert into a focused field first. Neither shortcut requires
changing your default assistant.

For an activity picker, turn on **External shortcuts** and select **akiHex Dictate**
(`hex.anlaki.dev.DictateActivity`). This lets other apps open the visible
recording screen and start the microphone. Turning it off disables the dedicated
activity picker entry point. Other apps can still open the main launcher
activity, just as tapping the regular akiHex icon does.

**Digital assistant**

Open **Default apps** and choose akiHex as the digital assistant. This replaces
your previous default. With the phone unlocked, invoke your assistant shortcut
(for example, hold the power button on supported phones). Recording starts
immediately. Pause or tap the bubble to finish, or hold it to cancel. On Android 12
and later, the assistant window keeps the current editor and keyboard focused.
With Accessibility enabled, akiHex inserts at the cursor even when the persistent
bubble is off. If the editor is unavailable, akiHex copies the transcript.
If you selected akiHex as the assistant before this update, switch to another
default assistant and then select akiHex again to enable the new window.
On Android 11, use the persistent bubble for dictation that keeps the editor focused.

**Accessibility and the persistent bubble**

Enable akiHex in **Accessibility settings** for automatic insertion. If the
switch is greyed out, open App info for akiHex, tap ⋮, choose **Allow restricted
settings** and try again. Tap **Turn on bubble** to keep it available while typing. The optional
notification and battery setup appears even if you use shortcuts or the assistant. Turning off the bubble leaves the assistant shortcut available.

- **Tap:** a tap starts recording. Pause or tap again to stop and insert. The rim turns
  coral while akiHex is listening.
- **Hold:** hold to talk. Auto-stop stays off until you release to insert. A held bubble grows and rises
  above your finger so you can see it listening.
- **Long-press:** cancels a tapped recording.
- **Drag:** moves the bubble; it snaps to the nearer edge.

**Background reliability**

Under **Bubble › Background reliability**, check Accessibility, notifications,
battery optimization, service and engine status, and the last recovery event.
Restore after reboot is on by default for a bubble you turned on. Turn it off
to keep the bubble off after the next restart. Installing an update preserves
your choice. If Accessibility is slow to reconnect after a restart or update,
akiHex shows a reminder when notifications are allowed and removes it on connection.

Android can restart the foreground service after reclaiming memory. If it
doesn’t, the next bubble press requests a restart and begins recording once
the service is ready. Wait for the listening indicator before speaking.
Dragging, canceling or releasing a hold before startup cancels the request.
A reboot, update or service restart never starts a recording. Android or
device-specific battery settings may delay recovery. After a force-stop,
open akiHex again.

**Speech models**

Choose **Discover models** in the speech model picker to search public Hugging Face
repositories by name, language, `owner/repo` or a Hugging Face model URL. Search
terms and download requests go to Hugging Face. No account is required. Audio
and transcripts stay on the phone. Open a repository to filter files by name,
quantization or maximum size in MB under **Filters**. Tap **Download** directly.
akiHex automatically previews up to 32 KiB per displayed file. Select
**Recognized formats only** to hide unknown and unsupported architectures.
Full validation runs on the downloaded file before installation.

Install only trusted, single-file speech GGUFs. A header match identifies an
engine architecture. It cannot predict memory use, accuracy or language quality.
Downloads use a fixed revision and check the Hub SHA-256 when available. Tap
the speech model row during a download to cancel. To resume after interruption,
choose **Resume** in the speech model picker for the latest checksummed file or select the same file again. Keep the app open during large transfers. After
the engine opens a session, choose **Activate** for a newly installed Hub model.
Installed models work offline.

Open **Dictation › Speech model** to import, activate or delete models. Importing
copies a model into app storage and selects it after the speech engine opens a
transcription session. Switch to another model before deleting an inactive copy.
The file you picked stays intact. Use trusted [transcribe.cpp speech models](https://github.com/anomalyco/transcribe.cpp/tree/bcb639faa4c74a2300ba19e30360cb2355b1663a/docs/models).
A GGUF extension alone does not indicate compatibility. Storage, memory,
language handling and vocabulary support vary by model. Imported models use
the engine's default language selection. English clean-up rules still apply.

**Customising:**

- **Bubble:** Shape and Size set the bubble's look (circle, square, hexagon,
  or desktop Hex's pill). Preview plays it without recording.
- **Dictation › Clean-up:** spoken formatting and filler-word removal are on
  by default; spoken symbols ("hashtag" → #) and word replacements are there
  to turn on. Enable **Remove final period** to drop a single ending period while keeping other punctuation and ellipses.
- **Advanced:** desktop Hex's seven sound sets (off by default), how text is
  inserted, audio ducking, CPU threads, and the optional desktop sync.

To check the APK's signature before installing, compare the SHA-256
certificate digest published with the release against
`apksigner verify --print-certs hex-android-v<version>-universal.apk`.

## What it reuses from Hex

| Part | Source in Hex | How |
|---|---|---|
| Speech engine | Hex's `transcribe.cpp` fork, pinned in `core/Cargo.toml` | `transcribe-cpp` crate, built with the NDK |
| Model | Parakeet Unified English 0.6B Q8_0 (`src/transcription/artifacts.rs`) | Same Hugging Face revision and SHA-256 |
| Vocabulary biasing | Parakeet rescoring in Hex's engine fork | Same term limit (64) and boost levels as `src/dictation/vocabulary.rs` |
| Text steps | `src/dictation/{spoken_formatting,spoken_symbols,filler_words,text_replacements}.rs` | Kept with their tests in `core/src/dictation/` |
| Look | Rune's Inter and IBM Plex Mono, colours sampled from `tests/golden/`, row icons from `src/rune_ui/icons.rs`, the mark from `app/AppIcon.icon` | `tools/icons-from-hex.py`; tokens and pieces in `Ui.kt` |
| Bubble | Dot scope (`src/rune_hud/dot_scope.rs`): braided traces, palette, Tuning defaults | `DotScope.kt` |

Not ported: LLM rewrite modes, live text, meetings, Hex's TypeScript
transformations, the Silero VAD.

## How it works

```
android/
├── core/              Rust cdylib over JNI: engine + text steps
├── app/               Kotlin, no AndroidX, no third-party dependencies
│   ├── DictationActivity        foreground recording for app shortcuts
│   ├── HexAssistantService      system assistant window that preserves editor focus
│   ├── HexAccessibilityService  owns the bubble (accessibility overlay) and inserts text
│   ├── Bubble, DotScope         gestures; the Dot scope drawing in four shapes
│   ├── DictationService         microphone foreground service; keeps the model loaded
│   ├── Dictation                record → transcribe → text steps → deliver
│   ├── Inserter                 edit the focused field at the caret, or paste
│   ├── ModelStore               download with resume, SHA-256 check
│   ├── Vocabulary               terms and sync with desktop Hex
│   └── SettingsActivity, Ui     settings in desktop Hex's design
├── tools/             icons-from-hex.py, hex-vocab-sync (+ systemd unit)
└── build-core.sh      builds the core's two CPU variants
```

- **Microphone** access for the persistent bubble uses a microphone foreground
  service started while akiHex is in front. If Android stops the service, the next
  bubble press briefly opens an invisible activity to start it again. Assistant
  dictation records while Android's voice interaction session is visible.
- **Insertion:** on Android 13 and later akiHex types the dictation through the
  accessibility service's input connection, as a keyboard would, so it works
  in browser address bars, web pages and Compose apps and keeps your
  clipboard. Older versions splice it into the field's text at the caret
  (`ACTION_SET_TEXT`). Anything that takes neither, or **Insert text ›
  Paste**, goes through the clipboard and `ACTION_PASTE`.
- **CPU variants:** x86_64 devices use their baseline library.
  ARM64 ships two variants: with dotprod and fp16 (most phones since 2018), and plain ARMv8-A
  (about 40% slower). `HexCore` loads the one that `/proc/cpuinfo` allows. On
  a Snapdragon 8 Gen 2, an 8 s dictation transcribes in about 1.4 s.

## Vocabulary sync with desktop Hex (optional)

Most people don't need this: the vocabulary works on the phone alone. It is
off until you pair, under Advanced › Desktop sync.

If you also use desktop Hex on Linux, the phone's vocabulary can sync with it
over [Tailscale](https://tailscale.com). `tools/hex-vocab-sync` runs on the
desktop. It merges three ways (the phone's list, the desktop's, and the list
both agreed on at the last sync), so additions and deletions on either side
carry over. It applies the result with `hex vocabulary add/remove`.

- **Network:** it listens only on the desktop's Tailscale addresses and needs
  a bearer token, kept in the GNOME Keyring. The app allows plain HTTP only to
  `*.ts.net` names, so pairing uses the desktop's MagicDNS name.
- **When:** akiHex syncs when it turns on, when the app opens, after you edit the
  vocabulary, and from **Sync now**.
- **Safety:** a sync never deletes more than half of the desktop's terms at
  once.

Setup on the desktop, with the phone connected over USB and akiHex opened once:

```sh
. android/env.sh                    # puts adb on PATH
android/tools/hex-vocab-sync self-test
android/tools/hex-vocab-sync pair   # creates the token and hands it to the phone
ln -s "$PWD/android/tools/hex-vocab-sync.service" ~/.config/systemd/user/
systemctl --user enable --now hex-vocab-sync
```

## Builds and releases

Use [GitHub Actions](https://github.com/anlaki-py/akihex/actions) for builds
and tests. **CI** runs on Android and automation changes pushed to
`master` or `beta`, on pull requests targeting either branch, and on manual
dispatch. It runs Android lint, Android unit tests, Rust tests and the
vocabulary sync self-test. Download `hex-debug-universal` from a successful
CI run for a debug APK.

### Release setup

Configure the following GitHub Actions secrets in this repository. Use
the original Hex signing key so existing installations can upgrade.

- `KEYSTORE_BASE64` holds the Base64-encoded Android keystore.
- `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` select and unlock the key.
- `GRADLE_CACHE_ENCRYPTION_KEY` is optional for Gradle caching.

Keep both channel workflows on the default branch and on their respective
release branches. A push never creates a tag or publishes a release.

### Manual release channels

The workflows read `baseVersion` from `app/build.gradle.kts` and select the
next patch after the highest matching stable tag, starting at zero. Both
channels use seconds since 2024-01-01 UTC as the Android version code.

- **Release Beta** runs only on `beta`. It publishes a prerelease such as
  `v0.2.0-beta.1` and increments the beta number for the same patch.
  It reads the `## [Unreleased]` section of [CHANGELOG.md](../CHANGELOG.md).
- **Release Stable** runs only on `master`. It publishes a stable release
  such as `v0.2.0`. Prepare a matching dated heading such as
  `## [0.2.0] - 2026-12-20` before dispatch.

Both channels reject missing or empty notes, rerun lint and tests, build
the native libraries and check each APK's signature and native architecture
before tagging. Each release includes two architecture-specific APKs,
a universal release APK, a universal debug APK, `checksums-sha256.txt` and
`release-metadata.json`. The metadata records the signing certificate
digest, download URL, file size, checksum and changelog text. The
`assets` list contains only release builds. The separate `debugAsset`
uses Android debug signing and the package ID `hex.anlaki.dev.debug`.
It installs alongside the release app. A new CI runner may use a different
debug key, so uninstall the previous debug build if its signature differs. A failed
release workflow opens a GitHub issue.

## Updating from upstream

Compare the four modules in `core/src/dictation/` with upstream Hex's
`src/dictation/` and port relevant changes with their tests. Keep both
`transcribe-cpp` revisions in `core/Cargo.toml` in sync and update
`core/Cargo.lock` when changing the engine.

The app includes the generated vector drawables. To refresh them from a
separate Hex checkout, run the following from `android/`.

```sh
tools/icons-from-hex.py /path/to/hex/src/rune_ui/icons.rs
```

## Licences

- **Code:** MIT, as Hex.
- **Speech engine:** transcribe.cpp, MIT.
- **Model:** NVIDIA Parakeet, CC-BY-4.0, downloaded from Hugging Face at
  first run.
- **Fonts:** Inter and IBM Plex Mono, SIL OFL 1.1 (`licenses/`).
- **Sounds:** desktop Hex's sound sets (`resources/audio/sounds/`), MIT.
