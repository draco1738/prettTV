# Staging prettTV update channels

**Stable** is the default. In **Settings → Updates → Channel**, choosing Beta or Experimental requires confirmation. Changing the channel discards the previous update offer and download. Use **Check now** to refresh immediately. Download and installation still require separate actions.

All channels use the same production package, pinned signing certificate and numeric Android version name. Allocate a **new, strictly increasing Android version code across all channels** for every build. Returning to Stable waits for a higher stable code. Never reassign an existing tag to different bytes.

| Channel | Example GitHub tag | GitHub prerelease | Latest |
| --- | --- | --- | --- |
| Stable | `v0.8.0` | Off | Yes |
| Beta | `v0.8.0-beta.39` | On | No |
| Experimental | `v0.8.0-experimental.39` | On | No |

The table shows alternative publication targets for one example build. The final number on preview tags must equal the APK’s version code. Stable reads GitHub’s latest release. Each preview channel selects its highest tagged build number among the 20 most recent releases and ignores other channels. Keep the current preview within that window. A missing channel never falls back to Stable.

## Offline checks

Run from the trusted checkout for the signed build. Replace the example paths and tag with the intended release. Use a fresh output directory for each build.

```powershell
python -I -B tools/verify-release.py E:/Releases/beta-39 `
  --build-tools E:/Android/Sdk/build-tools/35.0.0 `
  --apk E:/Releases/signed/app-release.apk `
  --companion E:/Releases/pinned/RBTV-3.0.320.apk `
  --channel beta --tag v0.8.0-beta.39
```

Omit `--apk` and `--companion` to verify an existing stage. Omit `--tag` to compute the canonical tag. The tool checks the signed APKs, manifest, bundle and isolated installer and recovery scenarios. Its `githubPlan` output describes the intended GitHub settings and URLs. It cannot verify remote flags, sign files, publish a release or confirm behavior on a TV.

For an approved release, use the exact tag and flags from the plan. Attach the unchanged `prettTV-0.8.0.apk` and `update-manifest.json` to that same GitHub release along with the other verified assets. Preview suffixes belong only on the GitHub tag. Confirm the two public download URLs and flags against the plan and retain the verification output outside the release directory.
