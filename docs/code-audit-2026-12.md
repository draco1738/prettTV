# prettTV 0.10.0 code audit

[Project](../README.md) · [Validation history](validation.md) · [Testing guide](stability-testing.md)

Reviewed the Split candidate at `b31f0e6` and tested the local changes below. The review covered the launcher, shortcut apps, stability build, desktop utilities, installers, recovery scripts and release workflow. Detailed tracing concentrated on navigation, artwork, viewing history, backup integrity and test reliability. The audit used the PC and isolated fixtures. No television, streaming account or published release was changed.

## What changed

| Area | Finding | Repair |
| --- | --- | --- |
| [Settings backup](../tools/portable-settings-backup.py) | A Java startup notice on the diagnostic stream could precede the binary snapshot and break verification. Three PC tests reproduced the failure. | Keep the validator’s binary output separate. Check the exit code, byte limit and verified readback. Preserve ADB diagnostics. |
| [Split navigation](../launcher/app/src/main/kotlin/fi/jommi/rivi/SplitControls.kt) | A progress update rewired the D-pad even when the layout stayed the same. Returning from a shortcut could land on the default app. | Keep the previous return target until the visible row count, layout, shortcut width or app connection changes. Added a native regression check. |
| [Director’s Desk](../launcher/app/src/main/kotlin/fi/jommi/rivi/DeskCatalog.kt) | A second service could repeat a title already in the queue. Rebuilding all shortcut identifiers also repeated work on unrelated updates. | Deduplicate automatic picks by normalized title, keep explicit provider choices and reuse only stable identifiers. Refresh episode destinations and discard removed identities. |
| [Scrolling](../launcher/app/src/main/kotlin/fi/jommi/rivi/ShelfWindow.kt) | Every pixel of movement allocated and sorted the set of cards to keep mounted. | Reconcile only when the visible range or retained focus changes. Preserve the focused card through a jump until focus transfers. |
| [Image scheduling](../launcher/app/src/main/kotlin/fi/jommi/rivi/MainActivity.kt) | Each scan copied and sorted artwork requests and repeated visibility checks. | Classify cards in one pass, cancel stale work, serve visible cards first, then check the budget for up to two nearby cards. |
| [Balanced artwork](../launcher/app/src/main/kotlin/fi/jommi/rivi/PresentationArtworkResolver.kt) | The resolver flushed the entire cache for each result and again at the end, including on cache hits. | Deliver matches progressively. Write once per changed batch, retry a failed write on the next eligible pass and leave a clean cache alone. |
| [Build checks](../.github/workflows/build.yml) | Several offline checks ran only by hand. Some Kotlin checks could silently compile against a sibling checkout. | Added Windows and Linux simulation jobs. The history, sizing, artwork and backup checks use build outputs from this checkout. Build the current classes before running them. |

Removed four unused upstream view classes and 18 orphaned strings. The historical Rivi architecture notes and credits remain available. The changes preserve existing pin IDs, launcher settings, layout selection, history storage and backup format.

## What the numbers mean

- A synthetic 60-card shelf received 4,001 one-pixel updates. Only 79 required recomputing mounted cards. Geometry was also checked in both directions at 1280 and 1920 reference widths.
- A 60-title fixture refreshed 100 times, with new episode destinations and artwork. The catalog encoded 60 identities in total. Every refresh returned the new episode instance.
- A batch of six new negative artwork results now makes one atomic file write instead of seven. A repeat with fresh entries makes zero. A simulated disk failure retried successfully without repeating a network request.

These are counts of operations in controlled tests. TV frame times, button latency and memory usage still need device measurements.

## Validation and limits

| Check | Local result |
| --- | --- |
| Launcher release JVM suite | 821 passed, one Windows symbolic-link test skipped. |
| Android builds | Verified debug signatures on six APKs covering the release variant, stability app, instrumentation, test app and both website shortcuts. |
| Android lint | Zero errors. Launcher warnings fell from 29 to eight. Both website shortcuts had zero warnings. |
| Focused checks | 88 history, 55 settings, 25 artwork, five sizing and 13 PC backup tests passed. Three recorded public artwork matches replayed. These suites overlap the full JVM run. |
| Distribution and recovery | Ten release checks passed. Ten installer checks passed per shell with one symbolic-link skip per shell. Both used simulated ADB and an archived 0.7.0 bundle whose checksum matched the saved manifest. All 32 restore scenarios passed. |
| Developer tools | Eight benchmark comparison tests and 73 diagnostic assertions passed. Checked 17 Python scripts, 12 Bash scripts, 12 PowerShell scripts, 48 XML files and four JSON files for syntax. Parsed the workflow YAML locally. |

One loopback test initially received fewer than three response writes before its deadline during a concurrent build. A separate full test run passed. Both slow-response tests also passed five consecutive paired runs with the original assertions. Keep monitoring the timing fixture on busy hosts.

The eight lint warnings cover four TV orientation declarations, three vector artwork warnings and a custom view constructor. The compiler also reports deprecated Android APIs. None of these were hidden with new suppressions.

GitHub Actions and the new Android focus assertion still need execution. Before deployment, verify physical Up and Down after a background refresh, switching between layouts, rapidly reversing a long shelf, resuming an updated episode and returning Home under memory pressure. Compare identical device and network conditions with the prior build. Historical TV results apply only to the builds recorded in [validation history](validation.md).

## Next upgrades in priority order

1. **Measure remote response on real hardware.** Extend the existing benchmark to track the time from a D-pad event to the first frame showing the new focus. Record the median and 95th percentile for cold Home, warm return and rapid reversals. Keep the results in local test reports.
2. **Explain the latest title.** Add a “Why this title?” action with service, last observation and evidence source. Offer a reversible “Not mine” action for shared accounts. Keep guest activity and private titles out of diagnostics.
3. **Separate Home responsibilities.** The main activity has over 2,300 lines. Move artwork scheduling and remote routing behind separate, testable interfaces. Preserve the existing layout and physical button behavior with replayable navigation cases.
4. **Protect TV layouts in CI.** Run the detached Split views at normal and enlarged type in an isolated Android target. Check focus order, progress bars, title truncation, empty rows and the return path to the same app. Keep device testing for hardware-specific behavior.
5. **Modernize full-screen behavior once.** Share the version-aware system bar handling already used by the updater. Verify the launcher, overlays and search on both old and current Android TV before removing the legacy paths.
