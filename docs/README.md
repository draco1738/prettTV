# prettTV documentation

[← Project overview](../README.md) · [Download](https://github.com/draco1738/prettTV/releases/latest) · [Credits](../THIRD_PARTY_NOTICES.md)

Start with installation, then make the home screen your own. These guides describe the current prettTV implementation.

## Set up and use

The [0.7.0 candidate](validation.md#070-candidate) adds [browser recovery, local diagnostics and audio checks](usage.md#home-diagnostics-and-browser-recovery). The download link above follows the published release.

| Guide | What you will find |
| :--- | :--- |
| [Installation](installation.md) | Download the bundle, connect through ADB, choose Home, update or uninstall. |
| [Browser and remote voice](browser-and-voice.md) | Add TV Bro, configure browser filtering and keep remote voice working with prettTV as Home. |
| [Screensaver and PC streaming](aerial-and-moonlight.md) | Set up optional Aerial Views and Moonlight with a Sunshine PC host. |
| [EarthCam idle handoff](earthcam-idle.md) | Configure the optional screensaver handoff and read the recorded TCL camera-playback and Home-exit checks. |
| [Using prettTV](usage.md) | Remote controls, Watchlist, row customization, undo, episode follows and settings. |
| [C Balanced](balanced-home.md) | The split resume feature, corrected 0.6.1 portrait artwork, real TV captures, app row and remote paths. |
| [Blind Pick and Rabbit Hole](original-apps.md) | Original Library experiences for mystery picks and connections between movies and shows. |
| [Content and live sports](content-and-sports.md) | Viewing order, recommendations, release alerts, favorite teams, offline data and RBTV handoff. |
| [Privacy and permissions](privacy.md) | What stays on the TV, what uses the network and which access is optional. |
| [Stock recovery](stock-recovery.md) | Configure the original setup record and use the two-confirmation restore. |
| [RBTV companion](companion-apps.md) | The bundled version, checksum, provenance and review limits. |

## Build and troubleshoot

| Guide | What you will find |
| :--- | :--- |
| [Development](development.md) | Build requirements, commands, signing and CI. |
| [Stability testing](stability-testing.md) | Repeatable fault, navigation, lifecycle and scrolling checks. |
| [Validation history](validation.md) | Results and limitations recorded for each prettTV release. |
| [December code audit](code-audit-2026-12.md) | Split navigation, artwork and backup fixes, test results and the next five upgrades. |
| [November software review](software-review-2026-11.md) | Concrete repairs and prioritized next improvements. |
| [Lightweight UI research](lightweight-ui-research-2026-11.md) | Source-backed lessons from other launchers and media interfaces, with proposed performance experiments for prettTV. |
| [A lighter Home](lightweight-home.md) | Visible-first artwork, windowed shelves, background memory release and the optional Quiet focus effect. |
| [Historical release audit](release-audit-2026-11.md) | Verified release flags, exact-commit CI, signed APK identity and remaining evidence gaps. |
| [Native design evidence](native-design-evidence.md) | Historical design decisions, real TV captures and review scope. |

The [product brief](../PRODUCT.md) and [design reference](../DESIGN.md) record the native TV design. Current license and source attribution live in [third-party notices](../THIRD_PARTY_NOTICES.md).

## Rivi reference archive

These documents preserve the upstream **Rivi v0.15** history. Their installation advice, Home service, device measurements and feature descriptions apply to Rivi at that revision, not to current prettTV.

<details>
<summary><strong>Browse the upstream references</strong></summary>

- [Original README](upstream-rivi-readme.md)
- [Architecture](ARCHITECTURE.md)
- [Home button](HOME_BUTTON.md)
- [Benchmark methodology](METHODOLOGY.md)
- [Measured results](RESULTS.md)
- [Roadmap](ROADMAP.md)
- [Dependency licenses](THIRD_PARTY_LICENSES.md)

</details>
