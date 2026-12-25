# Mello TV acceptance checklist

**Status — unrun.** Use a separate copy for each TV and build. These checks follow the current source. Keep the two videos and reports separate. The Sony is the performance floor. No ADB required.

| Run detail | TCL 43″ | Sony Bravia 2 55″ |
| --- | --- | --- |
| OS and RAM | Android TV 11, API 30, 2 GB | Android 14, API 34, 2 GB |
| Baseline build / candidate build | — | — |
| Installed ABI / refresh rate | — | — |
| Network type / test date | — | — |
| Device video timestamps / redacted report | — | — |

Use the same account, network, remote, display mode, and videos on both builds. Use local labels A, B, C for videos. Keep names, history contents, video URLs, QR codes and account screens out of shared recordings. Record failures and retries separately. A missing metric stays unmeasured.

## What to measure

| Metric | Owner's earlier TCL run | Target | TCL candidate | Sony baseline | Sony candidate |
| --- | --- | --- | --- | --- | --- |
| Cold start | 6,977 ms | <3,000 ms on Sony | — | — | — |
| Browse jank | 71.9% | <10% | — | — | — |
| PSS | ~261 MB | <220 MB | — | — | — |
| VOD time to first frame | Legacy SABR 2160p, 469–1,195 ms | Typical <800 ms | — | — | — |
| Seek latency | Reported medians 387–1,748 ms | Median <500 ms | — | — | — |
| Rebuffers | 0 | Compare count and duration for equal play time | — | — | — |
| Media3 SABR | ERROR_CODE_UNSPECIFIED, no playback | First frame, sustained A/V and seeks on both TVs | — | — | — |

Record the app's actual timing boundaries, jank definition, frame count and sample counts alongside the numbers. If a definition changes, rerun the baseline with the same measurement before quoting a delta. Judge focus, motion and synchronization from the TV video even if the counters look good.

## Run on each TV

