# Validation history

[← prettTV](../README.md) · [Documentation](README.md) · [Run the checks](stability-testing.md)

## 0.10.0 candidate

### Adaptive Home follow-up

The local upgrade passed 832 of 833 JVM tests. Windows skipped the symbolic-link cleanup test. Eight repeat runs of 41 focused JVM tests passed. Separate history and artwork runs passed 88 and 25 tests respectively. These suites overlap with the full run. The build produced six verified debug-signed APKs and eight launcher lint warnings with zero errors. The shortcut apps had no lint findings.

The new pixel checker passed on the existing 1280 and 1920 Split fixtures and rejected a missing progress bar at each size. The headless workflow was syntax-checked locally. A fresh emulator run, TV frame timings, per-app audio switching, physical D-pad navigation and recovery on the device remain unverified. [User guide](usage.md#new-in-the-development-build) · [CI checks](stability-testing.md#automated-split-checks)

### Earlier audit and device evidence

The [December follow-up audit](code-audit-2026-12.md) covers subsequent local changes to navigation, artwork and settings export. Its 821 passing JVM tests and one skip are separate from the earlier device results below.

**After Hours · Split, version code 44.** Local release, stability and instrumentation builds succeeded. The release suite passed 809 tests on Windows with one symbolic-link test skipped. Android lint reported 29 warnings and no errors. The signing certificate and requested permissions matched 0.9.2.

Two isolated Android tests passed on the TCL. They rendered detached native views at 1920 and 1280 widths, including enlarged type. The checks covered queue ordering and geometry, click and long-press callbacks, Watchlist state, shortcut icons, expanded and empty states, focus destinations and artwork trimming. The fixtures used synthetic data and did not launch media or send remote input. Physical remote behavior and provider playback need separate checks.

## 0.9.0 candidate

**After Hours and Director’s Desk · version code 41.** The first owner launch adopts After Hours. Switching back to C · Balanced records the explicit choice. The new visual fixtures cover the queue, hero, three shortcut positions, app navigation and returning from the editor.

| Check | Result |
| --- | --- |
| Windows JVM suite | 802 passed, zero failures, one skipped symlink case in SmartCleanupPolicyTest |
| Android builds | Signed launcher, isolated stability app, instrumentation APK, test fixture and both website shortcuts built |
| Release lint | Launcher had zero errors and 29 warnings. Both shortcut modules had no findings. |
| Upgrade check | The 0.9.0 package matches 0.8.1’s application ID, signing certificate and five requested permissions |
| Native visual checks | Compiled. Still pending on an awake television, including the app return path and both text sizes. |

The local APK is a candidate build. These checks do not publish a release or advance an updater channel.

## 0.8.0 candidate

**16 December 2026 · code 39 · [tested source](https://github.com/draco1738/prettTV/commit/2aa4643f71d698508e20504f2c2655f404f5f70f).** The candidate builds on the 0.7.0 branch. The release verifier ran locally with an Experimental channel plan. No release or tag was created.

| Check | Observed result |
| --- | --- |
| Android build | Signed launcher, isolated stability and instrumentation APKs, test app and both website shortcuts assembled. |
| JVM suite | 770 passed across 65 suites. Zero failures or errors. One symbolic-link case skipped on this Windows host. |
| Android lint | Zero errors, 29 existing launcher warnings and no shortcut warnings. |
| Host tooling | Passed 10 distribution tests, 12 portable backup checks and 8 performance comparator and preflight checks. |
| Install and recovery simulation | Bash, Windows PowerShell 5.1 and PowerShell 7 each passed 10 cases using the new bundle and skipped one Windows symbolic-link case. All 32 recovery scenarios and the ADB pipeline checks passed against test doubles. |
| Signed artifacts | Verified the actual package identities, versions, pinned APK v2 signatures, updater manifest, checksums, bundled scripts and embedded APKs. |
| Performance lab | Both isolated release APKs assembled. No device timings were collected. |

The signed launcher SHA-256 is `5e22b7a0d970a0626e6b92230b5913169619431aaa2cdfd8bc0c887f27fe173b`. The companion bundle SHA-256 is `8874cac36c8d9b52d2f1bc186271d442afd6f81ab195007c0ee2660616fca5a7`.

**Pending device validation.** ADB listed no attached device during the check. No upgrade, remote input, audio route change, screensaver selection or Home replacement took place. Run the [isolated checks and physical acceptance checklist](stability-testing.md#080-home-and-recovery), including the one-hour soak and a matched performance comparison, before promoting this candidate. The tests above establish no measured speedup or guarantee of direct playback in a particular streaming app.

## 0.7.0 candidate

**16 December 2026 · code 38 · [tested source](https://github.com/draco1738/prettTV/commit/de698755c00f41c61e1b718652f0b692c7858e36).** The candidate includes the changes through [PR 9](https://github.com/draco1738/prettTV/pull/9) and the [installer and recovery fixes](https://github.com/draco1738/prettTV/commit/1b4ad6a26c2be5fa7e5ea410a16fe880c6c656d7). The latest published release at the time of these checks was [v0.6.2](https://github.com/draco1738/prettTV/releases/tag/v0.6.2). No TV installation or release took place.

| Local check | Result |
| --- | --- |
| Android build | Signed release, isolated stability app, Android test APK, test app and both web shortcuts assembled. |
| JVM tests | 691 passed in 55 suites, with zero failures, errors or skips. |
| Release lint | Zero errors. The app retained 29 prior warnings. Neither shortcut reported warnings. |
| PC tools | 12 backup checks and 9 release packaging checks passed. A failed verification leaves the destination absent. |
| Signed candidate | Android build tools verified both APK identities, versions and pinned v2 signing certificates. Manifest, checksums, scripts and embedded APKs matched. |
| Install and restore | Simulated ADB with actual 0.7.0 payloads. Bash, Windows PowerShell 5.1 and PowerShell 7 each passed 10 installer tests. Windows denied symlink creation, so that case was skipped in each run. All 32 recovery scenarios and ADB status checks passed. |

**Local artifact fingerprints**

Launcher SHA-256 `0960a96de0d9bfd10299ba33a5960d3ecf32a4ee4b2564045503aab139b5e237`

Bundle SHA-256 `fb3cada8329d89775dba39218b64e8221330cb22001d4b49348f519cdf0399bb`

### Native checks still needed

1. Use the isolated stability package first. Check all three layouts, large text, an app return to a late shelf, the first D-pad move, visible artwork after a long absence and image eviction under memory pressure. Reopen search with result 61 selected and repeat after removing that result.
2. Compare the same device and workload before and after the update. Measure at least 30 warm returns and 30 directional moves. **Settings → Support → Home diagnostics** and the activity dump flag `--home-health` report median and 95th-percentile times without titles or provider identities. No physical speedup has been measured yet.
3. Confirm that real episode changes and rewinds reorder the hero and both history rows. Test a preview, an unknown position, a stale provider timestamp, an offline return and two active sessions. Confirm hidden titles and manual corrections survive.
4. With the TV idle, check Bluetooth headphones → speakers → headphones with the radio on. Unplug a device, verify ARC where available and test radio-off handoff and held volume. Compare audible output with the displayed route. Leave audio delays unchanged.
5. Test both TV Bro actions, Cancel, saved tabs, real cursor movement and missing-browser behavior. Use disposable TV fixtures for uninstall and rollback failure tests.
6. After an authorized signed upgrade in place, verify the package version and signer, retained preferences, selected Home, screensaver exit and remote. Keep the previous signed build and a tested settings backup available. Avoid forced downgrades or clearing data.

## OLED Home, title actions and audio candidate · 2026-11-12
Version 0.6.5 / code 34 implements the three owner-approved concepts in [candidate scope](oled-home-audio.md). [PR #7](https://github.com/draco1738/prettTV/pull/7) remains draft for native checks. Before title actions were added, CI on `0b52386` completed **628 JVM tests / 50 suites**, zero failures/errors/skips, release assembly and Android test APK compilation, with zero lint errors and no new lint warnings. Title actions add regression coverage for resume eligibility, bounded placement, Back without mutation, delayed provider refresh, held OK, Watchlist changes and advanced controls across A/B/C. The PR checks show the expanded candidate's outcome; the earlier pass does not validate these additions.

The TV is asleep, so native execution, actual visual review, physical remote checks and live output verification are pending. No TV commands or installation were performed. A local Gradle attempt stalled in dependency-file reads and was stopped after CI passed; it is not counted as a local build pass. Historical device-test results below do not validate this candidate.

## PR #6 local-history classification follow-up — 2026-11-12

Review found that automatic title-only observations dropped the movie/series classification. In **This TV only**, the title could remain in the hero but disappear from both Continue watching rows. New regression checks reproduced the issue and failed before the repair: **60 scoped JVM tests, four failures**. The fix retains title-level classification and repairs older unknown snapshots from compatible same-app metadata without borrowing provider episode text, deep links, progress or recency. Known local classifications are retained; conflicting title identities and unsupported provider types do not fill unknown classifications.

The repaired source passed **61 scoped host-JVM checks**, including seven new checks covering automatic shows/movies, retained records without a current provider row, persisted legacy repair, later-arriving classification, identity conflicts and known local classifications. This scoped harness compiles the changed history/repository sources and uses cached unchanged dependency classes. Its count overlaps the full unit suite and is not an additional native/device test count. Historical 0.6.4 device-install evidence below predates this follow-up: this fix has not been installed or exercised on the live TV by this review.

## prettTV 0.6.4 Home controls — 2026-11-11

Preserves the black C Balanced identity, horizontal navigation and three 240×360 portraits. Browse and Different picks share the heading; the Standard stage is 502 reference pixels, app shortcuts have captions, and the first Continue row fits the normal 1920×1080 viewport. Optional This TV only history separates local observation from provider activity. Automatic title matches cannot certify provider episode/deep-link metadata; explicit corrections remain deliberate. Different picks uses the full ranked local pool with bounded nonrepeat selection and eligibility-safe Undo. Initial partial catalogs can fill before selection settles.

The clean integrated build passed **607 JVM tests / 48 suites**, zero failures/errors/skips, and **zero lint errors / 29 warnings**. The final isolated TCL run passed **202 native checks**, all 66 statically named required labels, and cleanup with no errors. Focused regression suites overlap this count. History audit evidence: 49 tests / 2 failures and tracker 52 / 4 failures before fixes, then 54 passing scoped tests with negative controls. Initial Discover regression: 27 tests / 3 failures, then 27 passes. Portable schema/I/O regression: 47 / 2 failures, then 50 passes and five repeat runs. A failed native attempt after 22 checks exposed the fixture’s inherited asset-file overload discarding cancellation; explicit forwarding fixed the fixture without weakening signal/worker assertions.

The signed **0.6.4 / code 33**, **779,280-byte** APK was installed in place and pulled back: SHA-256 `92c25685a79ca967f17d51e3c5585a4c34206b33d51d2e272d1e9685bd75ff0f`. Existing certificate/default Home and Home/app/personalization settings were verified, excluding navigation focus and automatic playback observations. [Actual installed Home](screenshots/C-balanced-0.6.4.png). No streaming app, login or Android density was changed.

Production checks verified three actual 2:3 portrait bindings, heading actions/Browse routing, reversal across nine app cards and unchanged process. Two bounded routes recorded 1,138 frames / 18 janky frames (1.58%); this is not a physical remote-latency claim. Actual sleep/wake retained selected title/focus/process; one ignored injected wake key required a second bounded attempt, as recorded. Helpers stayed off, input filtering false, Google Home disabled, and the crash buffer contained no production prettTV crash. Original sleep state was restored.

A real owner snapshot was exported off-TV to E:, readback/hash verified and validated with the shared schema. Actual production staging and native Cancel-first preview verified the same checksum and all four stores. The preview was cancelled and temporary staging removed; no production restore was performed. Isolated tests exercise explicit restore and rollback. USB/document-provider availability is not claimed: TCL resolves only firmware document stubs. Document I/O is isolated and caller-bounded; a permanently uncooperative provider holds a bounded document lease while local/PC recovery remains usable. Four preference stores remain non-crash-atomic; cancellation cannot retract an admitted OS commit. Public release requires separate exact-head and merged-main CI gates.

## prettTV 0.6.3 larger Discover and local controls — 2026-11-11

Implements the five approved extensions and the later request for larger Discover beside the resume feature. Three **240×360** portrait picture areas replace 202×303, with a **1000-pixel** feature, 40-pixel gutter and unchanged overall content width. The black C identity, still artwork, three picks, finite app row, ordinary remote behavior and other device configuration are retained. Standard 100% remains the default; Larger 104% now applies consistently to prettTV-owned screens and native dialogs. Direct Undo and factual Why/Not interested actions are available in Home/Discovery.

The clean non-incremental build and final follow-up build passed **529 JVM tests across 44 suites**, with no failures, errors or skips. Release lint reported **zero errors and 29 warnings**; the additional warning concerns fixed landscape orientation on the new TV-only backup Activity. All four APK variants built. The full isolated TCL suite passed **184 native Android checks**, with 184 individual PASS records and all 29 statically named new required checks confirmed. The earlier 21-check focused follow-up run overlaps this total. Test packages were removed with no cleanup errors. Twelve A/B/C captures cover both interface sizes and normal/130% text; batched visual review found retained first-stage fit, all three C portraits, title room and visible navigation. Lower shelves scroll normally.

Five native backup cases cover intent non-consent, Cancel-first/held-OK confirmation, pause revocation and a real **MainActivity → Backup → MainActivity** save/change/restore round trip using key events. Return restored interface size and Watchlist, cleared stale Undo, retained usable focus and rejected pre-restore-generation writes. All backed-up namespaces participate in exclusion/generation protection. Independent source review found an explicit diagnostic-recovery dead end after failed rollback; the fix allows a validated retained export to recover while every failed retry keeps writers frozen. Fail-first host evidence was 31 tests / 8 failures; the final focused suite passed 32, and removing only sticky recovery state produced 3 expected failures. Those host checks are included in the full JVM count, not added to it.

Seven native reliability checks exercise the full cold-cache ContentRepository through isolated external boundaries, ordinary-feed publication before gated optional artwork, service tiers, bounded one-shot enrichment, empty-pass rearming, actual fixture Activity stop/start and real Android loopback transport. The final run observed ordinary provider publication at 315 ms and all ordinary feeds at 884 ms; latches, not these elapsed values, prove ordering. Android slow headers ended after **1190 ms** versus **4361 ms** with watchdog disconnect suppressed. Slow body transport ended after **1193 ms** versus **4234 ms** for the ordinary-socket-timeout control. Fixed criteria remained a 1200 ms budget plus 500 ms scheduling allowance; both deadline cases stopped after 18 of 60 drips. Transport excludes later cache fsync/cleanup. Cancellation stopped native headers without stale updates. These are controlled real-transport results, not an Internet-startup or physical remote-latency SLA.

The signed **0.6.3 / code 32**, **760,180-byte** APK installed in place, and the pulled-back installed APK matched the immutable native-tested artifact: SHA-256 `4ac96dd581aa3c50ce730b9820e9140c3fd1db2d003b0a3935b0b0ef592434f4`. Home/app/personalization preferences matched before and after installation and production traversal, excluding focus and automatic playback observations. Default Home and C remained selected. [Actual installed Home](screenshots/C-balanced-0.6.3.png).

Production checks verified all three live 2:3 portrait bindings, finite poster traversal/reversal/header return, Browse shows navigation and reversal across nine app cards. Two bounded routes took **22.2 seconds** with the same Home process. A separate actual TV sleep/wake observed MainActivity stopped and resumed with the same process, selected title and visible focus. **The TCL did not wake on the first injected non-toggle wake key within the 20-second observation bound; a second key succeeded.** The complete wake-observation window was 25,328 ms including this retry. This is not a fast-wake claim or physical-remote result. Accessibility helpers remained off, input filtering stayed false, Google Home remained disabled and the captured crash buffer contained no production prettTV crash. A final identity/idle/power readback verified the TV returned to its original asleep state.

Failed attempts remain separately recorded. The first native run timed out at 900 seconds because NEW_TASK reused the existing fixture Activity and startActivitySync waited for a new instance that never appeared; a bounded same-stack covering Activity fixed the fixture without weakening stop/start assertions. Its buffered partial output was lost, so the old zero count is not a completed-test count. A second run passed 12 checks before the new Home backup fixture exposed an omitted permission-prompt baseline. The fixture now establishes that baseline, as existing Home tests do. Production verification also retained two failed single-wake attempts before adding explicit power readback and a recorded bounded retry. No application code was changed to hide these host-control failures.

Local snapshots are private on-TV copies, lost on uninstall/clear-data, not cloud or off-device backup. Four preference stores are not crash-atomic; an admitted OS commit can finish after cancellation while protected rollback drains. Recovery status is process-local. Disk-failure injection remains host coverage, not destructive hardware-failure or power-loss testing. No streaming credentials, Android settings or helper keys are restored. No new hour-long soak, microphone/volume/audio-output test, physical remote-latency guarantee, streaming benchmark or Google-account Watchlist sync is claimed.

## prettTV 0.6.2 Home refinement — 2026-11-11

Adds reversible Standard (100%) / Larger (104%) Home sizing while preserving the approved C composition, and fixes repeated compact Continue watching metadata without overwriting original provider descriptions. Older surface guidance is archived and the current brief points to v0.6.1 as the approved baseline. The signed update is installed and verified on the TCL; new follow-up features and larger Discover proportions are separate work and are not included in this version.

The clean, non-incremental local build passed **474 JVM tests across 39 suites**, with **zero Android lint errors and 28 existing warnings**. Release, isolated stability, instrumentation and disposable fixture APKs compiled successfully. The signed release candidate identifies as `dev.zane.pretttv`, version **0.6.2 / code 31**, with the established signing certificate. Compilation of instrumentation is not a native test pass.

Two new host-JVM tests use a real loopback HTTP server that drips headers or body data. Both returned while the server was still sending. The final local run recorded 503 ms / 10 writes for headers and 459 ms / 10 writes for body. Temporarily disabling the deadline disconnect made the header regression fail after the full drip; the production watchdog was restored unchanged before the clean passing build. This establishes host-JVM transport coverage, not Android transport behavior or a strict elapsed-time SLA. An initial arbitrary 1,600 ms end-to-end assertion failed under full-build load; it was replaced with the causal server-not-finished assertion and the watchdog mutation check, not a larger timing claim. The existing fake-connection check also failed its end-to-end 1,000 ms assertion on a subsequent clean build; it now records and bounds the blocked header wait itself and independently asserts that the watchdog interrupted it, excluding later cache writes and cleanup from that transport assertion.

The full isolated suite passed **158 native Android checks** on the identity-checked TCL. Coverage includes compact metadata binding, reversible sizing with retained title/settings, and actual A/B/C captures at both interface sizes and normal/130% text. A batched visual review found no first-stage clipping or lost navigation in those captures. Temporary test packages were removed and cleanup completed without errors. Earlier runs failed after 133 and 143 checks: the first used a legacy raw-detail expectation for the new compact metadata contract; the second inherited Cinema from an earlier test and incorrectly assumed a Balanced-only focus target existed. The assertions now verify compact/legacy metadata separately and explicitly establish Balanced before the sizing test. Both failed runs remain in private evidence and are not added to the passing count.

The signed **0.6.2 / code 31**, **731,212-byte** APK installed in place. The pulled-back installed APK matched SHA-256 `e4fc031c925039f2599225869d7ead3f1bd91f85e0ce26e6620e1af6acaeeb88` and the established certificate. Home/app/personalization settings matched before and after installation and navigation, excluding focus and automatic playback observations. C and the existing default Home remained selected. No streaming-app data or sign-in was changed and no playback was started. [Actual installed Home](screenshots/C-balanced-0.6.2.png).

Production checks passed all three live poster bindings, finite edges/reversal, header return, poster → Browse shows → apps, Browse shows to native discovery, and reversal across nine app cards. Two bounded routes took **22.6 seconds**, rendering **1,146 frames with 17 janky frames (1.48%)**, p50 **20 ms** and p90/p95/p99 **26 ms**, with the same Home process. These observations are not a physical remote-latency guarantee or evidence of a general speedup. Accessibility helpers remained off, `InputFilterEnabled: false`, Google Home remained disabled, and the captured crash buffer contained no production prettTV crash.

Android slow-server transport and a fully simulated repository cold-cache startup remain outside this version's evidence; host-JVM checks do not substitute for them. No new hour-long soak, physical microphone/volume test, audible-output check, streaming benchmark or Google account Watchlist sync is claimed. Further reliability and interface work must pass its own gates.

## prettTV 0.6.1 portrait correction — 2026-11-05

The owner's phone photo exposed the mismatch: landscape banners were contained inside tall Discover frames. The correction keeps the three cards to the right of the large feature, uses one proportional full-frame scale, and adds C-only exact-match portrait metadata. [Actual installed Home](screenshots/C-balanced-0.6.1.png) · [Third poster focused](screenshots/C-discovery-focused-0.6.1.png) · [Browse shows](screenshots/C-browse-shows-0.6.1.png) · [Full appearance and controls](balanced-home.md).

**458 JVM tests across 37 suites and 156 isolated native Android checks passed**, with **zero Android lint errors and 28 existing warnings**. Regression coverage includes wide-image proportional fill without letterboxing, right-side geometry, unchanged-program artwork rebinding, focus following the same title after a portrait reorder, and preferred-service content staying ahead of a lower-priority service's verified portrait. Existing A/B/C, normal/1.3 font scale, lifecycle, persistence, artwork and remote paths remain in the full suite. The 23 scoped artwork checks overlap the JVM total; repeated native runs are not added together. Temporary test packages were uninstalled and absence verified.

The signed **0.6.1 / code 30** APK installed in place on the identity-checked idle TCL. The pulled-back **729,912-byte** artifact matched SHA-256 `ab72e8b44ae061d1da7fe3274884b599e975cec2c941f152eb69ddaaa8bacee5` and the established signing certificate. Home/app/personalization settings matched before and after installation and navigation except navigation focus; automatic playback observations were excluded. C and the default Home stayed selected. No streaming app's data or sign-in was changed, and no playback was started.

Unlike the first release's fallback images, actual release diagnostics confirmed all three poster bindings came from matched presentation metadata, with decoded **250 × 375** bitmaps: **Nocturne** (TVmaze 66811), **Frieren: Beyond Journey's End** (69956) and **Slow Horses** (45039). The Game of Thrones feature used its matched **960 × 540** background. These titles are observations of the installed feed, not bundled presets. Visual inspection confirmed full-height portrait images, readable labels and focus clearance above Browse shows. Original provider banners remained in the ordinary lower shelves.

Production checks passed traversal of all three posters, the finite right edge, reversal, header return, poster → Browse shows → apps, and Browse shows opening native discovery. App-row reversal covered nine cards including held/fresh Left boundaries. Two measured routes took **22.8 seconds**, rendering **1,135 frames with 19 janky frames (1.67%)**, p50 **20 ms**, p90/p95 **26 ms** and p99 **27 ms**, with the same Home process. This is a bounded route observation, not a latency guarantee or evidence of a scrolling speedup. Accessibility helpers remained off, `InputFilterEnabled: false` and disabled Google Home packages were verified, and the captured crash buffer had no production prettTV crash. The TV was awake before these checks and remained on Home.

Independent review verified repairs to service-tier preservation, cold-cache ordering and the transport deadline. All normal catalog/sports/episode/team work now precedes optional enrichment; an empty pool with no feature keeps its one-shot pass available. The ordering received source-level inspection, not a separate simulated full repository cold-start test. A JVM fake-connection test blocks response headers until the independent deadline disconnects it; this verifies watchdog wiring, not Android's native slow-server behavior. The twelve-second network-work budget is not a strict end-to-end guarantee because connection setup, cache I/O and platform cleanup can add time. [Network and cache limits](privacy.md#c-balanced-presentation-artwork).

The proportional-fill and service-tier regressions were observed failing before their passing corrections. No new hour-long soak, physical microphone/volume test, audible-output test, streaming benchmark or account Watchlist synchronization is claimed. Ambiguous titles remain unmatched; a future provider-only fallback uses a proportional crop and is not presented as a genuine portrait.

## prettTV 0.6.0 C Balanced — 2026-11-05

C now follows the approved split composition: a large resume feature on the left, three portrait discovery frames on the right, one rounded app row and compact continuation cards. This is native Views/Canvas, not an embedded concept page. A/B retain their layouts. [Appearance, controls and limits](balanced-home.md) · [Actual installed Home](screenshots/C-balanced-0.6.0.png) · [Discovery focus](screenshots/C-discovery-focused.png) · [Browse shows destination](screenshots/C-browse-shows.png).

**433 JVM tests across 36 suites and 154 isolated native Android checks passed**, with **zero lint errors and 28 existing warnings**. The full native run includes normal/1.3 text scale, A/B/C navigation, held/reversed long-row traversal, selected-item disappearance, empty-to-populated discovery, artwork containment and lifecycle cleanup. New portrait fields were exercised through provider/catalog parsing, saved/followed titles, playback records, settings transfer and v1-to-v2 offline snapshot compatibility. The earlier 70-check focused visual run overlaps the full run and is not added to its total. Temporary test packages were removed and absence verified; the initial sleep state was restored.

Independent review found and verified fixes for three integration issues: focus recovery after a card becomes invisible, service priority across merged recommendation shelves, and the existing service marker in the new card modes. Combined discovery is ranked/deduplicated before its three-card limit. Captures at both text sizes had no unintended clipping or overlap; intentional label ellipsis and screen-edge clipping remain.

The signed **0.6.0 / code 29** installed in place on the identity-checked TCL. Its pulled-back APK matched the tested **715,784-byte** artifact, SHA-256 `423ff484bbde2736d56dfd26de3d7fc2874a5b5c22c315b9eed2f2038bb4bb36`, and the established signing certificate. Home, app and personalization settings matched their pre-install export except navigation focus; automatic playback-observation records were outside that comparison. C Balanced remained selected. No streaming-app data or sign-in was cleared, and no streaming playback was started.

On the installed release, traversal of all three discovery cards, the finite right boundary, reversal to the feature, header/content return, the Browse shows/app-row path and the Browse shows action passed. App-row reversal covered nine cards, including held/fresh Left at the first card. Two measured scrolling routes rendered **1,134 frames with 17 janky frames (1.50%)**, p50 **20 ms** and p90/p95/p99 **26 ms**, with the same Home process. This bounded route is not a remote-to-panel latency measurement or a controlled before/after performance comparison.

Post-navigation Home/app/personalization settings still matched. Google Home/setup packages remained disabled, the accessibility-helper list remained empty, and **`InputFilterEnabled: false`** remained verified. The captured crash buffer contained no production prettTV crash. The TV was returned to its prior sleep state after verification.

Earlier failed attempts are retained separately and excluded from passed totals. An incremental JVM run had stale constructor bytecode; clean non-incremental compilation resolved it. Android lint rejected a redundant line-breaking constant; removing that call retained the documented default. The first full native run was interrupted by a real provider-app auto-update: its package broadcast restarted live loading and replaced the synthetic fixture. A private default-off instrumentation seam now suspends refresh entry points for fixed-data fixtures; a deterministic local-receiver regression proves both generations and injected rows stay unchanged. Production refresh stays enabled, and navigation assertions were not relaxed. Two host-script assumptions about resolver output and the feature's focus tag were corrected before successful production verification; neither required a production-code change.

The actual discovery providers currently supply wide artwork for these picks, so the portrait frames use a contained landscape fallback. No poster URL or viewing progress is invented. No new hour-long soak, fresh physical microphone/volume test, audible-output test, streaming-playback benchmark or Google account Watchlist sync is claimed.

## prettTV 0.5.2 lighter Home — 2026-11-04

Long discovery shelves mount cards around the viewport while retaining their full catalogs. Visible artwork takes priority, duplicate decodes share work, obsolete subscribers cancel independently, and at most two directional neighbours are prefetched. After 30 seconds stopped, Home releases its bitmap references/cache while retaining navigation and settings. Optional Quiet focus motion uses a smaller lift with still artwork; Classic remains the default. [Implementation and limits](lightweight-home.md).

**422 JVM tests across 35 suites and 135 isolated Android checks passed**, with **zero lint errors and 28 existing warnings**. The Android run includes 520 held/reversed directional actions in each of A/B/C, all 60 identities in a shelf, late selected-title removal, app Back versus explicit Home, artwork saturation/cancellation/priority, pressure-triggered bitmap release, recovery cancellation, updates, app actions and native captures at normal/enlarged text. Test packages were removed with absence verified.

The same synthetic large-content fixture produced these UI-thread observations on the TCL:

| Measurement | 0.5.1 baseline | 0.5.2 final candidate |
| :--- | :--- | :--- |
| Live cards across four 60-title discovery shelves | 240 | 28; all 240 titles retained |
| Full rebuild, three samples | 390–525 ms; median 400 ms | 162–175 ms; median 164 ms |
| Warm Home reset, three samples | 7.7–9.6 ms | 5.3–10.7 ms |

These are injected UI-thread measurements with synthetic content, not physical remote-to-panel latency or a sustained frame-rate result. Three samples do not establish a general speedup across devices, networks or providers. The main demonstrated reductions are live view count and construction work; warm return still reuses the existing hierarchy.

The signed **0.5.2 / code 28** installed in place on the identity-checked TCL. The pulled installed APK matched SHA-256 `c3083756a1d17acd70b856e05e8fb6cc83fbcaf8c887c5cd9288faf6c2ddc2cb` and the established certificate. The APK is 710,308 bytes and adds no runtime dependency. Google launcher packages remained disabled, Home resolved directly to prettTV, both accessibility helpers remained off and `InputFilterEnabled: false` was verified. No streaming app data was cleared.

On the installed build, finite row boundaries, reverse traversal and header/content return passed, followed by ten real stop/Back-return cycles with the same focus and viewport. The temporary lifecycle app was removed. Two repeated production motion routes recorded 1,168 rendered frames and 16 janky frames (1.37%), versus 1,157 and 16 (1.38%) before. Both had p50/p90/p95 of 24/26/27 ms; p99 was 30 ms after versus 29 ms before. This does **not** demonstrate faster scrolling; it shows essentially unchanged frame statistics on this bounded route while construction work was reduced.

A separate 35-second real background interval verified that stopped Home released its app/content artwork references and repopulated them on Back without a process restart. The temporary fixture was removed with absence checked. Final Home, app and personalization settings matched the pre-install export except navigation focus; automatic playback-observation records were outside that comparison. C Balanced and Classic motion remained selected. The final Home screenshot retained the OLED controls and compact Resume action. The captured crash buffer contained older Apple TV and TCL/system failures, with no production prettTV crash; its latest recorded process exit was the expected package replacement during installation.

Initial attempts are retained separately and excluded from passed totals. The broader suite exposed older pre-OLED pixel oracles and a case-sensitive platform-button lookup; they now use current theme colors and case-insensitive labels while retaining the fixed-overlay, focus and Cancel assertions. The priority fixture initially confused concurrent completion order with queue order; it now holds one worker while checking which queued request the other completes first. Local compilation/invocation errors were corrected before the passing build. Production recovery behavior was unchanged.

The rendered motion comparison used native card pixels at half speed. Quiet is available as an option; it was not silently enabled. No new hour-long soak, physical remote transport measurement, streaming-playback benchmark or Google account Watchlist sync is claimed.

## prettTV 0.5.1 OLED controls and audio output — 2026-11-04

Home, navigation, app tiles, utility panels and buttons use pure black, with white text and thin white focus outlines. App and Library focus no longer adds a gray spotlight. The hero's Resume action is smaller, while its title and progress positions remain unchanged. Original line glyphs and plain app names replace bright utility-app backgrounds; attributed streaming logos keep their color accents. All three layouts and the actual Audio devices panel have fresh, unedited TCL captures. [A Cinema](screenshots/A-cinema.png) · [B Quiet](screenshots/B-quiet.png) · [C Balanced](screenshots/C-balanced.png) · [Audio devices](screenshots/audio-output.png) · [Dark Library](screenshots/dark-library.png).

**422 JVM tests across 35 suites and 38 isolated native Android checks passed**, with **zero lint errors and 28 existing warnings**. Both installer syntax checks passed. Native coverage includes output controls, disabled/busy/canceled callbacks, First aid/Search/Settings, discovery and updater callbacks, and A/B/C navigation at normal and enlarged text. Test packages were removed and their absence verified. Injected warm Home resets took approximately 7.3–8.7 ms in this run; that measures UI-thread work, not physical remote latency or sustained frame rate.

The signed **0.5.1 / code 27** upgrade installed in place on the identity-checked TCL. Its pulled-back APK matched the final release checksum and established signing certificate. The exact published checksum and certificate are in the release's `update-manifest.json`; `SHA256SUMS.txt` also covers the companion and bundle. Existing Home settings, app preferences and personalization were preserved, apart from navigation focus. C Balanced was restored after inspecting A/B/C. No production app data was cleared.

**Change output** offers TV speakers, Bluetooth audio and HDMI ARC through the existing authorized local connection. It checks device identity, current user, supported TCL firmware, reported target availability and the resulting vendor/MUSIC route. The production round trip selected modes 2, 16 and 4, with matching `speaker(2)`, `hdmi_arc(40000)` and `bt_a2dp(80)` evidence. Bluetooth stayed on. Saved speaker, ARC and Bluetooth volumes remained 44, 22 and 99 respectively, with mute off. The original Bluetooth audio selection was restored. These are routing checks, not an audible listening test.

The owner explicitly chose to give up Google voice results to remove the stock launcher. Google TV Home and its fallback package were disabled; both prettTV accessibility helpers remained off. Android resolved Home directly to prettTV, no Google launcher process remained, and `InputFilterEnabled: false` was verified. The real default ambient screensaver was started through native Settings, and Home exited directly to prettTV. Native TV settings remain available from prettTV's TV & audio section. The TCL physical gear/notification button targets Google's dashboard, so it loses that destination in this configuration. This is an owner-selected device configuration; the installers do not disable Google packages automatically. [Voice and Home tradeoffs](browser-and-voice.md#preserve-pretttv-as-home).

Earlier build/invocation errors were corrected before the passing gates. One native run failed in the updater test while Android was removing its uncommitted test session. The test now always re-inspects recovery after observing removal, instead of conditionally skipping that step based on an intermediate phase; production updater code and the cleanup assertions are unchanged. The entire 38-check suite then passed, and the failed log was retained separately. A first attempt to keep Google's dashboard while redirecting its launcher was abandoned when the owner chose Google off; that experimental routing code is absent. Direct shell dream start was denied, so its command was not counted as a screensaver pass. One early audio check overlapped Google's dashboard; the final route check used the prettTV chooser with Google disabled. The final crash buffer contained older Apple TV and TCL/system crashes, with no production prettTV crash in the captured buffer.

No new long soak, reboot, audible headset test or physical microphone/volume check is claimed. Normal held-volume behavior relies on the previously confirmed native configuration with key filtering off. Google account Watchlist synchronization remains unavailable; local Watchlist data is preserved. Streaming apps and Android system screens retain their own themes.

## prettTV 0.5.0 App first aid and utility screens — 2026-11-04

App first aid adds read-only TV connection and selected-media-output checks, manual troubleshooting links and a confirmed restart using the existing authorized local control session. Search retains its query and grouped local results, Settings groups existing controls, and unmapped apps use installed icons on dark tiles. These changes keep the current Home layout and remote behavior.

**414 JVM tests across 35 suites and 34 isolated native Android checks passed**, with **zero lint errors and 28 existing warnings**. The native run covers six First aid/Search/Settings cases, five Bluetooth view cases, three Home compatibility cases, the existing Force stop safety cases and Home visual/navigation checks for A/B/C at normal and enlarged text. Restart callback checks reject failed, mismatched, background and already-handled results; only matching verified foreground success can reopen once. Cancel enqueues no operation. The isolated packages were removed and their absence verified.

Earlier failed attempts are retained separately. Unit checks exposed a route parser that excluded digits in `bt_a2dp` and insufficient handling of conflicting output evidence; both were corrected. Search initially bound results too late for the first dialog frame, so it now binds before showing. Two native assertions were corrected to wait for the posted Cancel callback and to match the existing shared-operation busy wording. No failed attempt is counted as a pass. A separate source/visual review found no material unresolved issue; its singular-result wording observation was fixed before the final production build.

The signed **0.5.0 / code 26** APK installed in place on the identity-checked TCL. Its pulled-back copy matched SHA-256 `0a23ae2933bc9450064dd101f85e3dac30cb9ba6452f8caa6aedc2d93c6233ce`, using the established signing certificate `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`. On the installed build, First aid reported Wi-Fi with Android-validated internet and **TV speakers · not muted**, while correctly keeping the separate Bluetooth radio status **on**. The Audio devices screen showed the same route. Cancel-first restart confirmation, grouped Settings and Search results were inspected using real TV screenshots and D-pad navigation. [First aid on the TV](screenshots/app-first-aid.png).

A separate disposable test app was then installed for one real production restart. Android logged its force stop followed by a new process, and its reopened screen was visually confirmed. Only that fixture was restarted; it was subsequently uninstalled and absence checked. No streaming app was deliberately stopped or had its data cleared. One earlier sequence navigated before the Home redirect settled and opened HBO Max's splash; Home was restored without selecting playback. UI hierarchy dumps returned a null root during these checks, so screenshots, activity/process records and bounded native navigation supplied the evidence instead.

Home, app and personalization preferences matched the pre-upgrade export. Only playback/provider observation records changed and were retained. Final Home remained C Balanced with the existing Game of Thrones hero. Home compatibility remained the only enabled prettTV accessibility service, with **`InputFilterEnabled: false`**. Google support stayed enabled for voice; the remote key-filtering helper stayed off. No radio, volume, screensaver or DNS change was requested by this update. The final crash buffer contained an earlier TCL remote-battery-service crash, with no production prettTV crash in the captured buffer.

These are bounded feature, failure, visual and lifecycle checks. No new physical microphone/volume test, audible output test, long soak or sustained frame-rate benchmark is claimed. Selected output is Android/vendor routing evidence, not proof of audible sound. Network validation cannot diagnose an individual streaming service, account or decoder. Search covers installed apps and already loaded titles, not a universal catalog. Google account Watchlist synchronization remains unavailable; the local Watchlist is preserved.

## prettTV 0.4.6 Bluetooth state symbol — 2026-11-03

The far-right Bluetooth text is replaced by a small native-drawn symbol. On has a blue check badge, off has a muted slash, pending work has dots, and unavailable has a question mark. Shapes distinguish states without color alone; focused glyphs invert for contrast. Full spoken state/action labels, the existing finite navigation, OK toggle and hold-OK Audio devices action remain intact. There is no new animation, polling or dependency, and the indicator describes the radio rather than a verified headphone connection.

**407 JVM tests and 19 targeted native Android checks passed**, with **zero lint errors and 28 existing warnings**. The native checks cover distinct rendered shapes in all four states and both focus states, accessible labels, repeated-OK protection, focus retention and A/B/C navigation at normal and 1.3 text scale. The first native attempt stopped after three checks because a fixture did not gain window focus; diagnostics recorded the TV leaving its dream screen. After waking Home, the complete unchanged suite passed. This failed attempt is retained separately and is not counted as a pass.

The signed APK was installed on the identified TCL and pulled back to verify its hash. Actual Home and focused-icon screenshots were inspected, and Settings/Bluetooth navigation was verified. Key filtering remains off. Native state tests use a fake shell; no radio or audio-output change was performed for this visual update. No new physical voice, volume or soak test is claimed.

## prettTV 0.4.5 Bluetooth at the far right — 2026-11-03

The Bluetooth quick switch now follows weather and the clock at the right edge of the persistent top bar in all three layouts. Remote focus moves from Settings to Bluetooth and back across the passive status area. OK and hold-OK behavior are unchanged.

**407 JVM tests and 18 targeted native Android checks passed**, with **zero lint errors and 28 existing warnings**. Existing navigation checks were updated for the requested order and exercised A/B/C at normal and 1.3 text scale, finite row boundaries and return to content. Native screenshots were inspected. The signed production APK was installed on the identified TCL, then pulled back and hash-matched; its far-right placement and Settings/Bluetooth focus traversal were verified on the installed build. Android key filtering remains off. This small layout update did not repeat the earlier soak or the pending physical microphone test.

## prettTV 0.4.4 Google voice results with native volume — 2026-11-03

Google recognized speech but failed to launch `com.google.android.apps.tv.launcherx/.gemini.chat.ChatActivity` because its package was disabled. The owner authorized restoring Google support while retaining prettTV Home. TCL rejected individual component-state changes; those protected components remained unchanged. Simply selecting prettTV's Home role still opened Google Home. That diagnostic change was rolled back before implementing compatibility.

The optional **Home compatibility** service observes only stock launcher window names. It redirects exact Home activity names, leaving Gemini, entity/details, settings, profiles and other apps alone. It cannot filter keys or read screen content. Stock recovery suspends redirects while restoring, then retains its existing persistent helper pause. Neither an upgrade nor the installer enables this service or changes Google packages automatically.

**407 JVM tests across 34 suites passed. Seven targeted native Android checks passed:** three Home-service metadata/callback/recovery-pause checks and four Bluetooth view/status cases. These cover native volume/voice/Home key pass-through, Gemini/settings exclusions, persisted pause across service recreation, repeated-click protection and retained Bluetooth focus. Isolated test packages were removed and absence verified. Release lint reported **zero errors and 28 warnings**, down from 32 after previously unused helper resources became used. Installer syntax checks passed.

The signed **0.4.4 / code 23** APK installed in place; its pulled copy matched the **680,451-byte** artifact, SHA-256 `ec32a4f8963b6b980fc517aeb441dcfd324536738f94c8deab49fed0aab33b53`, signed by the established certificate `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`. Home/app/personalization preferences matched the pre-upgrade export, excluding focus. The older Remote buttons helper remained off. Only Home compatibility was enabled; **`InputFilterEnabled: false` remained verified**.

Google TV and its setup support package returned to their original/default enabled states. The latter supplies the CastInfoProvider missing from repeated result requests. The first movie-details request still stalled; Google's process was restarted and its Home initialization allowed to complete briefly before restoring the compatibility helper. A bounded comparison with Private DNS in opportunistic mode did not resolve the stall; the original AdGuard hostname mode was restored. No app data or account was cleared.

Final text requests through Google's installed assistant displayed the complete **What a Girl Wants** result page, artwork, synopsis, cast and viewing options. A conversational request displayed the corresponding Gemini response. Neither purchase nor playback was selected. Both result activities remained open with the helper active, and Home returned to prettTV afterward. Bluetooth remained on for the remote microphone. These verify Google's query/result route, not a fresh physical microphone capture. The owner was asked to repeat the spoken phrase and a volume hold; confirmation was pending at publication. The preceding physical native-volume confirmation is recorded under 0.4.3.

No new soak, reboot, exhaustive app navigation or audible playback test was performed. A brief stock-Home transition may be visible because this helper reacts to window events. A real full stock restore was not executed; its pause behavior was checked in isolation. Google controls result availability. This release does not add Google account Watchlist synchronization.

## prettTV 0.4.3 native volume and Bluetooth quick switch — 2026-11-03

The owner chose normal held-volume behavior over global custom remote mappings. A physical comparison with **prettTV Remote buttons** disabled showed repeated native volume adjustments, and the owner confirmed continuous adjustment. Only this helper was removed from the enabled-service list; the TV's other settings were preserved. Android reported `InputFilterEnabled: false` before and after the upgrade. The helper remains optional in the software, but custom global app/Settings remaps and double-Mute are inactive in this TV configuration. The app and installer do not silently enable it.

The signed **0.4.3 / code 22** APK installed in place. Its pulled-back **678,643-byte** file matched SHA-256 `4d1804cf7776ae73097f43a1f3bbca8e4bc0c0e6d426f35d98f78e0f4d3d6330`, with the established signing certificate. **407 JVM tests across 34 suites passed**, with zero failures/errors. Android lint reports **zero errors and 32 existing warnings**. Both installer scripts passed syntax checks.

**18 isolated native Android checks passed**: four Bluetooth view/action cases, two Inputs/fallback cases and twelve Home cases. They cover repeated-OK suppression, unavailable-state recovery, retained focus, a rejected operation becoming usable again, and listener ownership after returning from the translucent audio panel. A/B/C navigation and text at normal and 1.3 scale were exercised without changing the system font setting. The isolated apps have no configured local-control connection; callback checks never toggle the real radio. Test packages were removed and absence verified. Actual production C was separately inspected with weather and real content; the quick switch fits the existing top bar. [Production screenshot](screenshots/bluetooth-quickswitch.png).

On the production build, D-pad navigation reached **Bluetooth on**. OK changed it to **Bluetooth off**, with radio 0, TCL output mode 2 and MUSIC `speaker(2)`, unmuted. A second OK changed it to **Bluetooth on**, with radio 1, mode 4 and MUSIC `bt_a2dp(80)`. The saved speaker and Bluetooth volumes remained 10 and 59 throughout. Holding OK opened Audio devices; Back returned to the same header button with refreshed state. After testing, the initial radio-On/speaker-output selection was restored. These checks verify radio/output selection, not audible headset playback.

Home settings excluding navigation focus, app preferences and personalization matched their saved baseline. C Balanced and the existing content remained in place. These are bounded functional/navigation/lifecycle checks; no full soak, fresh frame-rate benchmark, or new universal remote-compatibility claim is made.

## prettTV 0.4.2 Bluetooth feedback and speaker handoff — 2026-11-03

The signed **0.4.2 / code 21** upgrade installed in place during the owner's confirmed idle window. Its pulled-back APK matches the **677,359-byte** release artifact, SHA-256 `fc3b126bec1d3710d40eefcd9c9137c1eff23d8bf04638d962a520a117768d3c`, using the established prettTV signing certificate. **407 JVM tests across 34 suites passed**, including all **26 Bluetooth engine cases**, with zero failures or errors. Release lint has **zero errors and 32 existing warnings**. All **14 targeted native Android checks passed**: nine remote-key cases, two Inputs/fallback cases and three Bluetooth view cases. The isolated test packages were removed and their absence verified.

The reported in-app failure was reproduced as missing feedback, not a failed radio change: physical Mute input and the Bluetooth service history showed Off → On → Off while TV Bro remained foreground. Android logged that prettTV's background toasts were suppressed. The app previously omitted `POST_NOTIFICATIONS`; the new optional **Enable shortcut messages** action requests Android's normal permission only when selected in Audio devices. Denial has an inline explanation. There are no overlay or background permission prompts. The new isolated native case passed visibility, denial-text, duplicate-request and focus-link checks. After the production upgrade, Android reported this permission already granted, and the view correctly omitted the permission button. No grant command was used; the actual runtime prompt was not needed or exercised on this TV. A fresh physical double-Mute/message check over TV Bro is awaiting the owner's response; injected callback checks are not a substitute for that check.

Read-only inspection found TCL's selected output still set to Bluetooth-only while the radio was Off. The underlying media policy had fallen back to Speaker, but the vendor mode and stream-device selection remained Bluetooth, with muted audio. The fixed speaker selector was established from exact matching installed TCL framework/service binaries. The engine checks manufacturer, feature, known mode, saved-device identity and current user, then verifies the setting and active stream-device selection with bounded polling. It sends no volume or explicit unmute command. Unit checks cover refusal, ignored writes, partial state, cancellation, user changes, unsupported firmware, duplicate/malformed output and remembered-route behavior. Review caught premature ownership after an unverified write; it was fixed and two regression cases added.

On the installed build, the Audio devices panel completed **On → Off → On → Off** while retaining toggle focus. Both Off transitions selected `tcl_device_out_type=2`, TCL mode 2 and MUSIC `speaker(2)`. The saved speaker volume stayed **37** and MUSIC reported **unmuted**. The intervening On restored the previously owned Bluetooth-only mode 4 and MUSIC `bt_a2dp(80)` with its separate saved volume **59**. Output selection was verified; these diagnostics do not claim a connected headset or an audible listening test. A different manual output selection takes priority over restoration. The final requested state was Off with TV speakers selected.

The separate **Globe TV 1.0 / code 1** shortcut is installed. Its pulled-back APK matches the signed **21,444-byte** artifact, SHA-256 `29420f2876f08d15f4e6360f275ca62d05dcd88a41f8f62113eee572273e1eaf`. Build and lint pass with zero warnings; the manifest requests no permissions and exposes a Leanback app entry, not a Home activity. Library and Your apps tile launches both opened the confirmed United States URL in TV Bro. The rendered page, address bar and existing three-tab strip were inspected after both launches; no additional tab appeared. Home returned to prettTV with the hero focused. Individual channel playback was not tested.

The production remote helper remained enabled and bound with no crashed service after upgrade. Google launcher/setup packages remained disabled. Home settings other than navigation focus, app preferences and personalization matched the baseline after removing only the test-created Globe launch timestamp from a fresh export; fresh playback/provider data was retained. These are bounded feature and navigation checks; the historical soak and frame benchmark were not repeated.

## prettTV 0.4.1 responsiveness, remote and discovery repairs — 2026-11-03

The signed **0.4.1 / code 20** upgrade installed in place. The APK pulled back from the TCL matched the **673,279-byte** release artifact, SHA-256 `8737916166d336928c133492e45b36f685689a61e336d79ce193bc9a9e1fe76a`, signed by the established certificate `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`.

**392 JVM tests across 34 suites passed**, with zero failures, errors or skips. Android lint reported **zero errors and 32 existing warnings**. All **49 targeted native Android checks passed**: nine remote-key cases, two Inputs/fallback cases, two Bluetooth UI cases, eleven discovery policy/transport/cache cases, six discovery Activity cases, five updater/window/session cases, three Home performance cases and eleven Home visual/navigation cases. The run uses the isolated stability package; remote launches and Bluetooth calls in its callback tests are recorded rather than sent to streaming apps or the radio. Test packages were removed and their exact package names checked. **73 offline harness assertions** and **six production stop/return cycles** with a disposable activity also passed; the lifecycle fixture was removed.

Warm Home returns now retain the existing hierarchy and artwork. Final injected UI-thread samples measured full rebuilds at **306–505 ms**, compared with position resets at **7.5–10.9 ms**. These measure the work on the UI thread, not complete physical remote-to-display latency. A short production scrolling comparison recorded 1,141 frames with 17 janky frames (1.49%) before, and 1,187 frames with 28 janky frames (2.36%) after; p95/p99 were 28/32 ms before and 27/31 ms after. Dynamic content and the short route limit comparison: these numbers do **not** establish smoother sustained scrolling. Finite-row reversal, held/fresh Left boundaries and top-navigation return passed. The harness now refuses production force-stop cycles while Accessibility helpers are enabled, because Android removes their enabled state on force stop. Normal signed upgrades retained and rebound the owner's helper.

**Inputs → Audio devices** provides a read-verified on/off action and native Manage devices fallback. The actual TCL panel changed **On → Off → On**, verified against Android's Bluetooth service, and retained focus on the toggle throughout. Opening the panel did not change the radio. The saved local key initially required reauthorization; the normal Android prompt showed the same previously approved fingerprint. Its authorization was renewed and the recovery flow was canceled before its second confirmation. No stock restore ran. The final Bluetooth state was On. Native checks cover focus during work, repeated OK suppression, deliberate navigation, unavailable setup and state/result handling; unit tests cover identity/user mismatch, cancellation, refusal, lost acknowledgement and explicit toggling.

A quick double press of the TCL speaker-Mute key now requests the same verified Bluetooth toggle without leaving the current app. Both native mute events pass through immediately; microphone Mute, controllers, other manufacturers, repeats and canceled input do not trigger it. The service callback and policy checks passed. **The owner physically double-pressed Mute and confirmed both Off and On work.** This confirmation is separate from the injected callback checks: ADB key injection bypasses the Accessibility filter. The owner previously pressed YouTube and TV Bro opened. TCL → HBO Max and the other repaired physical app buttons remain unconfirmed. Disney keeps its native action. No Stremio package remained installed; the old Stremio browser tab/history entry was removed without clearing unrelated browser data.

Discovery inspection reproduced missing clues and empty Rabbit Hole results. Series without a supplied year can now use a unique exact-name TVmaze match, with ambiguity rejection and full-record revalidation; supplied years remain mandatory. Rabbit Hole can make one additional bounded visible batch when the first adds facts but no connections. On the TV, its existing seed had verified metadata and displayed two connections. Blind Pick showed a populated genre/runtime/year clue and successfully revealed a provider title. Some app entries still lack a trustworthy media type or runtime; these remain honestly unclassified and cannot satisfy strict filters. Mood/runtime enrichment dead ends and app-removal lifecycle behavior have explicit regressions. No account Watchlist synchronization is claimed; the local Watchlist remains intact.

At the owner's request, `com.earthcam.earthcamtv.android` was uninstalled and the selected screensaver restored to `com.google.android.apps.tv.dreamx/.service.Backdrop`. Native **Start now** bound that actual stock dream, its Ambient clock/weather screen was captured, and Home returned to prettTV. A background photo was not observed in the short capture. The optional EarthCam bridge remains in the software for other installations.

Final Home remained **C · Balanced**, with the persistent top bar, hero focused and horizontal rows at their beginnings. Home settings other than navigation focus, app preferences and personalization matched the pre-final baseline. One test navigation sequence opened Hulu's profile picker; no profile or playback was selected, and only the test-created app focus/recent changes were removed from a fresh preference export. Playback/provider data was preserved. Google launcher/setup packages remained disabled, recovery remained configured and idle, and no crashed Accessibility service or production prettTV crash appeared in the captured checks. An older Apple TV decoder crash in the shared crash buffer is not counted as a prettTV result.

Earlier failures are retained, not counted as passes: an Inputs test asserted its deferred dismiss callback too early; its ordering assertion was corrected. A later native run exposed Updates failing to focus its control after touch input. Production buttons now accept focus in both touch and remote modes, and an additional native regression verifies both. Five warnings introduced by the Bluetooth view were fixed with string resources and a documented programmatic-view constructor suppression. Final native screenshots were inspected. The historical one-hour soak was **not repeated**; these results are bounded feature, failure, navigation and lifecycle checks, not a guarantee of indefinite uptime or every app's behavior. The [historical release audit](release-audit-2026-11.md) records separate evidence for the 17 earlier stable releases.

## prettTV 0.4.0 Home polish and viewing order — 2026-10-28

The six accepted refinements are implemented: a clearer resume hero, anchored app actions, selected-title details in reserved space, stronger section headings, brief hold/end feedback, and refreshes that retain visible cards and artwork. The owner's subsequent direction replaces the sidebar with an opaque persistent top bar in all three layouts. Weather, location and time are vertically centered with compact spacing and equal separator gaps; the visible temperature no longer has a cached suffix. Weather freshness remains available in Settings and accessibility text.

The final build passed **334 JVM tests across 29 suites**, with zero failures, errors or skipped tests. Android lint reported **zero errors and 32 existing warnings**. All **51 targeted Android checks passed** in the isolated stability package: nine card focus/raster/lifecycle cases, four refresh cases, twelve weather cases, eight playback-history cases, ten Home/navigation cases and eight app-action/Force stop cases. Temporary fixture, stability and instrumentation packages were removed and their absence verified.

The native checks cover A/B/C navigation and layout at normal and 1.3 text scale, finite row boundaries, Home resetting every row, focus/viewport restoration, status-only refreshes, and immediate chronological reordering of Shows and Movies while keeping the selected title focused. Confirmation checks exercise normal and long application names at both text scales, requiring full-height nonoverlapping actions and Cancel as the default. Native screenshots were inspected. A clipped Cancel button found during production review was fixed by reserving an independent action column and scrolling only the dialog body.

Continue watching previously froze initial provider timestamps and deferred row order while focused, even as progress labels changed. Meaningful progress or known episode changes now receive a monotonic local observation time; timestamp/artwork-only changes, initial imports and invalid progress do not. The separate provider observation does not consume Watchlist entries or pretend to be confirmed playback. Native regressions verify these distinctions and that fresh provider progress supersedes an older local position. The owner identified **Game of Thrones** as most recently watched; its existing **I watched this most recently** action was used to establish that confirmed order. The final production screen showed it first and in the hero. A new HBO playback session was not performed to claim automatic end-to-end account tracking. Delayed/shared-account provider updates cannot establish exact viewing time.

The signed **0.4.0 / code 19** APK installed in place. A copy pulled back from the TV matched the **652,107-byte** release artifact, SHA-256 `a4e8a4b4ed73ccd07678e08e1ee17e6237fd2273771e0bb94e71c2af2816f51b`, with the established signing certificate `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`. The public A/B/C, top-navigation and app-action gallery images are fresh unedited TCL captures from this installed build. Older sidebar and discovery captures remain historical.

On the installed release, Netflix's Force stop confirmation showed both complete actions, focused Cancel and returned to the originating app card on Back. No streaming app was force-stopped. A navigation sequence during the earlier visual pass inadvertently opened Crunchyroll's splash; Home was restored, and only that test-induced app focus/recent change was removed using a fresh settings export. Final Home settings, app preferences and personalization matched their pre-polish baselines. Playback data was intentionally retained with refreshed provider data and the owner's latest-viewing confirmation. C Balanced, normal text scale, prettTV as default Home, disabled Google launcher packages and configured/idle recovery were verified. Home ended at the hero with every horizontal row at its beginning; the TV was returned to sleep after checks.

Earlier runs are not counted as passes. Instrumentation input/focus readiness problems were corrected without weakening assertions. Two final attempts stopped before their first case because the TV was asleep; power/window inspection established the cause. The isolated card fixture now keeps its visible window awake and reports detailed readiness diagnostics. The subsequent awake run passed all 51 checks. The crash buffer retained an earlier isolated test-harness assertion crash; no new production CRASH or ANR record was observed.

These are bounded feature, navigation, failure and lifecycle checks. The historical one-hour soak, 500-action stress pass and frame-time benchmark were **not repeated for 0.4.0**, and no sustained frame-rate guarantee is made. Google account / Google TV Watchlist synchronization remains unavailable; the local Watchlist is preserved.

## prettTV 0.3.2 app force stop — 2026-10-28

Hold OK on an eligible installed app in Your apps or Library to choose **Force stop**. Confirmation defaults to Cancel; a verified stop offers Done or an explicit Open app action. The separate non-exported screen uses the existing authorized TV-local recovery identity and key. It does not create a debugging key or authorization prompt, clear app data, restore stock settings or automatically reopen the app. Home and essential TV services are protected. App info provides Android's controls when direct stopping is unavailable.

The final build passed **296 JVM tests across 25 suites**, with no failures, errors or skipped tests. This includes **23 force-stop policy and failure tests** covering device and current-user mismatch, package injection, protected targets, updated preinstalled apps, wrong-user stopped state, target/user changes, command denial, lost acknowledgement, cancellation and verified completion. Android lint reported **zero errors and 32 existing warnings**, with no new warnings from this addition.

All **seven targeted Android checks passed** in the isolated stability package. They covered protected targets and the non-exported screen, safe Cancel focus and Back behavior, held-key suppression, recreation, missing-setup fallback without key creation, recovery-busy handling, and both app-menu entry points. The menu checks verified return to the exact originating card and viewport in Your apps and Library with both D-pad and touch input. The runner removed all three test packages afterward.

Native checks found that canceling from the app-action screen could return focus to the hero. The final change restores the originating card and scroll position without leaving a persistent touch-focus override. Source review also found a recovery-busy guard that could throw from the confirmation handler; it now reports a recoverable busy result without starting recovery. Earlier harness failures involved snapshots, assertions and UI readiness, including one recorded crash from an isolated harness assertion. Those attempts are not counted as passes; after test-harness corrections, the final targeted run passed. No new production CRASH or ANR record was observed.

The signed **0.3.2 / code 18** upgrade installed in place. The installed APK was pulled back and matched the **633,295-byte** release file: SHA-256 `08506d3e4e79106b28d453c1121096e77bf2c66f16e4a4173ec5f6b8fbf25309`, signed with the established release certificate `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`.

A real force-stop was exercised through the production UI against a disposable fixture. Android reported the selected package stopped for user 0, its process was absent, and a private saved-data marker remained intact. Choosing **Open app** then brought the fixture to the foreground with a new process ID, cleared its stopped state and retained the marker. This verifies the selected-app stop/reopen path without stopping a streaming app. On HBO Max, the confirmation focused Cancel and returned to the same app card after cancellation; HBO Max was not force-stopped.

Native screenshots of the app menu, confirmation, success and reopened fixture were reviewed without visual blockers. The default Home remained prettTV with C · Balanced selected, Google launcher packages remained disabled, and recovery remained configured and idle. Home settings other than navigation focus, app preferences and personalization matched their baselines. During navigation testing, Moonlight was inadvertently hidden from Your apps; that entry was restored before the final comparison. All 22 cached titles remained, while provider refreshes changed some identifiers, details, playback positions, durations and launch links; playback fields are not claimed identical. The final screen was prettTV Home with the hero focused, rows at their start and no refresh error.

These were bounded feature, navigation and lifecycle checks; the full historical soak test was not repeated. Force stop does not reset the TV's network or establish a fix for an app's connection, decoder or playback problems. The six proposed UI-polish concepts remain mockups and are not part of this build. Google account / Google TV Watchlist synchronization remains unavailable.

## prettTV 0.3.1 Settings-button repair — 2026-10-20

The signed **0.3.1 / code 17** candidate installed in place. Its **618,071-byte** APK has SHA-256 `86078c6034309bc33c78181ec2b4b4b291346adaa4d46493db684735837ba2ef` and the established release certificate `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`.

**273 JVM tests passed**, including 16 Settings-key policy cases. Android lint reported **zero errors and 32 warnings**. All **three targeted Android checks passed** on the final candidate: the native TCL service intent and fallback, service metadata and disabled test component, and callback sequencing/cancellation. They ran in the isolated stability package without opening another Activity or enabling its Accessibility service. Both test packages were removed afterward. The full UI fault suite and one-hour soak were not repeated for this repair.

The physical TCL remote had previously been captured sending `KEYCODE_NOTIFICATION` (83). Its stock handler selected the disabled Google TV dashboard. The repair handles that TCL alias and standard `KEYCODE_SETTINGS`, dispatches once on a matching release, and opens TCL's existing quick-settings overlay. It does not enable Google TV Home or redirect Home.

Direct invocation of the native panel visibly opened it over an active Moonlight stream without ending the stream. A simulated Settings key also opened it from prettTV Home. The global helper is enabled and bound with key-filter capability; TCL's Auto Start permission had to be allowed after a logged service-bind denial. Window-content access remains disabled, and the helper discards its own-package window-state events.

**Physical global-key verification is pending the owner's single-button check.** ADB-injected keys bypass Android's Accessibility input filter, so a synthetic key in another app cannot validate that path. No global physical-key success is claimed from the service binding or foreground fallback alone. The default Home still resolves to prettTV, and the Google TV launcher/setup packages remain disabled.

Separately, Moonlight's observed HEVC decoder hang was mitigated by preferring H.264, and Sunshine's observed NVENC encoder timeouts were addressed with its documented high-priority configuration. The subsequent stream ran for approximately ten minutes, including a native-panel opening, without a new decoder crash or encoder timeout before a normal stream teardown. Performance stats stayed off. These observations are bounded desktop-stream checks, not a high-load gaming guarantee. See [Moonlight troubleshooting](aerial-and-moonlight.md#tcl-decoder-and-nvidia-encoder-failures).

Recorded results for each release, newest first. Device observations apply to the named build and session; they are not guarantees for every TV. Historical measurements and unverified paths are retained with their original limits.

| Release | Scope | Recorded |
| :--- | :--- | :--- |
| [0.3.0](#pretttv-030-library-experiences-and-earthcam--2026-10-20) | Library experiences, dark Library marks, EarthCam idle playback and recovery focus | 2026-10-20 |
| [0.2.3](#pretttv-023-weather-header--2026-10-17) | Optional weather header and bounded provider/cache checks | 2026-10-17 |
| [0.2.2](#pretttv-022-rounder-app-corners--2026-10-17) | Approved 36-pixel Your apps corners | 2026-10-17 |
| [0.2.1](#pretttv-021-refined-app-cards-and-focus--2026-10-17) | Narrower, rounder app cards and finite focus treatment | 2026-10-17 |
| [0.2.0](#pretttv-020-personal-rows-and-release-hardening--2026-10-17) | Personal rows and release hardening | 2026-10-17 |
| [0.1.10](#pretttv-0110-stock-troubleshooting-recovery--2026-10-17) | Stock troubleshooting recovery | 2026-10-17 |
| [0.1.9](#pretttv-019-scrolling-and-row-navigation--2026-10-17) | Scrolling and row navigation | 2026-10-17 |
| [0.1.8](#pretttv-018-stability-and-failure-recovery--2026-10-17) | Stability and failure recovery | 2026-10-17 |
| [0.1.7](#pretttv-017-stability-fixes--2026-10-17) | Stability fixes | 2026-10-17 |
| [0.1.6](#pretttv-016-pluto-recommendation-priority--2026-10-17) | Pluto recommendation priority | 2026-10-17 |
| [0.1.5](#pretttv-015-app-hide-focus-fix--2026-10-17) | App-hide focus fix | 2026-10-17 |
| [0.1.4](#pretttv-014-service-first-discovery--2026-10-17) | Service-first discovery | 2026-10-17 |
| [0.1.3](#pretttv-013-discover-row--2026-10-17) | Discover row | 2026-10-17 |
| [0.1.2](#pretttv-012-dark-tile-correction--2026-10-17) | Dark-tile correction | 2026-10-17 |
| [0.1.1](#pretttv-011-validation--2026-10-17) | Validation | 2026-10-17 |

## prettTV 0.3.0 Library experiences and EarthCam — 2026-10-20

Version **0.3.0 / code 16** adds Blind Pick and Rabbit Hole at the bottom of Library, after installed apps, plus consistent dark Library cards and readable app marks. The upper Your apps row, C Balanced default and hidden sidebar behavior are unchanged. [Original apps](original-apps.md) describes the metadata sources and limits.

The final source passed **257 JVM tests across 23 suites**, with zero failures, errors or skips. Android lint reported **zero errors and 32 warnings**. All **54 Android fault tests passed** on the final build, including the regression that requires Cancel to hold initial recovery-dialog focus in both D-pad and touch modes.

The signed APK is **614,723 bytes**, with SHA-256 `99051800b08dd13df235ab561a1a1d936f09d08f12a340cd54833f0de709654a` and the established certificate SHA-256 `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`. It installed in place on the TCL, retaining prettTV as default Home, C Balanced and the hidden sidebar.

Native review found a nearly invisible black Pluto wordmark on the dark Library surface. The correction lifts that mark to ivory while retaining its colored rings. Review also found that Blind Pick's freeform summaries could reveal an alternate title or characters. Concealed cards now use only structured media type, genres, runtime and year; a regression covers the summary leak.

Native checks verified Library's six-column layout, labels and glyphs, including the ivory Paramount mark, Disney mark and corrected ivory Pluto wordmark with its colored rings. Blind Pick passed reveal/details, shuffle, media-type selection and a 30-minute filter with no qualifying results. Its concealed visible and accessibility text contained only the structured clues. Rabbit Hole passed title-chooser pagination, changing the starting title, Back navigation and empty connection states. Positive live relationships were not demonstrated: some shared-provider titles lacked enough metadata to establish a connection.

The final build passed two navigation cycles with **94 guarded inputs and two cold starts**, plus **three app-return lifecycle cycles**. The temporary lifecycle fixture was removed.

EarthCam checks verified normal app launch and the actual system **Start now** control. Both reached a playing media session with visible video changes, and **Home** returned to prettTV. A repeated system activation on the final APK after the cooldown also reached EarthCam in the foreground with a playing session and a working Home exit. A natural idle trial then left the TV untouched for ten minutes with its existing idle timer. EarthCam appeared in the foreground with a **PLAYING** session, advancing playback and two visibly different live camera frames; Home returned to prettTV. These checks establish observed playback, not merely a dispatched launch intent.

Aerial Views was uninstalled after the replacement passed these checks, and its package was confirmed absent. The selected prettTV EarthCam screensaver service still resolved afterward.

Two earlier Android reruns stopped after 39 tests at the recovery dialog's initial Cancel-focus assertion, including a retry after remote input was restored. Investigation found that Cancel could not take focus in touch mode. The correction makes Cancel focusable in both input modes and requests its focus after dialog attachment; the final regression passed without weakening the focus assertion. On the production build, **Settings → Return to stock Google TV** opened with Cancel focused in touch mode, and remote OK canceled it. Continue was never selected and no stock restore ran. Recovery remained configured, unpaused and IDLE.

The final crash buffer was unchanged from the precheck baseline, and retained exit records contained no CRASH or ANR. prettTV remained the default Home; the stock Google TV launcher and setup components remained disabled. Home was verified in the foreground, then the TV was returned to its original asleep state.

No Google account / Google TV Watchlist synchronization is claimed. The prior read-only investigation found no rows in the standard Watch Next provider and no accessible Google cloud-watchlist interface. prettTV's local Watchlist remains separate. Personal titles, configured locations, native captures and raw device evidence remain private; the public gallery retains its v0.2.2 captures.

The [earlier candidate entry](#030-candidate--local-checks-october-20-2026) records the predeployment local review. This release has not repeated the one-hour soak or frame-time benchmark; historical results retain their original scope.

## prettTV 0.2.3 weather header — 2026-10-17

The approved design adds an optional location, condition icon and temperature beside the clock in the shared A/B/C header. It retains the 56-reference-pixel header height and existing app/card geometry. Weather starts off with no preset location; the owner can enter a US ZIP and select Fahrenheit or Celsius. Zippopotam.us resolves the ZIP, and nearby NWS stations supply observations. The [usage guide](usage.md#weather-beside-the-clock) describes refresh, stale and unavailable states; [privacy](privacy.md#weather) records requests and local storage.

The signed **0.2.3 / code 15** APK has SHA-256 `e329b43b9333ff9a9688159f82d711089727da56efc1c90f4b3702fbc1d51760` and the established certificate SHA-256 `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`. It installed in place. **221 JVM tests and all 52 Android fault/UI checks passed.** Android lint reports zero errors and 31 existing warnings.

The 12 new [Android weather checks](../launcher/app/src/androidTest/kotlin/fi/jommi/rivi/WeatherRepositoryInstrumentationTest.kt) run in the isolated stability package with synthetic provider responses. They cover:

- Late ZIP responses after Home stops and after repository close, as two separate cases; superseded lookups commit only the newest location.
- Invalid ZIP input and malformed responses preserving the previous location; fresh private-cache loading across stop/start without network requests.
- Corrupt cache and malformed/null observations recovering through the bounded three-station fallback.
- Failed refresh retaining cached data, force-refresh requests honoring Retry-After, and cancellation of a late refresh followed by a successful restart.
- Imported locations never displaying the previous location's cache; disabled weather making no requests and expired readings remaining hidden.
- Invalid restored weather preferences rejected before any store editor is created, plus a valid import; passive header updates preserving focus and child identity across fresh, stale, unavailable and disabled states.

Live NWS observations succeeded on the installed build in A, B and C. Fresh private native captures of all three layouts were visually checked against the approved header. Remote-driven Fahrenheit/Celsius changes, weather off/on and a forced refresh preserved the selected card and viewport; hiding weather kept the clock visible. C also passed reversal across seven app cards, held-Left containment, intentional sidebar entry and return. One real leave-and-return cycle preserved the same Home process, focus and viewport against unchanged content. The public gallery retains its **v0.2.2** captures. Configured locations, weather-enabled screenshots and raw device evidence remain private.

The APK pulled back from the TV matched the signed build. Only the three new weather preference keys changed in Home settings; app and personalization settings were identical. All 21 playback identities, ordering, recency, progress and other title fields were preserved, with two refreshed launch payloads retaining the same destinations. The crash buffer was unchanged and retained exit reasons included no CRASH or ANR. Temporary test packages were removed; C Balanced, Fahrenheit and prettTV's default Home resolver were restored. Recovery remained configured, unpaused and IDLE; no stock restore ran.

An initial Kotlin recursive return-type inference compile failure was fixed before the passing build. Private UI-harness attempts also exposed readiness, label-case, touch-mode and assumed-focus setup problems. Those runs are not counted as passing product checks; the final checks used observed controls and captured focus baselines with remote inputs, without requiring an app-code fix.

These are bounded weather-feature checks. **The one-hour soak, repeated cold-start stress suite and frame-time benchmark were not repeated.** Earlier releases' results retain their original scope.

## prettTV 0.2.2 rounder app corners — 2026-10-17

The owner approved the [36-pixel corner preview](previews/rounder-36/README.md). Your apps now uses that radius for its artwork clip and outline in A/B/C. Width remains 208 reference pixels, gaps remain 12, and heights remain 116/176/94. Library, other cards, focus motion and row navigation are unchanged. The separate two-row concept is not part of this release.

The signed **0.2.2 / code 14** APK has SHA-256 `0aa50401afb945d2f0398c593b890c10e47d845b7e39004db2af8739182e6e69` and the established certificate SHA-256 `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`. It installed in place, and a copy pulled from the TV matched the build hash.

**202 JVM tests and all 40 Android fault/UI checks passed.** The existing card fixtures now exercise the 36-pixel radius. Android lint has zero errors and 31 existing warnings. Fresh unedited A/B/C captures were visually checked and published in the gallery; the focused C Disney+ tile was also inspected for logo containment and outline alignment. C passed reversal across nine app cards, held-Left containment, intentional sidebar entry and return.

Home settings, app settings, personalization, playback identities, recency and progress were preserved. Expected changes were the navigation focus reset and two refreshed Netflix launch payloads; the corresponding destinations and every other cached playback field were unchanged. The crash buffer was unchanged, and retained exit reasons included no CRASH or ANR. Temporary test packages were removed. C Balanced and prettTV's default Home resolver remain selected; recovery was configured, unpaused and IDLE. No stock restore ran.

These are bounded checks for a corner-radius change. The one-hour soak, all-layout stress/lifecycle suite and frame-time comparison were **not repeated**; their earlier results below apply to their original versions. Raw screenshots used only for inspection, device dumps and preference exports remain outside the public repository.

## prettTV 0.2.1 refined app cards and focus — 2026-10-17

The final approved Your apps row uses **208-reference-pixel widths, 22-pixel corners and 12-pixel gaps** in all three layouts. A/B/C retain their respective 116/176/94 heights. Library, sports shortcuts and other content cards retain their existing geometry. The selected card has a clipped ivory spotlight and up to six reference pixels of artwork movement over 180 ms, with the existing 140 ms focus scale. Both transitions settle and cancel on visibility loss or detachment. The approved [rounder-card comparison](previews/rounder-app-cards/README.md) remains labeled as a rendered concept.

The signed final APK is version **0.2.1 / code 13**, SHA-256 `b64ae37734818bfcc4ade924957a43e6a18fe1c2188647b1b912f852c75959d4`. Its certificate SHA-256 is `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`, retaining the established release identity. It installed in place without uninstalling prettTV or clearing app data.

The final build passed **202 JVM tests and all 40 Android fault/UI checks**. Lint reports zero errors and 31 existing warnings. The card fixtures now use the approved 22-pixel radius. They exercise rapid focus reversal, cancellation and reattachment, immediate unattached focus, fixed text/progress/outlines, landscape edge coverage and contained portrait bounds. These checks run in the isolated stability package. Card raster stability does not establish zero idle frames across Home, and the tests do not toggle global system animation settings.

Each final layout passed one navigation cycle, one forced cold start and one real app-return cycle: **141 guarded navigation inputs, three cold starts and three returns**. Cold-start readiness was 644 ms for A, 530 ms for B and 564 ms for C, including ADB overhead rather than fully loaded artwork. All three return cycles strictly preserved the selected card, viewport and Home process with unchanged content. C also passed reversal across nine app cards, held-Left containment, intentional sidebar entry and return. Fresh, unedited [A](screenshots/A-cinema.png), [B](screenshots/B-quiet.png) and [C](screenshots/C-balanced.png) captures were visually checked and replace the public gallery.

The final warmed C route produced 201 rendered frames, 52 janky frames (25.87%), a 17 ms median and 29 ms p90/p95/p99, with zero slow UI-thread frames and the same process throughout. The earlier 0.2.0 baseline below reported 27.0% jank and a 16 ms median. The different card spacing changes the route's visible content, and these short samples do not establish a performance improvement or sustained 60 fps.

The installed APK was pulled back and matched the final hash. All exported Home, app, playback and personalization preferences matched before installation. The crash buffer was unchanged and retained exit records contained no CRASH or ANR reasons. Temporary test packages were removed. C Balanced, its initial feature focus and prettTV's default-Home resolver were restored; read-only recovery status remained configured, unpaused and IDLE. No stock restore was performed. Release inspection confirms a non-debuggable APK without instrumentation, test fixtures or runner classes.

These final checks are scoped to the card refinement. **The one-hour soak was not repeated for 0.2.1.** The earlier candidate and 0.2.0 checks below retain their own artifact and coverage limits. Raw device dumps, account data and settings exports remain private.

### Earlier 15-pixel / 18-pixel candidate

These interim results apply to the implemented candidate with **208-reference-pixel Your apps widths**, existing A/B/C heights of **116/176/94**, **15-pixel corners** and **18-pixel app gaps**. Library grid geometry is unchanged. A clipped ivory spotlight reaches approximately 18% opacity while artwork moves up to six reference pixels over a finite 180 ms focus transition. The existing 140 ms focus scale remains. Hidden or detached cards cancel and settle their focus motion; disabled animations apply final states immediately.

The owner subsequently requested and approved rounder app cards and less space between them. The following historical results apply only to the earlier 15-pixel corners and 18-pixel gaps; they are not substituted for the final build's checks above.

The tested candidate is versionCode 13. Candidate APK SHA-256: `35fa2d0375159353ceb83346ebdf2929a132f68de73891ad6e576b5259f8cffa`. Its verified signing-certificate SHA-256 is `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`, matching the established release identity. The installed APK was pulled back from the TV and matched the candidate hash.

**202 JVM tests and 40 Android fault/UI checks passed.** Android lint reports zero errors and 31 existing warnings. The five additional isolated card checks cover interrupted focus transitions, settling, hidden/detached cards and reattachment, immediate unattached focus state, fixed overlays, landscape edge coverage and contained portrait bounds. Raster stability demonstrates that tested card pixels settle; it is not a measurement of zero idle frames throughout Home. These tests do not directly toggle the TV's system animation setting.

#### Completed device checks

All three layouts passed three navigation cycles each: **423 guarded inputs, six forced cold starts and nine leave-and-return cycles** in total.

| Layout | Guarded inputs | Cold-start times | Leave/return cycles | Strict position checks with unchanged content |
| --- | ---: | --- | ---: | ---: |
| A · Cinema | 141 | 697 ms, 557 ms | 3 passed | 2 |
| B · Quiet | 141 | 535 ms, 510 ms | 3 passed | 3 |
| C · Balanced | 141 | 572 ms, 531 ms | 3 passed | 2 |

Cold-start times of **510–697 ms** include ADB overhead and measure a focusable Home, not completed network artwork or playback readiness. All nine lifecycle cycles preserved Home process continuity and usable focus. Seven cycles also verified the same focus and viewport against unchanged content. Content signatures changed during the first A and first C cycle, so those two runs do not claim strict position equivalence.

The separate C row-navigation check passed reversal across nine app cards, held-Left containment, intentional sidebar entry and return to the original card. Actual A/B/C native Home captures were recorded and visually reviewed for this intermediate candidate. Those superseded captures remain private; final-release gallery captures are recorded separately.

An initial A setup used taps at observed control bounds to select the layout, leaving Android in touch mode. The stress harness failed its focus-readiness precondition before sending any test inputs (`inputActions: 0`). Returning to remote navigation restored the expected focus, and the subsequent A run passed. No app-code change was required for that setup failure; the initial result remains a failed precondition rather than a passed test.

#### Bounded C motion comparison

The same warmed C navigation route was measured before and after the card update:

| Measure | Before | Card-focus candidate |
| --- | ---: | ---: |
| Rendered frames | 200 | 200 |
| Janky frames | 54 (27.0%) | 53 (26.5%) |
| Median frame time | 16 ms | 17 ms |
| 90th percentile | 27 ms | 28 ms |
| 95th percentile | 28 ms | 29 ms |
| 99th percentile | 28 ms | 29 ms |
| Slow UI-thread frames | 0 | 0 |

Jank count decreased by one while measured frame-time percentiles increased by one millisecond. These short samples do not establish a performance improvement, sustained frame rate or broad-device result. No large change is apparent in this route; remaining missed frame deadlines are retained in the record.

Final private exports matched the pre-install baseline exactly across all four groups: Home, apps, playback and personalization. The crash buffer was byte-for-byte unchanged. Retained exit records contained no CRASH or ANR reason; requested force stops and the retained system invalid-start record were accounted for. No temporary test packages remained. Read-only recovery diagnostics reported configured, unpaused and IDLE; prettTV remained the default Home with C Balanced and the feature focused. No stock restore was executed.

This is a bounded patch check, not a repetition of the complete 0.2.0 feature-release gate. The one-hour soak was **not rerun** for this candidate, and the earlier release's broader A/B/C results do not certify it. Raw device traces, settings and viewing data remain private.

## prettTV 0.2.0 personal rows and release hardening — 2026-10-17

This release adds the separate Watchlist row, configurable row order/visibility/card sizes, title details, recommendation feedback, session Undo, explicit episode follows, favorite teams and optional Home-only kickoff reminders. A bounded persisted snapshot supports offline Home. Settings now offers verified official updates with an explicit download and Android installation confirmation. C Balanced remains the default; A and B retain their native dark layouts.

The final signed candidate is versionCode 12, using the existing release certificate. APK SHA-256: `fbd54e4d7489cc421bfaa5ef072db3124bae07a5e24deafeff2c4c6eb8fe61f3`. It was installed in place without uninstalling prettTV or clearing the owner's data.

202 JVM tests passed. All 35 Android fault and UI checks passed on the TCL in the isolated test package. They cover corrupt/oversized artwork and snapshots, interrupted work, strict settings migration/import, Watchlist playback consumption and Undo, row controls, 72-entry Watchlist pagination, rapid refresh races, focus visibility, provider-row identity reuse, episode and sports policies, recovery failures, and opening/closing Updates. Android lint reports zero errors and 31 individually reviewed warnings: 22 retained upstream unused resources, four programmatic-view constructors, two TV orientation locks, two original vector raster warnings, and the Disney vector path warning. No blanket suppression was added. The test harness itself passes 57 offline assertions, including multiple retained Home activities, transient no-focus settling, persistent focus loss, timeouts, duration and coverage checks.

Testing found and fixed an Updates startup crash on the TCL caused by requesting its window insets controller before the decor view existed. A regression now opens the real activity. Other fixes preserve focus through consecutive partial/full refreshes, keep replacement cards visible, distinguish Watchlist identities when provider row IDs are reused, retain episode-specific destinations, prioritize favorite teams before fixture limits, validate all restored settings before mutation, and bound background work and storage. Earlier-candidate failures remain in the private evidence; they are not counted as final-candidate passes.

### Final device gate

Each layout passed 12 navigation cycles and 564 guarded inputs: 1,692 inputs total. The final build passed 25 forced cold starts across A/B/C; a focusable Home returned in 521–878 ms including ADB overhead, without waiting for all network artwork. All 50 real leave-and-return cycles preserved the same focus and viewport with unchanged content. Temporary test packages were removed and independently checked absent.

The owner shortened the requested soak to one hour while it was running. Navigation stopped after the first saved checkpoint beyond that duration: **3,639.46 seconds, 31 samples and at least 1,278 guarded inputs**. All samples used the same process and C Balanced, with valid focus, populated feeds, no reported refresh/shared-provider errors and saved snapshots. The largest diagnostic sample gap was 121.78 seconds. Post-stop read-only captures confirmed the same process and usable Home.

This is a **separate passed review of the approved one-hour checkpoints**, not a completed two-hour harness run. Host Ctrl-C ended the original 7,200-second process before its final result file was written; that native outcome remains unrecorded. The review derives duration and continuity from saved samples and final captures, and does not invent a final observation-gap aggregate. The revised repeatable harness accepts a one-hour minimum. Its duration tests still reject incomplete requested runs.

Soak PSS ranged from 74,733 to 85,745 KiB (73.0–83.7 MiB), ending at 81,756 KiB. First- and last-quarter means were 81,238.71 and 81,264.86 KiB, a 26.14 KiB difference: no sustained growth was apparent in this window. At the last checkpoint, cumulative rendering showed 3,666 frames, 769 janky frames (20.98%) and p99 27 ms. This lighter mixed navigation/idle route is separate from the before/after comparison below and is not evidence of a locked frame rate or indefinite leak-free operation.

The retained crash buffer was unchanged from the final-candidate baseline. The old Updates crashes remain historical evidence; no new crash or ANR was recorded. Retained exit records contained only the requested cold-start force stops preceding the soak. The installed APK was pulled back and matched the release hash. Home/app preferences and all stored playback timestamps were unchanged. All 21 cached viewing records were retained; their serialization gained empty IMDb/year fields, and two Netflix launch payloads refreshed without changing their destination. C, the default Home resolver and idle recovery state were retained.

The final row-navigation check passed reversal across nine app cards, held-Left containment, intentional sidebar entry and return to the original card. Actual A/B/C Home screenshots were refreshed from the TV. The feature-dialog test evidence is functional; the Home screenshots are not a visual certification of every new dialog.

Both stock-recovery confirmations were opened and canceled on the final build. Read-only preflight recognized the saved ten-package setup. Recovery returned to its idle state and prettTV remained Home. The full restore was deliberately not performed on the owner's TV; success and interruption cases use isolated/fake state.

Updates opened on the real TV and returned normally with Back. Its live check safely rejected the older GitHub release, which lacked the new verification manifest. Policy/transfer tests cover invalid checksums, identity/certificate/version rejection, cancellation and interrupted downloads. A future-version installation through Android's installer has not been exercised end to end on this TV. The standalone signed APK remains the installation route for this release.

### Bounded motion comparison

The same paced C route was warmed once and measured twice on each build. Android `gfxinfo` reported:

| Measure | Previous 0.1.10 | Final 0.2.0 |
| --- | ---: | ---: |
| Rendered frames | 190 | 161 |
| Janky frames | 68 (35.79%) | 53 (32.92%) |
| Median frame time | 17 ms | 17 ms |
| 95th percentile | 28 ms | 27 ms |
| 99th percentile | 28 ms | 31 ms |
| Slow UI-thread frames | 0 | 1 |

The measurements are mixed: jank share and p95 decreased slightly, while p99 increased. Added rows change the content traversed despite the same input script. These short hardware samples do not establish a broad performance improvement or sustained 60 fps. Remaining frame-deadline misses are reported rather than hidden. Raw frame traces, device logs, settings and viewing data remain private.

## prettTV 0.1.10 stock troubleshooting recovery — 2026-10-17

The final Settings item now opens two separate confirmation screens. Both initially focus Cancel and consume held/repeated OK input. A read-only connection check separates them; the final confirmation expires after two minutes. Restoration repeats the checks before writing. The saved baseline and newly generated RSA key stay in private TV storage and are excluded from backups and releases. No external intent or diagnostic command can execute the restore.

The engine restores only recorded, allowlisted package states and the two Private DNS settings, verifies every write, then selects and opens the saved Google TV Home. Missing packages/components, explicit component disabling, wrong identity/firmware/user, and conflicting changes stop recovery. Interrupted attempts preserve already-restored apps and report partial progress; they do not disable a working Home to roll back. No apps, logins or media data are erased. Optional prettTV helpers pause after successful restoration.

139 JVM tests passed, including 27 ADB protocol/authentication/failure tests and 17 restore-engine tests. Engine tests simulate connection loss before and after every mutation, silent write failures, state drift and retry. Four Android recovery tests joined the six existing decoder/worker tests: all ten passed on the TCL in the isolated test package. The importer passed 29 synthetic cases without TV changes. Android lint reports zero errors and 33 warnings. The signed release retains the existing certificate and installs as versionCode 11.

On the actual TV, the private original setup record was imported and the owner's separate local recovery key was authorized. The read-only check successfully verified all ten recorded packages, DNS, original stock Home, current Home, user and device identity. The second confirmation was displayed and canceled with the remote. The first confirmation's default Cancel path was also checked. Real screenshots are included in [recovery documentation](stock-recovery.md). The TCL sends late close packets for completed ADB streams; the client now ignores only bounded, validated packets from known completed streams, with a regression reproducing the observed sequence.

After cancellation, the disabled package list, AdGuard DNS and prettTV default Home were unchanged. The full exported home/app/playback preferences matched before the update, including C Balanced. Temporary test packages were removed. **The full restore was deliberately not executed on the owner's TV.** System-changing success and interruption paths were exercised with fake shell state; live testing covered authorization, preflight and cancellation. This button requires prettTV to run and authorized TCP debugging to remain available; it is not recovery for a device that cannot boot.

## prettTV 0.1.9 scrolling and row navigation — 2026-10-17

Scroll events now coalesce artwork visibility work into at most one scan every 80 ms, with a trailing scan for the settled viewport. Stop and rebuild cancel pending scans. Assigning an unchanged bitmap no longer invalidates a card, and offscreen cards are cleared only when they actually hold artwork. Canvas drawing reuses geometry and cached typefaces. The existing 140 ms focus animation and visual design are preserved.

Horizontal navigation now explicitly selects the adjacent card rather than relying on framework scrolling that can leave focus behind. The sidebar opens only from the logical first card at scroll position zero, on a fresh Left press; held Left cannot spill into it. A stale first-card focus in a scrolled row reveals the start before accepting another Left for the sidebar. Nested sports-app cards and fixed Library rows use the same boundary rules. Horizontal reveal animations last 180 ms, retarget from the current offset and respect disabled system animations. Stop/rebuild completes movement before preserving the viewport.

The sidebar captures its return card before hiding the rail. Hiding the focused rail can synchronously move focus to the hero; capturing first prevents that callback from replacing the intended destination. The on-TV test exposed this issue in the initial candidate, and the final build passed after correction.

The signed release and isolated test APKs build. All 95 JVM tests pass, including seven new row-navigation regressions; Android lint reports zero errors and 32 warnings. Scoped code reviews found no remaining changed-path regressions. v0.1.9 installed in place on the TCL as versionCode 10 with the established signing certificate. The final release APK SHA-256 is `60eaa08664b04d6b6788fa9d6c9455b98609dca11404bef8aafe1dc34340574b`.

The row-navigation test reproduced held Left spilling into the sidebar on v0.1.8. On final v0.1.9 it passed reversal across nine app cards, the held-Left boundary, a fresh Left opening the sidebar, and Right returning to the original app. Two additional rapid-navigation loops and two forced cold starts passed. Three real leave-and-return cycles preserved the selected scrolled app, viewport and Home process. The temporary lifecycle fixture was removed. C Balanced and its artwork were visually checked on the TCL, then Home was returned to its initial position.

The same paced C navigation script warmed the route once and measured two routes on each signed build. Android `gfxinfo` reported:

| Measure | v0.1.8 | v0.1.9 |
| --- | ---: | ---: |
| Rendered frames | 179 | 188 |
| Janky frames | 126 (70.39%) | 60 (31.91%) |
| Median frame time | 46 ms | 17 ms |
| 95th-percentile frame time | 73 ms | 28 ms |
| 99th-percentile frame time | 93 ms | 28 ms |
| Slow UI-thread frames | 109 | 0 |

These are bounded hardware samples with the same scripted input and existing device settings, not sustained 60 fps or broad-device benchmarks. The navigation fix changes focus/scroll behavior, and animations can change frame counts. Remaining frame-deadline misses are visible in the results; no locked-frame-rate claim is made. Raw frame data remains local.

Final diagnostics reported C Balanced, 36 apps, 21 watching records, 60 entries per discovery/catalog row and no feed/app refresh errors. The retained crash buffer contains no prettTV crash; retained exit reasons show package updates and requested force stops, with no crash or ANR reasons. The default Home resolver remains prettTV, and no temporary test packages remain. Every exported app and playback preference matched the pre-test export; Home preferences differed only in transient focus.

## prettTV 0.1.8 stability and failure recovery — 2026-10-17

Failed shared TV-provider reads retain the last successful watching, preview and channel snapshots; valid empty results still clear them. Retained content is filtered against currently installed apps, and cancelled refreshes cannot replace the snapshot. Diagnostics distinguish failed shared-provider reads from an empty feed. App discovery failures retain existing apps and retry while Home is visible. Individual label/icon failures no longer abort the remaining app worker, and cached app-tile dimensions and file size are checked before bitmap allocation.

88 JVM tests pass, including seven new regressions for shared-feed retention, empty responses, recovery, removed apps, individual icon failures, cancellation and app-discovery recovery. The release and isolated test APKs build successfully. Android lint reports zero errors and 38 existing warnings. Builds now pin Ubuntu 24.04 and the Gradle distribution checksum; CI compiles the test APKs and retains unit-test/lint reports. CI does not execute the Android device tests.

Six Android fault tests passed on the TCL using a separate application ID: real large-image downsampling, corrupt/oversized artwork rejection followed by recovery, completion of all 100 requests under queue saturation, cancellation suppressing stale callbacks, loader-close suppression and corrupt app-tile cache recovery. The generated fixture provider runs inside the isolated target's process because the TCL blocks externally hosted test-provider autostart. No TV policy was changed. Both test packages were removed, and release APK inspection found no fixture-provider or instrumentation-runner class markers.

The signed v0.1.8 release installed in place as versionCode 9 with the established release certificate. On the final build, 15 remote-navigation cycles preserved process continuity and valid focus. Ten real leave-and-return cycles preserved the same selected title, vertical/horizontal offsets and Home process; the temporary do-nothing app was removed afterward. Five forced cold starts returned to a focusable Home in 696–788 ms including ADB overhead. Those timings do not measure fully loaded artwork or playback readiness. Navigation PSS samples ranged from 61,801 to 69,789 KiB; this is a bounded sample, not a long-term memory-growth result.

Final diagnostics show C Balanced, 36 apps, 21 watching records, 60 entries in each discovery/catalog row and no refresh/app-discovery errors. The default Home resolver still selects prettTV. No prettTV crash appears in the retained crash buffer; retained exit reasons are package updates and the requested force stops, with no crash or ANR reasons. All temporary test packages are absent. Every exported app and playback preference matched the pre-test export; Home preferences differed only in transient focus. No sustained-frame-rate or indefinite-uptime claim is made.

See [repeatable stability checks](stability-testing.md) for the fault, navigation and lifecycle scripts. Raw device dumps remain local because they may contain viewing history and installed-app identities.

## prettTV 0.1.7 stability fixes — 2026-10-17

Catalog refreshes reuse the last successful results instead of briefly removing catalog cards before loading them again. Failed catalog requests retain previous results; a valid empty response clears them. Disabled, hidden and uninstalled sources remain filtered, and retained new releases still age out. Cancelled refreshes cannot deliver obsolete results; unexpected refresh exceptions are recorded by class name and leave the next refresh scheduled.

Artwork requests cancelled when Home stops are retryable on return. Failed or rejected requests complete explicitly and retry after a 30-second backoff. Compressed image cache writes use temporary files and atomic replacement, with reads/writes serialized across loader instances; decoder-rejected entries are discarded. Cache-write failures do not prevent delivery of downloaded artwork. Worker counts, memory/disk limits and HTTPS-only remote downloads remain bounded. Sidebar focus and its underlying content destination survive screen rebuilds; sports rows now participate in horizontal-position restoration.

81 JVM tests pass, including 11 new regressions covering catalog retention/filtering/expiry, artwork lifecycle/backoff and concurrent cache replacement/recovery. The signed release builds successfully. Android lint reports zero errors and 38 existing warnings; CI now runs lint explicitly alongside unit tests and the release build. The APK retains the established release certificate and installed in place on the TCL as versionCode 8. App preferences and playback history matched the pre-update export; only the saved focus key changed.

Remote-navigation verification hid Prime Video from Your apps, moved focus to its next neighbor YouTube, and retained Prime in Library. Restoring it from Library retained focus on Prime there. The temporary hide was undone. The initial touchscreen-driven probe is not used as evidence of D-pad focus behavior.

A 135-second on-device sample crossed an automatic refresh (completed count 2 → 3). All four discovery/catalog rows retained 60 cards; the selected New releases identity, vertical offset 2186 and horizontal offset 1692 were unchanged in every sample. C subsequently returned to Home with artwork populated. Additional navigation occurred during the Settings-return probe, so that probe does not establish an isolated stop/resume artwork test; cancellation and retry are covered by the regression tests. No prettTV crash was found in the retained crash buffer. These are bounded checks, not a sustained frame-rate or long-duration reliability claim.

### Debugging a future regression

With an authorized ADB connection, `adb shell dumpsys activity dev.zane.pretttv --feed-diagnostics --viewport-diagnostics` reports layout, card counts, focused identity, row offsets, loaded artwork count and completed refresh count. `REFRESH error` identifies unexpected refresh exceptions; provider/network fallbacks can still occur without an unexpected exception. Capture a before/after pair around the failing interaction. For an app crash, inspect `adb logcat -b crash -d` for the prettTV process. Unit-test and lint reports are under `launcher/app/build/reports/` after the README build command.

## prettTV 0.1.6 Pluto recommendation priority — 2026-10-17

Pluto TV now has a separate fallback tier in Suggestions and Discover, after other app/catalog sources and before Stremio. The tier applies before deduplication, allocation and the 60-title limits, and is not overridden by launch recency or a selected-service entry. Trending, app availability and personal viewing-history rules are unchanged.

70 JVM tests pass. Two new regressions cover a large Pluto feed that must not displace other apps, and sparse rows where Pluto remains available after other sources but before Stremio. The signed v0.1.6 APK installed in place on the TCL.

## prettTV 0.1.5 app-hide focus fix — 2026-10-17

Hiding a focused Your apps tile now selects the next surviving neighbor, the previous neighbor at the end, or the empty-row chooser when none remain. Library and sports shortcuts keep their own focus identity because hiding affects only Your apps. Favorite rearrangement follows the same app. The app menu captures its originating focus and scroll positions and applies its action after dismissal. Screen rebuilds restore saved horizontal positions after layout; a pending restoration survives another feed-triggered rebuild. Local app arrangement no longer restarts recommendation fetching.

68 JVM tests pass, including three new focus-policy regressions for middle/first/last removal, multiple missing neighbors, an empty row and reordered apps. The signed update installed in place on the TCL. Navigation reached a scrolled app row and the app options menu, but the hide operation did not apply before unrelated TV navigation resumed. The TV subsequently entered Stremio; remote input was stopped. The hidden-app set remained unchanged at 24 entries. This pass does not claim a completed on-device hide/restore or Library-focus check. Earlier visual captures still describe the unchanged design.

## prettTV 0.1.4 service-first discovery — 2026-10-17

65 JVM tests pass. Eleven new policy tests cover large early free feeds, allocating multiple providers to both Suggestions and Discover, explicit service priority, conservative viewing-activity inference, app intent preservation, unknown/ambiguous popularity matches, cross-row exclusions, 60-title bounds and empty input. The signed v0.1.4 update installed in place on the TCL; C Balanced, the local hero and dark icons were retained.

On-device diagnostics report 60 Suggestions, 60 Discover and 60 Trending entries. Suggestions and Discover start with Disney+ and Prime Video, with Apple TV also present before general/free feeds. Trending starts with Apple TV and Crunchyroll's explicit popular channel; YouTube's published Trending and Cinemeta fill later slots. The observed Netflix and HBO apps publish watching records but no preview recommendation cards. Their account catalogs were not scraped or fabricated. Genre fields were empty in the observed preview feeds, so provider balancing supplies variety without inventing genre classifications.

The native service selector displays the inferred choices and supports a local explicit override or a return to viewing-activity inference. Its UI was captured on the TV. A signed-in state is not claimed: shared progress is only a default signal. During remote checks, unexpected navigation was observed; inputs were paused to avoid overlapping with the owner. This pass does not claim an isolated save/restart interaction test. The new row capture at docs/screenshots/discover-row.png shows non-anime films and series, provider labels, focus treatment and the Suggestions → Discover → Trending order in C. All layouts use the same row builder and policy; this pass did not repeat the earlier A/B/C layout checks.

The shared-provider scan remains bounded at 5,000 scanned records, 2,000 accepted cards and 300 per app, with 60 visible entries per row. Public channel labels and weights are read; opaque provider-internal identifiers are no longer decoded. Existing cached catalogs are reused. Optional Android special-access settings and viewing-history ordering were not changed.

## prettTV 0.1.3 Discover row — 2026-10-17

Added Discover immediately below Suggestions and above Trending through the shared row builder used by A/B/C. The row reuses the current cards, D-pad behavior, horizontal scrolling and artwork limits. It selects up to 60 additional titles from already-fetched provider/catalog data, excluding normalized titles in watching, Suggestions, Trending and New releases. Preferred app sources precede Stremio; duplicate titles retain the preferred source. No additional network endpoint or request was added.

54 JVM tests pass, including cross-source duplicate/exclusion behavior and applying the row limit after exclusions. The signed update installed in place. The TV supplied 60 Discover entries; UI hierarchy checks verified Suggestions → Discover → Trending in all three layouts. Moving six cards right in Discover reached an additional title and scrolled the row. C and the Home position were restored afterward. The new screenshot is docs/screenshots/discover-row.png. Dark app icons, viewing-history behavior and special-access settings were unchanged.

## prettTV 0.1.2 dark-tile correction — 2026-10-17

The reported rollback was checked against the installed package: v0.1.1 and C Balanced were still selected. The certificate reinstall had removed cached artwork; unmapped Disney+ and HBO then rendered their installed bright/gradient banners. Version 0.1.2 uses an attributed Disney+ foreground vector on the common dark ground and an unmodified bundled white HBO logo. Cache generation icons4 invalidates the former tiles. Neither mapped app now depends on installed artwork.

The signed v0.1.2 update installed in place without uninstalling or resetting preferences. The new cache generation rendered dark tiles on the TV; A/B/C captures were refreshed, with C restored and The Night Agent still the hero. The same 52 JVM tests pass. An additional Android cache-only clear command did not return, so its client was stopped; explicit completion of that command is not claimed. Source-level cache independence and the new-generation TV renders are the evidence. No launcher behavior, viewing-history policy or special-access state changed.

## prettTV 0.1.1 validation — 2026-10-17

Signed release built with JDK 17, Android SDK 34 and build-tools 35.0.0. All 52 JVM tests pass: 16 app-model, 14 content-policy, 7 sports-policy, 7 playback-policy and 8 RBTV match-policy tests. The PowerShell and Bash installers passed eight isolated checks: fresh installs include both APKs; existing RBTV is preserved; launcher-only installs one APK; a bad companion checksum installs neither. The restore script passed syntax checks but was not run against the configured Home.

On the owner's TCL Android 14 / 32-bit ARM TV, package dev.zane.pretttv was installed and selected as default Home. Local settings were backed up, migrated and compared before the previous package was removed. Title filters, favorites and C selection survived. After force-stop and Home, C returned with The Night Agent as the hero. That title was corrected using the owner's explicit report and the local “I watched this most recently” control; it is not evidence of automatic playback tracking.

All three native layouts were captured on the TV at its 1920×1080 UI resolution. The sidebar is hidden initially, appears on Left at the first card, and closes on Right, Back or a destination. Library opens the full app grid. A temporary Prime Video hide test reduced Your apps from 34 to 33, left Prime accessible in Library, and offered “Show in Your apps row” there. Restoring it returned the row to 34. Search and content-history independence are verified in source; no streaming account state was changed. C and normal font scale 1.0 were restored. The prior 1.3 font-scale capture also passed the scoped visual review. Disney's fine wordmark now receives appropriate logo bounds instead of showing as a tiny square.

The default Home resolver points to dev.zane.pretttv/fi.jommi.rivi.MainActivity. Observed sources supplied 21 watching records, 59 app suggestions, 59 Trending entries, 60 New releases and 34 sports fixtures. Providers may publish stale or shared-account records. Provider timestamp refreshes alone cannot displace locally confirmed playback; initial provider ordering is retained until there is local confirmation. Missing usable metadata is not guessed.

Optional Notification access for identifiable active media sessions and Accessibility access for bounded RBTV game matching remain disabled on the owner's TV pending approval. Their policies are unit-tested, but end-to-end automatic recency and matching-game handoff are **not hardware-verified**. The ordinary RBTV app-opening fallback was verified. No stream playback or server-selection success is claimed.

The screenshots in docs/screenshots are fresh, unedited captures of A, B, C and the expanded sidebar, explicitly authorized for public publication. Private settings exports, device dumps, signing keys and raw traces remain outside Git. Source art and provider content retain their owners' rights.

### Performance evidence limits

The panel is 60 Hz; sustained 60 fps is not claimed. A historical 0.1.0 navigation sample rendered 262 frames with 13 janky frames (4.96%), median 25 ms, p95 36 ms and p99 42 ms. That single scripted sample is not a benchmark of 0.1.1. No new performance claim is inferred from the UI screenshots or unit tests. The native renderer retains bounded artwork workers/caches and avoids a web UI or continuous animation.

Final scoped visual confirmation: Disney+ sizing resolved across A/B/C; the expanded sidebar capture includes Library and focused Home; no material regression observed. The final release was re-signed with a prettTV-named certificate and reinstalled with every backed-up preference value compared successfully. Signing-certificate SHA-256: `46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded`.

Publication checks: GitHub Actions passed for release source bff82461576d81404589a63ab51acd85ad42ae51. Public repository access and an unauthenticated download of prettTV-0.1.1-with-RBTV.zip were verified; the downloaded SHA-256 matches e7f02cc4bb0f7ea955cd2382b823ebd19d6850d3b874091efb0fecd70743fae3. The retired release/tag and old-named branch were removed after local backups. Historical source commits remain intact.
## 0.3.0 candidate · local checks, October 20, 2026

This entry records the earlier local candidate before deployment. The [current 0.3.0 entry](#pretttv-030-library-experiences-and-earthcam--2026-10-20) records subsequent work.

This candidate adds Library-only Blind Pick and Rabbit Hole, consistent dark Library cards and glyphs, a contrast correction for the known monochrome Paramount mark, and an optional EarthCam idle handoff. It has **not yet passed on-TV validation or been deployed**.

The final local source passed **257 JVM tests** with zero failures, errors or skips. Android lint reported **zero errors and 32 warnings**: 22 retained upstream unused resources, four programmatic-view constructors, three TV orientation locks, two existing vector raster warnings and the Disney vector path warning. Release, isolated stability target, Android instrumentation and lifecycle-fixture APKs built successfully. The production APK is 616,683 bytes and verifies with the existing production certificate.

Static review found and corrected metadata work on the UI thread, runtime/filter refresh behavior, lost artwork after returning from another app, relationship filtering after result limits, cross-provider dismissal handling and EarthCam's silently rejected-launch fallback. Regression coverage includes metadata identity/limits, concealed-title variants, strict filter behavior, verified cross-provider relationships, cooldown bounds and dismissal migration. The new Android storage checks have been compiled, not run on the TV.

Native visual, focus/navigation and lifecycle checks, actual EarthCam camera playback and system idle activation remain pending the owner's deployment window. Aerial Views remains installed until the replacement is verified. Rendered proposals are labeled as mockups; no personal TV captures are published by this candidate.

The Google account / Google TV Watchlist is not synchronized. Read-only investigation found no rows in the TV's standard Watch Next provider and no accessible Google cloud-watchlist interface. The existing local Watchlist is preserved; an account import requires a separately accessible user-authorized source.
