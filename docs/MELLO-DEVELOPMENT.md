# Working on Mello for Android TV

This is the Mello codebase assembled for the private Android TV test candidate. It contains a Kotlin/Jetpack Compose TV interface on the existing Tubio playback stack. Not all inherited code has been rewritten, and a green Gradle build is not a physical-TV playback test.

## Where to start

- **TV app and navigation**: `smarttubetv/`. The expressive UI and state layers live below the `app.tubio.expressive` package. Start here for Browse, Watch, Settings, Profiles, and D-pad behavior.
- **Music**: `music/`. Its embedded app is a separate Gradle module. Preserve account-owner boundaries and avoid enabling experimental account-backed writes while changing the UI or model packaging.
- **Playback and YouTube services**: `MediaServiceCore/`, the TV app's player integration and its shared modules. Mello's UI and its inherited playback engine can be worked on independently.
- **Shared TV infrastructure**: `SharedModules/`. The inherited service modules resolve this same vendored copy. Check the Gradle includes before moving code.

## Build and check

Clone into a clean parent directory with no sibling `SharedModules` or `MediaServiceCore` checkouts; the inherited Gradle settings prefer sibling copies when present. Use JDK 21 and the Android SDK. The RC build used a checksum-verified Gradle 9.8.2 launcher, Android SDK platforms 36 and 37.0, Build Tools 36.0.0 and 37.0.0, NDKs 21.0.6113669 and 27.0.12077973, and CMake 3.22.1. Use Android Studio's Gradle support or a trusted Gradle 9.8.2 installation. The GitHub Actions build resolves remote dependency artifacts; the source tree is not an offline SDK/Maven mirror.

Before building, run `bash tools/mello-assets.sh` to restore the inherited fallback artwork from the pinned upstream commit. It checks sizes and SHA-256 and refuses to overwrite non-matching files. Mello’s own artwork is already in Git. The default Lite build does not need the Music AI model files. For a separate full Music AI developer build only, run `bash tools/mello-models.sh` and pass `-PmelloMusicMl=true`. The helper puts the pinned models in `music/app/src/fullMusicAi/assets/`, not in the default source set.

For an unsigned RC-style compile from the repository root:

```bash
gradle --no-configuration-cache \
  -Pandroid.onlyEnableUnitTestForTheTestedBuildType=false \
  -PmelloUnsignedRelease=true -PexpressiveTv=true -PexpressiveWatch=true -PtubioArmv7=true \
  :smarttubetv:testReleaseUnitTest --tests 'app.tubio.expressive.*Test' \
  :smarttubetv:assembleRelease
```

The previous RC also ran eight targeted Music test suites under `:music:testReleaseUnitTest`. Its recorded workflow built an **unsigned** APK; signing for TV testing was separate. Never commit a signing key, password, local SDK path, or credentials. Do not weaken the tested profile isolation, updater, native payload, or signature gates just to get a green build.

## Diagnostics and the Media3 player core (Phase 0/1)

- `core/player` (Gradle `:core-player`) is the Media3 player core: source selection mirroring the
  legacy order, the SABR source ported to stock Media3, and engine-neutral playback metrics. In
  Phase 1 only the gated diagnostics route uses it; the legacy player still plays everything.
- Build with `-PmelloDiagnostics=true` to add Settings › About › Diagnostics: device/codec/display
  report, History audit, the scripted bench on both engines, and a redacted report served on the
  LAN (random token URL, shown as a QR, only while the screen is open). Without the flag the
  screens finish at once and the link is hidden.
- The report holds counts, labels and device facts only, and passes `Redaction.scrub` last.
  Never add tokens, cookies, account names, e-mail addresses or the account's own videos to it.
- CI: `tools/size-gate.py` compares the signed change APK with the main baseline;
  `tools/deletion-gates.py` reports which legacy modules may go. Device evidence for a gate is
  written to `docs/deletion-gates.json` by a person after a TV run, never from CI or an emulator.

## Provenance and review

[RC1 input inventory](RC1-INPUTS.json) records exact pinned upstream and intentionally omitted files. Proprietary fallback artwork and optional model weights are restored separately. Old upstream CI definitions, promotional assets, captured API fixtures, credential-like upstream auth test fixtures, and unrelated ExoPlayer media fixtures are not part of the imported tree. The Mello app code and selected RC test suites remain. Preserve all notices, and consult the inventory before trying to run a separately omitted legacy test.

- [Private ARMv7 test build #20](https://github.com/Ichiro786/selka-tv/actions/runs/49138426612), workflow `b5d08270ace1c4198f51603874c8cd64a0e3bd73`, product input `23a529ec96a582ac5b0d4f4eb06af85dab3acb19`.
- Tubio `9d45601c912789c869003fd33ae770594657e635`, MediaServiceCore `04c8dff1c433a31590953d3e667ab62cb978bb84`, both SharedModules checkouts `3ba376dd50714984705314680d9a28a24c06a96d`.
- First smoke test on supported Android TV hardware: cold launch, D-pad focus, Back from Watch to the selected card, playback, and Settings. Then test Profiles and Music separately. A build or isolated test does not establish hardware performance or account parity.
