# Hex for Android

## GitHub Actions only

**Never attempt to build or test this app on the local machine.** This applies
even if the tools are installed. Use GitHub Actions for all builds, lint,
tests, smoke checks, APK packaging, signing and runtime verification.

- Do not run Gradle, Cargo, native build scripts, vocabulary self-tests,
  emulators, ADB or local Actions runners. Do not install or probe toolchains.
- Review source and diffs locally. Use the CI run for the exact commit as
  verification. A run on another commit cannot verify uncommitted edits.
- If the user asks to leave changes uncommitted, leave them local and report
  that CI is pending. Never push, tag or publish just to get a test result.
- Do not record audio or use a live device without explicit authorization.

## Project layout

Keep the Kotlin app and Rust core self-contained under `android/`. Keep
the text modules and their tests in `android/core/src/dictation/`.
See [the Android guide](android/README.md) for layout and release setup.

## Branches and releases

- CI runs on relevant pushes and pull requests to `master` and `beta`, and
  manually. Pushes and pull requests never create tags or releases.
- Release Beta runs manually on `beta` only. It publishes a `vX.Y.Z-beta.N`
  prerelease from the non-empty `## [Unreleased]` section of CHANGELOG.md.
- Release Stable runs manually on `master` only. It publishes `vX.Y.Z` from
  the matching non-empty `## [X.Y.Z] - YYYY-MM-DD` section.
- Keep release notes short and user-facing. Reserve Fixed for shipped bugs.
  Both channels must run fresh lint and tests before signing, verify the
  APK, and include the changelog text and URL in release-metadata.json.
- Changes under `.github/` require Dax's review. The existing release freeze
  remains in force until Kit lifts it. Do not publish a release or move
  `production` during the freeze.
