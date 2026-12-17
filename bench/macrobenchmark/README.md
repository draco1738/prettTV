# Home performance lab

This opt-in [AndroidX Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) project uses the launcher's Kotlin, resources and release optimization rules. Its two APKs use the local debug key. The measured app is non-debuggable and shell-profileable. Its private manifest exposes one explicit activity with no Home filter, network permission, TV listings access, updater, receiver or accessibility service. The self-instrumenting test runner uses AndroidX's local Perfetto processor. Neither APK belongs in a release.

## Scenarios

- **warmReturn** measures ten returns to the existing Balanced Home activity. An opaque activity in the test package covers Home. The test waits for the launcher to stop, sends an explicit MAIN intent with the Home category, and checks the original PID and visible feature focus. AndroidX calls this a HOT startup. The metric is time to initial display, not time until all background work completes.
- **dpadNavigation** measures ten passes through Your apps. Each starts on the first tile, sends nine Right and nine Left presses spaced about 120 ms apart, verifies a horizontal scroll and checks that focus returns to the first tile. Each key requires the lab app in front. No OK, real Home key or streaming app is used.

Both scenarios use full compilation and local icons with discovery and weather disabled. They isolate launcher rendering. They cannot measure remote hardware latency, media handoff or live catalog performance.

## Run locally

Use JDK 17, Android SDK 34 with build-tools 35.0.0 and Platform Tools, Python 3.10+ and an authorized **dedicated physical Android TV** on API 31 or later. Set `JAVA_HOME` and `ANDROID_HOME`, and put `adb` on PATH or pass `--adb`. Use primary user 0 with at least ten launchable TV apps and no accounts, playback, production prettTV installation or other input. Leave the screen awake. Keep refresh rate, power mode, animation scales, font size and installed apps fixed. Allow the device to cool between runs.

From the repository root, the following checks need no TV.

```sh
python -B -m unittest discover -s bench/macrobenchmark -p test_compare.py
sh launcher/gradlew -p bench/macrobenchmark :target:compileReleaseKotlin :runner:compileReleaseKotlin
```

On Windows, replace `sh launcher/gradlew` with `.\launcher\gradlew.bat`. For a real run, replace `LAB_SERIAL` with the exact authorized ADB serial. Run the baseline on the reference code and the candidate on the changed code using **identical benchmark files** and fresh output directories. When switching worktrees, use absolute result paths.

```sh
python -B bench/macrobenchmark/run.py --serial LAB_SERIAL --idle-lab --out bench/macrobenchmark/results/base
python -B bench/macrobenchmark/run.py --serial LAB_SERIAL --idle-lab --out bench/macrobenchmark/results/new --baseline bench/macrobenchmark/results/base
python -B bench/macrobenchmark/compare.py bench/macrobenchmark/results/base bench/macrobenchmark/results/new
```

The driver builds only the isolated project, verifies package IDs, checks the device, installs the two lab APKs, clears **only** `dev.zane.pretttv.perf` and runs both tests. Instrumentation output and the freshly generated AndroidX JSON stay in the selected private directory with run metadata and an APK hash. Add `--traces` to copy Perfetto traces. These can identify processes and activity on the device. Keep all evidence private and outside version control. The device retains lab packages and captures. After testing, remove only the lab packages if desired.

```sh
adb -s LAB_SERIAL uninstall dev.zane.pretttv.perf.test
adb -s LAB_SERIAL uninstall dev.zane.pretttv.perf
```

## Gate

The comparator recomputes [metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics) from raw runs. It uses the median of ten return samples and nearest-rank p95 across all measured navigation frames, with at least twelve frame samples per iteration. The initial allowances are engineering thresholds pending calibration on lab hardware.

| Metric | Allowed increase over baseline |
| --- | --- |
| Time to initial display | Larger of 15% and 20 ms |
| CPU frame duration | Larger of 10% and 2 ms |
| Frame overrun | Larger of 10% of absolute baseline and 2 ms |

Negative overrun means a frame beat its deadline. A move from −8 ms to −5 ms fails the 2 ms allowance. Exit code 0 means valid collection or a passing comparison, 1 means a regression, and 2 means invalid data or an execution failure. Missing scenarios, short runs, nonfinite samples, reported throttling, replayed IDs and different Android builds, device/app sets, harnesses or display settings invalidate the comparison. Confirm reproducibility and inspect the traces before attributing a change to one commit.
