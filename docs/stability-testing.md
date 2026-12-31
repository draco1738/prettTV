# Repeatable stability checks

[prettTV](../README.md) / [Documentation](README.md) / Stability testing

Use these checks to reproduce build validation, artwork failures and remote navigation behavior. For recorded outcomes, see the [validation record](validation.md).

**0.4.1** changes Home-return work, remote shortcuts, Inputs audio-device access, app-removal behavior and update recovery. The requirements below describe repeatable checks; the [versioned validation record](validation.md) identifies actual outcomes and scope. Historical sidebar results remain valid only for their recorded versions.

The earlier approved one-hour soak belongs to its historical release record. It is not a fresh 0.4.1 soak. Read the exact native run counts and completed checks from the current version's validation entry; an expected runner count or a dispatched test command is not a passed result.

| Check | What it covers | Device requirement |
|---|---|---|
| [Build checks](#build-checks) | Unit tests, lint and test APKs | Computer only |
| [Artwork fault tests](#artwork-fault-tests) | Decode failures, queue completion, cancellation and cache recovery | Authorized ADB device |
| [Force-stop app-menu tests](#force-stop-app-menu-tests) | Eligibility, confirmation, cancellation, recreation and recovery-busy handling | Idle authorized test device |
| [Navigation and lifecycle](#navigation-and-lifecycle) | Focus, process continuity, cold Home and stop/return | Idle TV on the selected layout |
| [Scrolling comparison](#comparing-scrolling-changes) | Frame statistics and row-navigation regression | Idle TV on the selected layout |
| [Final feature-release gate](#final-feature-release-gate) | All-layout stress, lifecycle, failure checks and a one-hour soak | Idle TV and isolated fixtures |

Passing these bounded tests does not establish indefinite uptime or a sustained frame rate. Keep raw reports local: they can contain content identities and installed-app names.

## Automated Split checks

The `split-visual` CI job uses a headless Android guest on a GitHub-hosted Linux runner. It installs the separate stability app and test APK, runs only the detached Split fixtures and checks the instrumentation result and both PNGs. The files are synthetic and contain no account or TV data. Download the `split-visual-results` artifact to inspect the screens and guest logs.

To verify existing fixture images locally, run `java -Djava.awt.headless=true tests/split/SplitVisualCheck.java <directory>` with the two files `split-1280.png` and `split-1920.png` in that directory. The checker verifies stage dimensions, gutters, titles, service labels, episode codes, thumbnail positions, progress lengths and shortcut glyphs. On-device D-pad timing and audio routing still require hardware validation.

### Remote-button checks (0.4.1)

Build the isolated `stability` target and its instrumentation APK, install both on an authorized idle test TV, then run:

```sh
adb -s TV_SERIAL shell am instrument -w -r -e settingsKeysOnly true dev.zane.pretttv.stability.test/fi.jommi.rivi.StabilityInstrumentation
```

This targeted suite expects Netflix, Prime Video, HBO Max and TV Bro installed so it can resolve their TV activities. It records the launch intents without opening those apps, keeps the test Accessibility service disabled, and never enables stock Home. Require an explicit `SETTINGS KEYS PASS: 9 Android tests` and instrumentation success. Remove only test packages installed by your test run; use exact package-name checks because the runner starts with the target package's name.

Separately verify the real remote, including a complete press, a held press, Settings, Home and a game controller if one is used. Injected ADB keys do not traverse Android's Accessibility input filter and cannot substitute for this physical check.

Do not force-stop the owner's prettTV package to simulate a cold start while its Accessibility helpers are enabled. Android removes those components from the enabled-services setting; an ordinary signed package update follows a separate rebind path. The stress harness refuses cold cycles in that state before sending input and rechecks before each force-stop. Use `-RestartCycles 0` for production navigation checks and an isolated installation for cold-start coverage. Verify helper binding after an update; if the owner disabled a helper, leave it disabled and use Android's Accessibility settings for any deliberate re-enabling. The remote helper cannot retrieve window contents and does not record key events; the separate RBTV handoff helper has its own permissions.

### Software-review checks (0.4.1)

With the isolated target and runner installed on an idle TV:

```sh
adb -s TV_SERIAL shell am instrument -w -r -e reviewOnly true dev.zane.pretttv.stability.test/fi.jommi.rivi.StabilityInstrumentation
```

Require `SOFTWARE REVIEW PASS` and instrumentation success. The suite covers remote-key handling and TCL-only double-Mute passthrough; Inputs actions, Bluetooth state/focus handling and native fallbacks; exact metadata identity, bounded Rabbit Hole continuation and stale discovery sources; episode eligibility, interrupted installer sessions, compact-card raster equivalence, artwork clipping, Home returns, and A/B/C navigation at normal and enlarged text. It never changes Bluetooth state. Installer tests create only their own isolated sessions, preserve a pending Android confirmation without opening or approving it, and clean up those sessions afterward.

Home-reset timings compare injected UI-thread work in a populated fixture with a full rebuild. They do not measure physical remote transport latency. Discovery tests invoke the registered receiver callback and exercise real Activity stop/start; they do not impersonate an OS-protected package broadcast or uninstall an owner's app.

## 0.8.0 Home and recovery

Use a dedicated test device or an agreed idle session. Capture the serial, installed package, version code, signer, current Home, selected audio route and screensaver locally. Do not commit viewing records, real account screenshots, serials or personal preferences. Stop if the target is ambiguous, playback is active or the installed signer differs. Leave the owner’s remote and accessibility settings alone.

After the isolated stability app and test APK are present, this subset runs against the test package only.

```sh
adb -s TV_SERIAL shell am instrument -w -r -e personalHomeOnly true dev.zane.pretttv.stability.test/fi.jommi.rivi.StabilityInstrumentation
```

Require the per-case results, final **PERSONAL HOME PASS** count and successful instrumentation completion. Run the full isolated suite as well. Validate the following on the exact signed build before promotion.

| Check | Pass condition |
| --- | --- |
| Guest session | Enter Guest mode with personal results open earlier. Reopen Search, sleep and resume, then restart Home. No prior query, titles, Undo or recent apps appear. End the session and confirm original settings, Watchlist and playback evidence survived. |
| Viewing order | An observed episode moves to the front across providers. A shared-account update alone cannot displace it in This TV only. Mark a title Not mine, undo it, then verify restoration through Review exclusions. |
| Direct play | Verify the actual title, episode and provider after selection. A missing destination opens the provider or reports unavailable. An unverified alternative requires a deliberate choice. |
| Artwork and focus | Check A, B and C at both interface sizes. A hidden episode exposes no synopsis, thumbnail or previous card image. Started episodes stay recognizable. Quiet motion leaves artwork fixed. |
| Physical remote | Single Home returns immediately. Check double Home and the hold-OK fallback. Hold left and right to both ends. Back dismisses the switcher. Repeat the volume, mute, dedicated keys and Settings checks with the existing helper configuration. |
| Audio and idle | Confirm each available preset with actual sound and route readback. Disconnect a device and verify failure is explicit. Check the clock preview and minute change. Confirm the prior system dream still runs. |
| Recovery | Enter and exit Safe Home without changing Home role or user data. Run crash fixtures only on the isolated package. Verify Smart cleanup shows unknowns and that Cancel preserves files. |
| Upgrade and recovery plan | Preserve the signed previous build and settings export. Test matching and mismatched channel metadata offline. Exercise refusal paths before any authorized update. Do not assume Android accepts an in-place downgrade. Use Safe Home or a higher-code corrective build if rollback would require deleting data. |
| Performance | Run the [benchmark comparison](../bench/macrobenchmark/README.md) and a one-hour navigation and lifecycle soak. Record timing, failed inputs, memory trend and any crash or ANR. |


## Build checks

Use **JDK 17**, **Android SDK 34** and **build-tools 35.0.0**:

```sh
cd launcher
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease :app:assembleStability :app:assembleStabilityAndroidTest :testapp:assembleDebug
```

Use `gradlew.bat` on Windows. Tests do not add runtime libraries to the release APK; test fixtures and the instrumentation runner are absent from it.

## Artwork fault tests

For the 0.5.2 image scheduler, windowed shelves, memory retention and navigation regressions, pass `-Suite Lightweight` to the script below. Require `LIGHTWEIGHT PASS` with instrumentation success. The default `-Suite All` includes these checks and the broader fault suite. Build `:testapp:assembleDebug` as well as the target/runner: the scripts install and remove that isolated fixture for app-action checks.

From the repository root, with PowerShell 7 and an authorized ADB device:

```powershell
./tests/android-fault-tests.ps1 -Tv '<serial>' -OutputDirectory '<local-results-directory>'
```

The script temporarily installs an isolated target and test runner, executes the Android fault suite, and removes both packages in `finally`. It refuses to replace pre-existing test installations. Read the reported test count from the current run rather than carrying forward an older release's count.

| Fixture or check | Required behavior |
|---|---|
| Valid/large images, corrupted bytes, oversized streams, delayed responses | Exercise image loading and failure handling |
| Queue of 100 requests | Every accepted or rejected request finishes |
| Screen replacement and closure | Zero late callbacks |
| Cache recovery | Uses only the isolated target's cache |
| Attached card focus and lifecycle | Rapid reversal cancels stale motion; hidden/detached cards settle and recover |
| Native card raster checks | Artwork moves within covered bounds while text, progress and outlines stay fixed; contained portraits remain visible |

<details>
<summary>How the fault tests stay isolated</summary>

The `stability` variant uses `dev.zane.pretttv.stability`, has no Home/app-launcher intent filter, and contains the generated artwork fixture provider. The owner's release package and preferences are not used by these tests.

The fixture provider runs inside the same sandbox because the TCL's cross-app autostart policy blocks an externally hosted test provider. No TV policy is changed.

</details>

## Force-stop app-menu tests

After the build command above, use an **idle authorized test device** and PowerShell 7. Set `ANDROID_HOME` to the SDK root (or pass `-Aapt '<path-to-aapt2.exe>'`), then run from the repository root:

```powershell
./tests/android-force-stop-tests.ps1 -Tv '<serial>' -OutputDirectory 'E:/TV-validation/force-stop'
```

The runner verifies the APK package IDs, temporarily installs the isolated stability target, instrumentation runner and `fi.jommi.rivi.testapp` fixture, and runs only `forceStopOnly` checks. It requires an explicit `FORCE STOP PASS` result with at least seven tests, including the recovery-busy regression. It refuses to overwrite any existing test installation and removes only packages this invocation installed, with removal verified in `finally`.

These tests open native screens and exercise long-press menus, confirmation, held-key protection, cancellation, activity recreation and missing-setup fallback. **They do not force-stop production apps, configure debugging or execute stock recovery.** Positive-action tests have no recovery plan in their isolated sandbox and must fail before connecting. Keep the TV and remote idle; results are written to the chosen E: directory. `-Adb` and `-Port` select an existing authorized ADB connection.

## Navigation and lifecycle

Leave the TV idle with the selected layout visible and prettTV already configured as default Home. Use `-Layout CINEMA`, `QUIET` or `BALANCED` to assert the expected layout. The stress, lifecycle and soak harnesses require an absolute output directory on E:. Do not run these tests while someone is watching.

```powershell
./tests/stress-home.ps1 -Tv '<serial>' -Cycles 15 -RestartCycles 0 -OutputDirectory '<local-results-directory>'
./tests/lifecycle-home.ps1 -Tv '<serial>' -FixtureApk './launcher/testapp/build/outputs/apk/debug/testapp-debug.apk' -Cycles 10 -OutputDirectory '<local-results-directory>'
```

All scripts accept `-Adb '<adb-path>'` and `-Port <adb-server-port>`.

| Script | Actions and checks |
|---|---|
| `stress-home.ps1` | Sends D-pad directions, Back and Home without opening media or selecting settings. Checks focus and process continuity each cycle. Use `-RestartCycles 0` while prettTV Accessibility helpers are enabled; positive cold-cycle counts are refused before input because force-stop disables those helpers. Otherwise cold cycles force-stop only prettTV and verify its return. |
| `lifecycle-home.ps1` | Temporarily installs a do-nothing fixture app, verifies Home stops, returns with Back, and checks the same focus, viewport and process. It never force-stops prettTV. Removes the fixture afterward and refuses to overwrite an existing installation. |

No launcher is disabled or uninstalled. Foreground guards stop further input when another app becomes active. Timing includes ADB overhead and measures a focusable Home, not complete artwork or playback readiness.

After a run:

- Check the crash buffer and Android exit reasons. Package-update and test-requested force-stop exits are expected; crashes and ANRs are not.
- Compare preserved preference values before and after temporary app tests, excluding transient focus.
- Keep raw device reports outside the repository.

## Comparing scrolling changes

With the TV idle on C Balanced, run the same route on the old and new signed release:

```powershell
./tests/measure-home-motion.ps1 -Tv '<serial>' -OutputDirectory '<local-before-directory>'
# Install the candidate release, then repeat with a separate after directory.
./tests/measure-home-motion.ps1 -Tv '<serial>' -OutputDirectory '<local-after-directory>'
./tests/verify-row-navigation.ps1 -Tv '<serial>' -OutputDirectory '<local-navigation-directory>'
```

The motion script warms the route once, resets only the app's graphics counters, then repeats two paced D-pad routes through apps and content shelves. It saves Android `gfxinfo` frame statistics and verifies that focus and the Home process survive. It does not clear caches or change animation settings.

For a meaningful comparison, keep content and device conditions the same. Consider **frame count and frame-time percentiles together**: enabling an animation adds frames. Cold startup, streaming playback and sustained 60 fps are outside this measurement. Follow [Android's rendering guidance](https://developer.android.com/topic/performance/issues/render) when investigating remaining slow frames.

The separate row-navigation check requires:

1. Left revisits the cards selected while moving right, in reverse order.
2. Held Left stops at the first card.
3. A fresh Left also stays at the first card; no sidebar opens. Right stays at the last card.
4. Up from the first content card reaches the persistent top bar; Down returns to the remembered content card and viewport.
5. Header Left/Right stop at its first/last destinations. Its opaque background stays fixed while Home scrolls in all A/B/C layouts.

This is a navigation regression check, not a frame-rate measurement. Both scripts require an idle TV already displaying prettTV.

## Visual refinement checks for 0.4.0

- Compare A/B/C native captures at normal and enlarged system font scales. Check the fixed 88-pixel navigation bar, labels, weather/time, horizontal navigation overflow, hero text/actions, and app-panel scrolling. The weather header must not append cached; Weather settings must retain freshness information.
- Verify hero resume/source/remaining-time output for valid, missing and invalid provider metadata. Recommendations and app-only destinations must not imply personal history or exact-second resume.
- Open app actions near both screen edges and in Library. Open receives initial focus; the selected card remains visible where space permits. Back and cancellation restore the originating card and viewport. Force stop confirmation starts on Cancel; results start on Done. At font scales 1.0 and 1.3, assert that each action's full bounds are visible and its label is not clipped; long title/message content must scroll independently of the action column.
- Hold and release OK, move focus during a hold, change windows, and detach/recreate cards. No canceled hold should launch an app, no held repeat should confirm Force stop, and no feedback or animation should continue while idle. Check finite boundary responses in both directions.
- Exercise a delayed refresh, source failure, offline transition, superseding refresh and cancellation. Keep populated rows/artwork, distinguish service failure from offline connectivity, clear Updating, reject stale artwork callbacks, and preserve the existing expiry policies.
- Move within a recommendation row while its order update is deferred. Metadata may change in place, but focus and row motion must not jump. Status-only updates must not reset scrolling. Flush deferred ordering when focus leaves the row; remove expired content without prolonging its validity.
- Change Continue watching recency while a title is selected. Apply chronological order immediately, keep that title focused, and update the hero to the latest eligible record. Keep provider-progress observations separate from confirmed local playback: timestamp-only refreshes must not promote titles and observations must not consume Watchlist.
- Scroll several rows away from their initial positions, then choose Home in the header. Verify the page and every row return to their default start, matching the remote Home action.

## Final feature-release gate

After integration, run the final candidate through the following checks and record results in [Validation](validation.md):

| Area | Required evidence |
| --- | --- |
| Static checks | Successful build and full tests; no lint errors or new unexplained warnings. Review existing warnings individually. |
| Failure handling | Malformed/restored preferences, duplicate identities, corrupt snapshots/artwork, interrupted writes/downloads, cancellation and rejected updates. Use isolated fixtures for simulated low storage and corruption. |
| Remote navigation | At least 500 scripted actions per layout, including held-key boundaries, direction reversals, top-bar/content return, options, hiding, arranging, undo and Watchlist paging. |
| Lifecycle | 25 cold starts and 50 leave/return cycles across A, B and C; preserved settings and usable focus. |
| Soak | At least one hour with navigation and idle periods; record process continuity, memory trend, frame statistics and refresh diagnostics. |
| Performance | Identical warmed before/after routes, frame-time percentiles, janky-frame counts, startup timing and memory. Investigate repeatable regressions. |
| Recovery/update | Verify recovery readiness and both cancellation paths. Test destructive restore with isolated/fake state; do not execute it on the owner's TV. Installation rejection must preserve the existing app. |

The guarded soak script requires an absolute local output directory on the connected E: drive:

```powershell
./tests/soak-home.ps1 -Tv '<serial>' -Layout BALANCED `
    -DurationSeconds 3600 -OutputDirectory 'E:/TV-validation/soak'
```

The default and minimum are 3,600 seconds; longer runs remain supported. It stops if another app becomes active or Home unexpectedly loses focus/process continuity. ADB commands have a 30-second limit. Long observation gaps or insufficient diagnostic samples invalidate the soak, so a suspended computer cannot count toward the requested coverage. At the default two-minute sampling interval, a one-hour run needs at least 26 diagnostic samples, including initial and final observations. The harness selects the visible Home instance when Android retains older stopped instances; `tests/harness-diagnostics.ps1` tests that parsing and duration limits without contacting a TV. It measures a Home session; separate lifecycle tests cover leaving for the fixture and returning.

If the owner shortens a running test after it started, preserve that run's original requested duration and interrupted result. A separate review may establish the approved shorter duration from recorded monotonic samples, continuous coverage, unchanged process identity, valid focus, refresh diagnostics and a final read-only observation. That review must identify the owner's revised requirement; it must not relabel an incomplete longer run as a harness pass.

A crash, ANR, data-loss case, stuck navigation or unresolved critical/high finding blocks release. Fix defects, add regression coverage, and rerun affected checks before reporting the candidate as ready.
