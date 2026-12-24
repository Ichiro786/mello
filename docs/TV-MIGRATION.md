# TV migration ledger

Source audit at main 9f40c1a plus draft e65df24. The draft targets caafe47, the second parent of main, whose tree is identical to main. Integrating main into the draft retains its six commits and changes no source. Target the existing draft at main when authenticated. No evidence from a device was added.

## Entry points and acceptance gates

| Area | Observed dispatch before migration | TV acceptance before removal |
| --- | --- | --- |
| Start and Browse | SplashActivity → BrowseActivity inflates fragment_main unconditionally. BrowseFragment initializes BrowsePresenter. ExpressiveBrowse then hides its view. | Launch, external section, protected profile, crash recovery and account changes must restore the right destination without a second Home observer. |
| Home | HomeFeed subscribes independently to homeObserve, with guest alternatives. HomeSnapshot holds display data. | First usable focus, rails, View all, resume, back to card, audible preview with one decoder, offline recovery. |
| Search | SearchScreen, SearchKeyboard and SearchPager handle in-app input. MoreScreen also calls SearchPresenter. Global suggestions disabled in release. | Remote and keyboard, clear, retry and account switch. Keep global suggestions disabled until scoped. |
| Library and History | CollectionFeed takes one emission, VideoGroup.add suppresses repeats, blank titles disappear, two empty continuations can stall. BaseMediaGroup applies Shorts flag and duration heuristic. | Keep watch occurrences and unavailable rows through terminal continuation. Respect explicit blocks. Verify counts separately from the viewport. |
| Likes, Watch later, playlists | playlistSource filters empty groups, playback queue uses loaded items. | Check multiple groups, server order, failed pages, private and empty playlists. |
| Subscriptions, Channel, detail | Subscriptions and DetailStack consume provider groups with fallback to VideoActionPresenter. | Channel tabs, navigation between related items, paging and Back to selected row. |
| Shorts | ShortsBrowse and ShortsChrome use the video player. | Vertical navigation, orientation, media keys and return focus. |
| Music | TubioMusicLauncher enters the embedded Music module with its own Media3 session. | Verify queue, audio focus, background return and owner isolation. Keep Lite free of analysis models. |
| Settings | SettingsScreen → MelloSettings, PlaybackSettings and presenter dialogs. MainUISettingsPresenter restarts on close. | Search, per-profile writes, restart consent, PIN, child and accessibility restrictions. See settings index. |
| Profiles and sign-in | AccountSelectionPresenter, MelloProfiles, MelloSignIn, SignInFlow and native entry points coexist. | Expiry, retry, revoke old callbacks, locked account, guest and round trips. |
| Watch | PlaybackActivity and PlaybackFragment own surface and presenters. WatchBridge samples at 250/650 ms and can hand off to native dialogs. | Seek focus and Up, CC, audio, speed, quality, live, related, media keys, background and PiP. |
| Diagnostics | DiagnosticsActivity and PlayerSpikeActivity are build gated. BenchScript uses the same reference list. | Confirm engine, selected source, first frame, error stages, redacted export and LAN server shutdown. |

## Engine and deletion decisions

* Production SABR lives in exoplayer-amzn-2.10.6 and is selected by VideoLoaderController. Keep until both TVs play the Media3 reference set with comparable performance. A successful non-SABR fallback is insufficient.
* The draft port in core/player uses MediaSourceBuilder, stock Media3, custom SABR chunks, UMP parsing and extractor adapters. Media3SessionListener exports the outer code only. The TCL code alone cannot identify a cause.
* Music uses Media3 with nextlib 1.11.0-0.14.0. Keep FFmpeg pending codec evidence. Keep Cronet pending network measurements.
* Keep legacy implementations needed for protected accounts, obscure actions or system intents until the replacement passes the same restrictions. No source or UI deletion follows just from compiling. tools/deletion-gates.py remains advisory. Its file-existence probes do not establish build success.
* The 50-item cap belongs to VideoStateService local resume state. Remote paging and the 79-entry difference are separate questions. No attribution without page counts.
* Phase 0 already removed generator token logging and fixed the main-thread exception filter. Audit remaining warning/error and report paths separately.
* The supplied snapshot contains no 271-row inventory. SETTINGS-INDEX.md records static string references by presenter, including headings, actions and explanatory text. Dynamic categories require runtime enumeration. Do not treat the count of references as a count of toggles.
