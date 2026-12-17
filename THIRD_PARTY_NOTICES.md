# Credits and third-party notices

[← prettTV](README.md) · [Documentation](docs/README.md) · [MIT license](LICENSE)

## Rivi — Jommi

prettTV is derived from **[Rivi](https://github.com/jommi9/rivi)** by Jommi, version **0.15**, commit **e4ca2ea9be442e17aa54b94b96bca4762d9607c1**.

Copyright (c) 2026 Jommi. Used under the MIT License. The complete original copyright and license notice is retained in [LICENSE](LICENSE).

Rivi supplies the native Android project foundation, app discovery and banner caching, favorites/hidden-app/recency model, remote-key handling pattern and upstream tests. prettTV replaces the main home composition and adapts the native focus/remote pattern in PrettTvCard. Rivi's original tile, shadow, side-menu and optional Home-key service sources remain in the inherited tree; the Home-key service is not registered in the prettTV APK. New files and modifications are identified in the commit history; inherited history and source provenance are retained. The original [README](docs/upstream-rivi-readme.md) is preserved without transferring its benchmark claims to prettTV.

## PLUI — Smartago

[Premium TV Launcher UI](https://github.com/smartago/plui-tv-launcher) informed the panel depth and composition study. It is a **design reference**, not a source-code dependency. No decompiled PLUI implementation or PLUI artwork is redistributed in this repository or intended for the prettTV APK. prettTV is independent and is not endorsed by Smartago.

## Google TV / Android TV — Google

Stock Google TV informed the useful content-row hierarchy. The app uses public Android TV APIs for content published by installed apps. Google TV's proprietary launcher implementation and branding are not part of prettTV.

## Kotlin — JetBrains and contributors

Kotlin 2.1.0, retained Kotlin standard-library code and JetBrains annotations 13.0 are under the Apache License 2.0. Source: https://github.com/JetBrains/kotlin/tree/v2.1.0 and https://github.com/JetBrains/java-annotations . The complete Apache license is included in the APK's About menu. Android and Java system libraries are provided by the device; the Android SDK, Gradle, JDK and decompiler are development tools, not bundled TV features.

## TVmaze and show artwork

Optional general show discovery uses [TVmaze's public API](https://www.tvmaze.com/api). TVmaze licenses API data under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); show records retain their TVmaze source URLs. prettTV selects and reformats title/genre information and selects episode stills for landscape artwork; any adapted TVmaze data remains under CC BY-SA 4.0, separate from the MIT application code. Hold OK on a show for its source, or use About → TVmaze. This is general discovery, not access to the user's streaming accounts. Show artwork, streaming-service names and app icons remain the property of their respective rights holders. Installed-app icons come from those apps; catalog imagery is fetched from its source rather than copied out of PLUI. There is no endorsement by these companies.

Blind Pick and Rabbit Hole also use optional TVmaze show genres, cast/director credits, runtimes and original years. prettTV reduces those records to bounded local facts and compares them with other title records; adapted TVmaze data keeps the same CC BY-SA 4.0 terms. Rabbit Hole's **Catalog sources** control links to TVmaze and the matched starting show's source when available.

C Balanced's optional presentation artwork resolver uses TVmaze's show search/lookup and show-image endpoints to select dimension-checked portraits and backgrounds for a bounded visible candidate pool. Matching records retain the returned show source URL separately from provider programs; the existing About/credits link attributes TVmaze. Those selected/adapted metadata records remain CC BY-SA 4.0. Images retain their respective rights holders' rights; no screenshot-specific show IDs or artwork are bundled as presets.

## Cinemeta / Stremio and Metahub

Optional Trending and New releases use Stremio's public [Cinemeta catalog](https://v3-cinemeta.strem.io/manifest.json), with artwork URLs supplied by the catalog (including Metahub). prettTV reformats those records and links titles to the installed Stremio app. Cinemeta's Popular order supplies Trending; it is not an independently measured trend score. New releases uses supplied release dates within the past 120 days. These requests disclose the device's IP and requested catalog/artwork identifiers to those services. No account tokens or viewing history are sent by prettTV. No Stremio code is bundled; third-party catalog content and artwork retain their respective rights. This project does not use WatchHub's restricted availability API. The purple S badge identifies Stremio destinations.

The original Library experiences use Cinemeta's public movie/series metadata for optional cast, director, genre, runtime and year facts. The [Stremio metadata specification](https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/api/responses/meta.md) documents these fields. Requested title identifiers are visible to the provider; prettTV does not send account credentials or a complete viewing-history list.

Installed Netflix, Prime Video and YouTube banners are transformed locally into dark tiles, keeping recognizable logo accents. Their trademarks and original art remain owned by their respective rights holders; transformed banners are not bundled in the repository or APK.

## Real TV previews

The A/B/C PNGs in `docs/screenshots` are unedited screenshots captured directly from the owner's TCL TV and published at the owner's explicit request. Content, network and app artwork remains owned by the relevant rights holders. These captures show the native implementation, not generated design renders. Original design comps are retained locally as review references.

## Test and build dependencies

The inherited JVM tests use JUnit 4.13.2 (Eclipse Public License 1.0). The Gradle wrapper is distributed under Apache 2.0. These are development dependencies. The production UI uses Android Views and adds no third-party UI framework.

The JVM regression tests use JSON-java 20240303 (public domain, https://github.com/stleary/JSON-java) through Gradle's `testImplementation` to exercise real JSON parsing where Android's SDK jar contains stubs. The isolated `tests/artwork/run_checks.py` harness also uses a SHA-256-pinned copy outside the repository. This is a test-only dependency and is not shipped in the APK; Android supplies `org.json` in production.


## ESPN sports schedules

Live and upcoming fixtures use ESPN's public scoreboard endpoints, including https://site.api.espn.com/apis/site/v2/sports/football/nfl/scoreboard . Network logos come from URLs supplied by ESPN. These are runtime data/artwork requests; no ESPN implementation is bundled. The endpoint is not a contracted API and may change. Schedules, scores, team/network names and logos remain the property of their respective owners. There is no endorsement. Responses are cached briefly; stale entries are labeled and expire after 15 minutes. No stream URLs, account data, or playback entitlement is supplied by this integration.

## Weather — NOAA / National Weather Service

Optional header weather uses the [National Weather Service API](https://www.weather.gov/documentation/services-web-api) for nearby station observations. prettTV selects an available observation, converts and rounds its temperature for display, and retains the observation time. These are runtime data requests; no NWS software or logos are bundled. NWS information is generally public domain unless otherwise identified; its [data-use statement](https://www.weather.gov/disclaimer) describes reuse and third-party exceptions. prettTV is independent of NOAA/NWS and does not present its display as an official government product.

## ZIP lookup — Zippopotam.us and GeoNames

Contains information from [Zippopotam.us](https://api.zippopotam.us/), made available under the [Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/). Rights in individual database contents are licensed under the [Database Contents License (DbCL) 1.0](https://opendatacommons.org/licenses/dbcl/1-0/). © Zippopotam.us Project 2013.

Zippopotam.us credits [GeoNames](https://www.geonames.org/) as the source of its adapted postal data. The [GeoNames postal-code readme](https://www.geonames.org/export/zip/readme.txt) identifies [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) for that dataset. prettTV selects the requested US ZIP result and reformats its place/state label and approximate coordinates for weather lookup. It does not bundle the postal database or Zippopotam.us server code. The application code's MIT license does not replace these data licences. Provider and licence links are available through Weather settings and About/credits.

## Dashboard Icons artwork

Selected unmodified PNGs from [Homarr Labs Dashboard Icons](https://github.com/homarr-labs/dashboard-icons), pinned at commit `6d31345986eba2067a63eb41c1a5a87d4e8e850a`, are bundled for offline app tiles. Copyright (c) 2024 Bjorn Lammers, Meier Lukas, Thomas Camlong and Homarr Labs; Apache License 2.0. The full supplied license and per-file URLs/SHA-256 hashes are in `launcher/app/src/main/assets/app-icons/`. Brand marks retain their owners' trademark rights; no endorsement is implied. prettTV draws these assets on a dark background at runtime without modifying the source PNGs. Runtime adaptations tint the monochrome Paramount mark white and lift Pluto's black wordmark to white while retaining its colored rings and transparency. Disney+ uses an Android VectorDrawable adapted from the same pinned disney-plus.svg: original foreground path geometry is retained, the square background is omitted, and the arc gradient becomes a cyan accent. Source and derivative hashes and the modification notice are included in sources.json. HBO uses the unmodified hbo-light.png. DarkAppGlyphs supplies original line pictograms and plain app-name labels for utility and secondary apps, including TV Bro and RBTV+. These are independently drawn navigation marks, not copied brand logos. Other unmapped apps use their installed icon; adaptive icons use their foreground layer on black.

## RBTV+

RBTV+ is a separate third-party application, not part of prettTV's MIT source or APK. Its installer is included in the default two-app installation bundle and attached to the release as requested. See docs/companion-apps.md for source, version, signature and SHA-256. No RBTV source code is copied into prettTV. Installed version 3.0.320 has no verified external game/channel interface; prettTV’s independently written, optional accessibility helper can navigate the visible RBTV catalog for a matching pair of teams and kickoff time; it leaves server choice to the user. No RBTV implementation or decompiled source is included.

## EarthCamTV — EarthCam, Inc.

The optional [EarthCam idle handoff](docs/earthcam-idle.md) is independently written prettTV code that opens the separately installed official [EarthCamTV 3](https://www.earthcam.com/apps/) app. EarthCam retains its software, camera-content and trademark rights. Its APK, implementation, account data and stream URLs are not distributed in prettTV. The handoff does not purchase or bypass EarthCam subscriptions, alter its settings or imply endorsement.

## Oswald

Programme Guide titles use Oswald by the Oswald Project Authors, distributed under the SIL Open Font License 1.1. The bundled license is in launcher/app/src/main/assets/oswald-license.txt. Source: https://github.com/googlefonts/OswaldFont

## After Hours artwork

The local artwork sheet in `launcher/app/src/main/res/drawable-nodpi/desk_scenes.webp` was created for the prettTV design study with OpenAI image generation. The stadium and racing scenes identify Live sports and Moonlight. The city scene appears before a viewing source is available. These illustrations do not identify a real team, game or playback session. Show artwork comes from the existing provider and artwork pipeline.

## Barlow

Navigation, labels and controls use Barlow by the Barlow Project Authors under the SIL Open Font License 1.1. The license is included in launcher/app/src/main/assets/barlow-license.txt. Source: https://github.com/jpt/barlow
