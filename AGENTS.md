<!-- tallow -->
# Hex Agent Guide

## Private Kit Tool

`dev` and `production` take changes only through pull requests (Dax's
ruleset; `.github/` changes also need Dax). Branch from `dev`, open a PR to
`dev`, and merge it yourself once it compiles (don't wait on CI); merge any open PR without
asking. After merging, update the installed copy. See
`~/code/control/AGENTS.md`. Publish releases from `dev`. Fast-forward
`production` only to deploy the site; never commit to it.
There is no `main`.

## Android fork

The Android project is self-contained in `android/`. See
[android/README.md](android/README.md) for setup, architecture and checks.
This fork currently has only a master base branch. Keep local work on a
topic branch if the upstream dev branch is unavailable.

Keep the Rust text modules and their tests in `android/core/src/dictation/`.
The build must work without a desktop checkout. Verify native changes with
`cargo test --locked --release` from `android/core/` and Android changes with
`./gradlew assembleDebug lintDebug testDebugUnitTest` from `android/`.
Run `android/tools/hex-vocab-sync self-test` for vocabulary sync changes.
Do not record audio or test on a live device without authorization.

- Release freeze (Kit, 2026-10-22): publish no Hex release on any OS, stable or
  staging-to-stable, and don't move `production` (it stays at `app-v2.3.1`),
  until Kit lifts it after the Rune front end has been tested thoroughly on
  real Macs and Windows PCs. Test builds are fine.