1. **Install and start.** Record the current version and one non-sensitive preference. Install the correct signed candidate over the baseline without clearing data. Stop on a signature or version conflict. Verify one Mello launcher entry, preserved sign-in and preference. For five cold trials use Android TV Settings → Apps → Mello → Force stop, then launch from the TV launcher. Time to first usable focused Home card. Separate first run after upgrade from later launches.
2. **Home and Browse.** With a populated cache, open Home, hold Right through ten cards, reverse, move Down through five rails and return. Repeat three times. Watch the focus ring throughout. Hold OK or press Info for View all, scroll beyond the first page, press Back once and check rail and item restoration. Expect one Home load, visible cached content during refresh and no focus jumps. Record jank during this route and PSS after settling, then again after returning from playback.
3. **Inline preview and motion.** Pause on a playable Home card with sound at a safe volume. Check that only the settled card starts and sound is on by default. Scroll, change rail, enter Settings and press the system Home key in separate trials. Each must stop the preview and audio. Open the playing card and watch the transition to fullscreen for flashes, overlapping audio or a second player. Repeat with Settings → Accessibility → Reduce motion, then separately with Settings → Playback → Home previews and Preview sound disabled.
4. **Search, Channel and detail.** Enter a query by remote and keyboard, edit it, choose a result, open its channel and a video, then return to the query. Check empty results, retry after network loss, and focus after dismissing the keyboard. Enter a video from an external link and verify Back returns predictably. Check for old screens or menus on each path.
5. **Playback comparison.** Use a short VOD A, a 2160p-capable VOD B and a live stream C. Compare the existing SABR path with the Media3 bench on the same VODs where available. Record actual engine, resolution, codec, decoder and any fallback. Make five starts per VOD per engine and ten alternating forward/backward seeks away from endpoints. Record median, range and failures. Play B for ten uninterrupted minutes, then test network interruption and recovery separately. Check audio sync and dropped frames. On C test the live edge and DVR limits if supported.
6. **Overlay.** In normal VOD playback with the default key mapping, press Up from the transport buttons to focus the seekbar. Press Up again and verify the entire overlay hides while playback continues. Down must restore visible focus. Press Left then Right and hold each to inspect preview, direction and bounds. Test OK for pause/resume and menu selection. Change quality, audio, captions and speed on content offering each. From a submenu, press Back one layer at a time through the parent menu, overlay, player and original card. Check that no key triggers two actions.
7. **Other inputs.** Hold OK on a visible control for More. Check that neither playback nor Like toggles on release. Try Play, Pause, Play/Pause, rewind, fast forward, Captions, Channel +/− for next and previous, and digits 0, 5, 9 for 0%, 50%, 90% of VOD. Test Space, C and Q on a keyboard. Record key, context and observed result. Mark keys the remote cannot send as unavailable. Repeat overlay tests with keyboard arrows, Enter and Escape, then touch or pointer where supported. Check for lost focus after each input change.
8. **Shorts and Music.** Play consecutive Shorts, return to the same list position, switch to Music and verify sound, queue navigation and media controls. Exercise existing background or miniplayer paths where supported, return to fullscreen and exit. Confirm that only one stream is audible and no preview steals playback.
9. **Library and History.** Check a recent Short, a short-duration regular video, an older watch beyond item 50 and a known unavailable item if present. Page through to the server end, retry one interrupted page and return from a deep item. Check order, repeats, omissions, honest unavailable states and focus restoration. Repeat paging for Likes, Watch later, Playlists, Subscriptions and Channel. Distinguish a failed page from the end.
10. **Settings and account.** Visit each group and submenu, search for preview and sound, change each, return and verify persistence. For a restart-required setting test defer and explicit restart. No spontaneous restart. Test sign-in cancellation, an expired QR, retry and successful completion on a test account. Check the update checker without installing an update. Repeat Home, Search, Library and playback offline, then reconnect and retry.
11. **Diagnostics.** Follow the steps below. Verify the report link stops working after you leave Diagnostics. Check the exported file opens and includes build, device class, engine, timing samples and failure details. Reject any export containing tokens, cookies, headers, request URLs, raw payloads, QR codes, personal identifiers or watch history. Do not share a failed privacy check.

## Motion and playback layers

Unrun until both TVs have done it. Run on the baseline first for the comparison rows, then install the candidate over it. Film the screen at 60 fps where the phone allows and judge by the film.

| # | Screen and exact gestures | Pass | TCL | Sony |
| --- | --- | --- | --- | --- |
| M1 | Home: tap Right 10 times quickly, then Left 10 times; then hold Right for 3 s and release | Ring moves on every press, scroll keeps gliding between quick taps, no stall or snap-back | — | — |
| M2 | Home: tap Down through 6 rails and Up again | No blank rail that stays blank, no focus jump, titles never shift or resize | — | — |
| M3 | Home: rest on one card for 3 s, then tap Right | Preview starts only after the rest (about 1.4 s on 2 GB) and stops at once | — | — |
| M4 | Search results, Library, History (View all), Subscriptions, a Channel, a playlist: move focus across 2 pages of each | Same as M1; text keeps its size; new pages do not move the focused card | — | — |
| M5 | Rail: Left from any first card; Settings and each submenu: Down to the bottom and Back | Rail opens without a hitch; Back returns to the row you left | — | — |
| M6 | Shorts, Music, sign-in code screen: open, move, leave | No stutter on entry or exit; no old-style screen appears | — | — |
| P1 | Playing, overlay hidden: press Right once | Small “+10s” at once, then the seek bar with a storyboard frame | — | — |
| P2 | Overlay hidden: double-press Right; then keep tapping, under half a second apart | Only the pill, reading +20s, +30s…; no title, buttons or seek bar; one jump after the last press | — | — |
| P3 | Overlay hidden: double-press Left | As P2 with −20s | — | — |
| P4 | Overlay hidden: hold Right for 5 s | Seek bar appears and the step grows from 10 s to 60 s | — | — |
| P5 | Overlay hidden: press Up; press Down; press Up twice | Nothing; overlay with seek bar; back to hidden | — | — |
| P6 | Overlay hidden: press OK twice | Pause, then resume | — | — |
| P7 | Transport: move to the speech bubble beside Like, press OK | Comments sheet at the right, video keeps playing. Down pages, OK opens a thread, Back returns to the speech bubble | — | — |
| P8 | Transport: the sliders button (Playback settings) | Sheet opens at once. Change quality, audio, subtitles, speed; each returns to the sheet on the same row | — | — |
| P9 | In Quality inside the sheet: press Back three times | Sheet, then controls, then hidden overlay, one step per press | — | — |
| P10 | Sheet → All advanced settings; More → Playback settings → Back | Advanced dialog opens over the video; Back order is sheet, More, controls | — | — |
| P11 | Remote media play/pause, next, previous, Channel +/−, digits 0, 5, 9, Menu | Each acts once | — | — |
| P12 | A live stream: double-press Left, open comments | Seeks within the live window; live chat toggles as before | — | — |

