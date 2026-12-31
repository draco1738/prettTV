#!/usr/bin/env bash
# Isolated Android guest for the GitHub-hosted Linux job only.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux && "${SPLIT_RUNNER:-}" == github-hosted ]]
sdk="${ANDROID_HOME:?}"
image="system-images;android-34;default;x86_64"
mkdir -p split-results
"$sdk/cmdline-tools/latest/bin/sdkmanager" "emulator" "$image" >/dev/null
echo no | "$sdk/cmdline-tools/latest/bin/avdmanager" create avd -n split-ci -k "$image"
"$sdk/emulator/emulator" -avd split-ci -port 5554 -no-window -no-audio -no-boot-anim \
  -no-snapshot -gpu swiftshader_indirect -camera-back none -camera-front none >split-results/emulator.log 2>&1 &
guest=$!
trap 'kill "$guest" 2>/dev/null || true' EXIT
device() { "$sdk/platform-tools/adb" -s emulator-5554 "$@"; }
for attempt in {1..90}; do
  kill -0 "$guest"
  if [[ "$(device shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
[[ "$(device shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
[[ "$(device shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
device install -t builds/stability/app-stability.apk
device install -t builds/androidTest/stability/app-stability-androidTest.apk
device shell am instrument -w -e splitOnly true \
  dev.zane.pretttv.stability.test/fi.jommi.rivi.StabilityInstrumentation | tr -d '\r' | tee split-results/checks.log
grep -Fq 'SPLIT PASS: 2 Android tests' split-results/checks.log
grep -qx 'INSTRUMENTATION_CODE: -1' split-results/checks.log
for width in 1280 1920; do
  device exec-out run-as dev.zane.pretttv.stability cat "files/split-$width.png" >"split-results/split-$width.png"
done
java -Djava.awt.headless=true tests/split/SplitVisualCheck.java split-results
