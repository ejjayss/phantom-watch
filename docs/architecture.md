# Architecture

Three Gradle modules. `:app` is the Android shell and the engine; `:shared` is
the multiplatform UI and catalog; `:web` is the wasm shell.

| Module | Source root | Owns |
|---|---|---|
| `:app` | `app/src/main/java/dev/phantomwatch` | Android entry points, player engine, resolver, subtitles, downloads, auth, updates |
| `:shared` | `shared/src/commonMain/kotlin/dev/phantomwatch` | screens, navigation state, TMDB/catalog, settings, transport seams |
| `:web` | `web/src/wasmJsMain/kotlin/dev/phantomwatch/web` | wasm entry point, web player, web settings |

Dependencies point one way: `:app` and `:web` depend on `:shared`; `:shared`
depends on neither.

## Runtime flow

```
TMDB browse/detail ──► Resolve (5 min cache, in-flight dedupe)
                            │
                            ├─► providers.js in a WebView  (every enabled leg, parallel)
                            │     └─ formats + subs, ranked by the app
                            │
                            └─► pick order (__pwRank)  ──► ExoPlayer + MediaSessionService
                                                        └─► telemetry (one event per resolve)
```

## Packages

| Package | Main files |
|---|---|
| app shell (root) | `MainActivity.kt`, `AppRoot.kt`, `PhantomApp.kt`, `MediaEnhance.kt`, `UpdateInstallActivity.kt`, `DownloadReceiver.kt` |
| `app/ui` | `TabletDetail.kt`, `DetailPane.kt`, `ClipsScreen.kt`, `InboxScreen.kt`, `CommentsSheet.kt`, `Composer.kt`, `TrailerChrome.kt`, `PhantomInstallDialog.kt`, `WhatsNew.kt`, view models |
| `app/player` | `PlayerScreen.kt`, `PlayerStage.kt`, `PlayerViewModel.kt`, `PlayerPanel.kt`, `PlayerControls.kt`, `PlaybackWatchdog.kt`, `SubsController.kt`, `SubtitlePolicy.kt`, `Headroom.kt`, `TrailerBridge.kt`, `TorrentStart.kt` |
| `app/provider` | `Resolve.kt`, `Providers.kt`, `ProviderBridge.kt`, `JsProviders.kt`, `FormatOrder.kt`, `DeadHosts.kt`, `VoeExtract.kt`, `OracleLibrary.kt`, `TorrentEngine.kt`, `TorrentSource.kt`, `MagnetSearch.kt` |
| `app/subs` | `Subtitles.kt`, `OsSubs.kt`, `TranslateSubs.kt`, `MkvSubs.kt`, `PreRecorded.kt`, `DeepgramLive.kt` |
| `app/data` | `Resume.kt`, `Settings.kt`, `Downloads.kt`, `DownloadsRepository.kt`, `ResumeRepository.kt`, `SettingsRepository.kt`, `StoreMigrations.kt`, `WhatsNews.kt`, `DubPref.kt` |
| `app/core` | `RemoteConfig.kt`, `Telemetry.kt`, `CrashReport.kt`, `AppLog.kt`, `UpdateChecker.kt`, `UpdateNotice.kt`, `UpdateTrust.kt`, `Push.kt`, `PushArt.kt`, `ReplyReceiver.kt`, `Connectivity.kt` |
| `app/di` | `AppContainer.kt`, `LocalAppContainer.kt`, `PushGateway.kt`, `DefaultPushGateway.kt` |
| `app/social` | `Social.kt`, `GoogleAuth.kt`, `SocialPush.kt`, `TokenVault.kt`, `AccountRepository.kt`, `SocialRepository.kt`, `StatsCodec.kt` |
| `app/lan` | `LanServer.kt`, `LanShare.kt`, `LanPlaylist.kt` |
| `app/agent` | `AgentFunctions.kt`, `PlayRequest.kt` |
| `shared/ui` | `Browse.kt`, `BrowseState.kt`, `Nav.kt`, `Detail.kt`, `WideDetail.kt`, `History.kt`, `LiquidTabs.kt`, `Theme.kt`, `WindowLayout.kt`, `settings/*` |
| `shared/data` | `Tmdb.kt`, `Models.kt`, `Search.kt`, `Chart.kt`, `Aliases.kt`, `DetailCache.kt`, `SettingsKeys.kt`, `TmdbHost.kt`, `LanguageOrder.kt`, `Languages.kt`, `QualityOrder.kt`, `ResumePolicy.kt` |
| `shared/core` | `Http.kt` (android), `Net.kt` (common + wasm), `Log.kt`, `Loadable.kt`, `ResolveModels.kt` |
| `shared/lan` | `LanPage.kt` |
| `web/*` | `Main.kt`, `WebApp.kt`, `PlayerScreen.kt`, `PlayerPanels.kt`, `WebSettings.kt` |

## Decisions

