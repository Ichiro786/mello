# Selka: replace Tubio one complete flow at a time

Baseline: private CI run 49031051276, ARMv7 debug package app.tubio.debug, version 1.0.6-selka-preview. User confirmed installation and reported choppy navigation, oversized/poorly scaled sidebar icons, and rough Settings. Preserve the Duet design reference and both branding modes. Keep the current playback engine as the comparison baseline, not the final UI.

## Architecture and removal order

1. **Browse shell and Home.** One Kotlin/Compose owner for navigation, page state, and D-pad focus. Feed adapters hand off immutable UI models; rendering must not start network or synchronous preference work. Give the native shell a clear ownership boundary rather than leaving legacy Browse alive underneath indefinitely. Before removing the legacy flow, exercise Home load, profile switch, cold and warm launch, D-pad and Back focus restoration, signed-out onboarding, and child-mode restrictions.
2. **Search and Library.** Use cancellable requests bound to screen lifecycle, stable item keys and a single paging operation per source. Preserve voice search, signed-out search, signed-in subscriptions/history, and restoration after returning from playback.
3. **Settings.** Consolidate equivalent routes to one UI and explicit preference adapters. Branding changes must work in both directions; check persistence, TV tile and launch behavior before retiring legacy routes.
4. **Watch and Shorts.** Replace remote controls and overlays while holding the engine constant. Test Play/Pause, seek, quality, captions, queue, TV Back, and recovery from failed playback. After parity, consider an engine/data migration separately if measurements justify it.
5. **Delete unreachable implementation.** Remove superseded layouts, classes and dependencies only after checking entry points, runtime navigation and APK contents. Keep required native codecs and both branding options. Kotlin/Compose does not itself guarantee smoother frames or a smaller APK.

## Preview acceptance

Compare old and new builds on the same ARMv7 TV, display mode, account and content: cold launch to focusable Home, 20 repeat D-pad moves and rail transitions, Back from a playing video to the exact original card, Settings/branding, and 3 playback starts and seeks. Track frame timing/long frames rather than judging duration of animations alone. Compare raw APK size, ZIP artifact size, and installed footprint separately. Do not publish a public release or claim device speedups without evidence.