After M1–M5 and again after P1–P10, export the diagnostics report. Copy these `uiPerf` lines for each TV and build: the `tier=` line (expect `LOW` on both), `cold start`, every `browse …` and `player …` line (frames, janky %, p50/p90/p99, PSS), every `playback ttff=…` line and `events …`. `advanced_settings_embedded` or `_native` records which route P10 took; any `menu_failed_…` is a defect to report with the step number.

## Collect the reports without ADB

1. Use an install-over candidate from the change job with diagnostics enabled. Open **Settings → About Mello → Diagnostics**. This route is build-gated. If absent, check the artifact before testing.
2. Export once after cold start and the Home route, before long tests roll older frame windows out of the report. Use **Export report (QR)**. On a trusted private network, scan the code with a phone on the same LAN. Leave this screen open until the JSON downloads. The link uses local HTTP. Keep the QR and URL private. Leaving this screen shuts the listener and active connection.
3. Signed in, run **Run History audit**. Keep the page open to completion. Check the stop reason, raw, kept, Shorts, unavailable, dropped and projected Library counts. Compare against actual History → View all. A repeated or missing cursor, sign-in error or cancellation is incomplete. Server inventory can change between runs.
4. Run **Bench: legacy engine**, wait for Diagnostics to return, then **Bench: Media3 engine**. Keep the default reference set identical on both devices. Each entry allows up to 25 seconds for a first frame, watches for 20 seconds and attempts three VOD seeks six seconds apart. The Media3 diagnostic activity uses scripted controls. Test the interactive overlay separately in ordinary Watch.
5. Export again. Save private copies labeled by TV, build and route. Verify the actual source for each session, especially Media3 with the SABR label. Missing availability, a fallback, a timeout or an error cannot pass the gate. Some reference streams may be unavailable. Inspect reports before sharing. Send only redacted reports and cropped, timestamped TV video through a private channel.
6. The cold counter ends at the first Compose frame. Include the later time to usable focus from video. Jank counts frames over 1.5 display periods, excluding first draw. PSS is a snapshot. Distinguish engine preparation to first frame from button press to first frame and seek-ready latency from the time a new picture is visible. Record missing samples separately.

## Investigate discrepancies

The supplied TCL History totals reconcile through filtering. Of 2,916 raw entries, subtracting 1,891 flagged Shorts and 27 heuristic exclusions leaves 998. Only 919 were shown. Trace the remaining 79 through mapping, availability, deduplication, paging and rendering before assigning a cause. Count occurrences separately from distinct videos and currently visible rows. A later live account snapshot can legitimately differ.

Keep the ExoPlayer 2.10 fork until the Media3 SABR path is demonstrated on both TVs. A fallback success cannot prove that Media3 played the stream. For a failure record the stage, sanitized cause types, selected format and decoder, response status and structural counts, plus whether a first frame appeared.

| Failure or observation | Build / TV | Screen and input sequence | Expected and actual | Video time / report section |
| --- | --- | --- | --- | --- |
| | | | | |