Deployable services live together under `backend/`: `backend/server/` (resolver
and proxy), `backend/worker/` (telemetry D1 Worker), `backend/relay-worker/`
(relay in front of the box) and `backend/supabase/` (migrations). Each is
deployed from its own directory; the grouping is only a tree change and does not
move any deploy root. Root `assets/` is branding source; the provider bundle
stays in `app/src/main/assets`.

Provider legs are authored under `providers-src/` and bundled into
`app/src/main/assets/providers.js` by `node scripts/build_providers.mjs`; CI
checks the bundle is fresh. Legs run in a WebView behind the `pw` bridge.
`JsProviders` runs bridge calls on a pool of eight threads, keeps a separate
sandboxed view for `pw.exec`, and rebuilds the main view when an OTA script
changes. `pw.voe` uses `VoeExtract`'s disposable view on its own pool with one
thread. Native provider paths live in `OracleLibrary.kt` and the torrent files
(`TorrentEngine.kt`, `TorrentSource.kt`, `MagnetSearch.kt`). The pool of four
threads belongs to the trailer bridge in `TrailerBridge.kt`.

Timeouts for each leg come from `Providers.legBudget`: `paradise` 28 s, `hianime`
27 s, `allanime` 30 s, `pinoy` 22 s, `videasy` and `net79` 25 s, and 12 s for
the rest. `Providers.directAll` gives the whole resolve 40 s.

`__pwRank(formats, prefs?)` is the canonical pick order. The app asks the
bridge for it through `__pwSort(id, formatsJson, prefsJson)`, which passes the
saved audio and quality preferences; `scripts/probe.js` calls `__pwRank`
without prefs. The Kotlin copy in
`app/src/main/java/dev/phantomwatch/provider/FormatOrder.kt` only runs if the
sort call fails and implements the default order without prefs.
`app/src/test/resources/pick_order.txt` pins the default order on both sides.

Skip rules live in the same script. A leg that cannot serve the title returns
`{ formats: [], subs: [], skipped: true }`, and the app leaves skipped legs out
of telemetry. `scripts/probe.js` treats them as skips too. Titles with live
action used to report paradise as down and set off alerts that were not real.

The activity handles `configChanges`, so rotation does not recreate it and
Compose state survives. State that belongs to a screen lives in the composable;
only what must outlive the screen (resume position, crash report, cached config)
goes to storage. Subtitle state and the OS/AI pipelines live in
`player/SubsController.kt`. `player/PlayerScreen.kt` is still the biggest file
in the repo; `checks/quality.py` caps it through its static `LARGE_BASELINES`
entry, which currently sits above the file's actual line count. Lowering that
entry to match the file is policy, not enforced by the script.

An hdr stream makes SurfaceFlinger dim the sdr layers around the video too. On the
Honor a 3840x1600 BT2020_ITU_PQ buffer held the player window at 18.55 nits of white
with a dimmingRatio of 0.130132, so the theme and subtitles drew at about a seventh
of white for as long as the player was open. `player/Headroom.kt` holds the player
window at headroom 1 while it is open, and the video surface too unless the panel
reports hdr types and playback is fullscreen; the cap flattens hdr highlights, and
that is its cost. A panel with no hdr types is where the cap matters, so the test is
`supportedHdrTypes.isNotEmpty()`. `setDesiredHdrHeadroom` needs API 35, so the API 31
tablet behaves as before. Screenshots show none of it: screencap reads the sdr buffer
before the compositor tone maps it.

`shared/ui/Nav.kt` holds `Route`/`NavStack` and `BrowseState` drives it. Both
shells navigate with the same types: Android maps a title or source pick to
`Route.Player`, and wasm keeps a `Route.Player?` in `WebApp`.
`Route.navLabel()` is the one label for the back stack.

Release builds read `PW_RELEASE_*` and pin the release certificate in
`UPDATE_CERT_SHA256`. The update helper only installs an APK signed by the
installed app and, on release, by that exact certificate. CI does a smoke
build with a throwaway key and never distributes its APK. See [release.md](release.md).

## Testing seams

Pure logic is unit tested in the package of the code it covers (under
`app/src/test/java/dev/phantomwatch/`): the resolver cache, subtitle parsing
and ranking, the oshash vector, the MKV cue conversion, the config acceptance
rules, the pick order and the OpenSubtitles response parsing. Tests that cover `shared` code still live in
`app`; `shared/src/commonTest` covers `Route`/`NavStack` on the android host and wasm targets.
`org.json` is a stub in `android.jar`, so the unit tests depend on the real
`org.json` artifact, used only for tests and not shipped.

Provider logic is tested in Node (`tests/`) against the same fixture, because
the providers are JavaScript. The Worker has its own suite (`backend/worker/test.mjs`)
with a stubbed D1 and Telegram.

Network and UI are covered by hand on the device: there is no emulator in the
loop, so `adb` runs and the user checks playback.
