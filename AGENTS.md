# Mello contributor guide

- Work from this checkout, not the historical reference patch branch. Use a topic branch and keep patches narrow.
- UI and D-pad navigation: `smarttubetv/`, especially the `app.tubio.expressive` package. Do not conflate Compose UI with an entirely new player.
- Music: `music/`. Keep video and ordinary Music playback independent of the optional analysis engine. Do not introduce model dependencies or ONNX runtime back into Lite by accident.
- Playback and providers: `MediaServiceCore/` and `SharedModules/`. Check actual Gradle wiring before copying or adding dependencies.
- Verify the entry point you change: relevant JVM tests for logic and a TV install/playback check for runtime claims. For sender-side verification, record the exact APK ABI, artifact, signature state, and test limits.
- Keep profile isolation, app update guards, D-pad Back/focus behavior, and existing branding intact. Preserve third-party notices and never commit private signing keys, accounts, personal logs, or machine configuration.
- See [the development guide](docs/MELLO-DEVELOPMENT.md) for build commands and provenance.
