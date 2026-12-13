# Mello for Android TV

Mello is a private Android TV development project with a Kotlin/Jetpack Compose interface and the inherited Tubio playback engine. This branch contains the actual application and library source, not a stack of patches.

- Start with [the development guide](docs/MELLO-DEVELOPMENT.md) for modules, SDK, build, and TV checks.
- Read [AGENTS.md](AGENTS.md) for contributor boundaries.
- See [license](LICENSE), [upstream notices](NOTICE), and [SmartTube's license](LICENSE-SMARTTUBE). Vendored components keep their own notices.

The Lite work removes optional on-device Music analysis, not regular video or music playback. The two Music analysis models are not needed for this variant. Run `bash tools/mello-assets.sh` once to restore the original fallback artwork from its pinned upstream source before building. Mello’s own branding is already checked in.

This is development source, not a public release. The presence of source and passing build tests do not certify playback or remote behavior on every TV.
