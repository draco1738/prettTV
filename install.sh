#!/usr/bin/env bash
# Build (or reuse) the release APK and install it on the connected Android TV device.
# Includes RBTV+ by default. Select the device with TV=<ip>:5555 if more than one is connected.
#
#   ./install.sh            install the verified bundle, or build + install from source
#   ./install.sh --no-build install the APK already in launcher/app/build/outputs/apk/release/
set -eu
cd "$(dirname "$0")"
NO_BUILD=false
LAUNCHER_ONLY=false
for arg in "$@"; do
  case "$arg" in
    --no-build) NO_BUILD=true ;;
    --launcher-only) LAUNCHER_ONLY=true ;;
    *) printf 'Unknown option: %s\n' "$arg" >&2; exit 2 ;;
  esac
done
# Release ZIPs contain no Gradle project. Never fall back to a source build if
# the manifest or a launcher APK is present but inconsistent.
read_bundle() {
  command -v python3 >/dev/null || { echo "Python 3 is needed to read the release manifest." >&2; return 1; }
  python3 -I -S - <<'PY'
import hashlib, json, re, sys
from pathlib import Path

def require(ok, message):
    if not ok:
        sys.exit(message)

def unique(fields):
    obj = dict(fields)
    require(len(obj) == len(fields), "Duplicate release manifest field.")
    return obj

manifest = Path("update-manifest.json")
entries = list(Path(".").iterdir())
launchers = [p for p in entries if re.fullmatch(r"prettTV-.*\.apk", p.name, re.I | re.S)]
require([p.name for p in entries if p.name.lower() == manifest.name] == [manifest.name]
        and len(launchers) == 1, "Extract one release with its manifest into an empty folder.")
apk = launchers[0]
require(all(p.is_file() and not p.is_symlink() and p.stat().st_size for p in (manifest, apk))
        and manifest.stat().st_size <= 32768, "Invalid release files or links.")
try:
    data = json.loads(manifest.read_text(encoding="utf-8-sig"), object_pairs_hook=unique)
except ValueError:
    sys.exit("Invalid release JSON.")
fields = {"schemaVersion", "packageName", "versionCode", "versionName", "apkAsset",
          "apkSha256", "signingCertificateSha256"}
require(isinstance(data, dict) and set(data) == fields and type(data.get("schemaVersion")) is int
        and data["schemaVersion"] == 1 and data.get("packageName") == "dev.zane.pretttv",
        "Unexpected release schema or app.")
name, code = data.get("versionName"), data.get("versionCode")
require(type(code) is int and code > 0 and isinstance(name, str)
        and re.fullmatch(r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}", name),
        "Invalid release version.")
require(apk.name == data.get("apkAsset") == "prettTV-" + name + ".apk",
        "Launcher APK name or version mismatch.")
# Check the declared certificate. The release build verifies the actual APK signer.
require(str(data.get("signingCertificateSha256")).lower() ==
        "46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded",
        "Unexpected signing certificate in release manifest.")
digest = hashlib.sha256()
with apk.open("rb") as stream:
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(chunk)
require(isinstance(data.get("apkSha256"), str) and data["apkSha256"].lower() == digest.hexdigest(),
        "prettTV checksum mismatch. No APK was installed.")
print(apk.name, code, name)
PY
}

APK=launcher/app/build/outputs/apk/release/app-release.apk
expected_code=
expected_name=
shopt -s nullglob nocaseglob
bundle_files=([u]pdate-manifest.json prettTV-*.apk)
shopt -u nullglob nocaseglob
if [ "${#bundle_files[@]}" -gt 0 ]; then
  bundle=$(read_bundle) || exit 1
  read -r APK expected_code expected_name <<<"$bundle"
  NO_BUILD=true
fi
source adb/common.sh
if [ "$NO_BUILD" = false ]; then
  # The Android Gradle Plugin needs JDK 17. Use JAVA_HOME if set, otherwise look for one.
  if [ -z "${JAVA_HOME:-}" ]; then
    for c in "$(/usr/libexec/java_home -v 17 2>/dev/null)" /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home /usr/lib/jvm/java-17-openjdk-amd64 /usr/lib/jvm/java-17-openjdk; do
      [ -n "$c" ] && [ -x "$c/bin/java" ] && "$c/bin/java" -version 2>&1 | grep -q '"17' && { export JAVA_HOME=$c; break; }
    done
  fi
  say "Building release APK${JAVA_HOME:+ with JDK at $JAVA_HOME}"
  (cd launcher && ./gradlew -q assembleRelease) || die "build failed (JDK 17 and the Android SDK are required)"
fi
[ -f "$APK" ] || die "APK not found: $APK"
say "Device $TV: $(prop ro.product.manufacturer) $(prop ro.product.model), Android $(prop ro.build.version.release) (SDK $(prop ro.build.version.sdk))"
features=$(sh_ pm list features) || die "Cannot read Android features."
grep -Fxq 'feature:android.software.leanback' <<<"$features" || die "Not an Android TV device (no leanback feature)."
COMPANION=""
if [ "$LAUNCHER_ONLY" = false ]; then
  packages=$(sh_ pm list packages com.rblive.app) || die "Cannot check for an existing RBTV+ installation."
  if grep -Fxq 'package:com.rblive.app' <<<"$packages"; then
    note "RBTV+ is already installed; keeping its version and data."
  else
    COMPANION="${RBTV_APK:-RBTV-3.0.320.apk}"
    if [ ! -f "$COMPANION" ]; then
      [ -z "${RBTV_APK:-}" ] || die "RBTV_APK does not exist: $RBTV_APK"
      mkdir -p results/companions
      COMPANION=results/companions/RBTV-3.0.320.apk
      if [ ! -f "$COMPANION" ]; then
        command -v curl >/dev/null || die "Use the complete release bundle, install curl, or set RBTV_APK to its APK."
        curl --fail --location --proto '=https' --proto-redir '=https' --connect-timeout 15 --max-time 180 \
          https://github.com/draco1738/prettTV/releases/download/v0.2.3/RBTV-3.0.320.apk -o "$COMPANION.download" || die "RBTV+ download failed."
        mv -- "$COMPANION.download" "$COMPANION"
      fi
    fi
    expected=5e7f0b4eb571d4c662678cad8cd18254ec8abd55ead230d2f8e7ab684ff8f279
    if command -v sha256sum >/dev/null; then actual=$(sha256sum "$COMPANION" | awk '{print $1}');
    elif command -v shasum >/dev/null; then actual=$(shasum -a 256 "$COMPANION" | awk '{print $1}');
    else die "sha256sum or shasum is required to verify RBTV+."; fi
    [ "$actual" = "$expected" ] || die "RBTV+ checksum mismatch. No APK was installed."
  fi
fi
adb_reported_error() {
  grep -Eiq '^[[:space:]]*(adb:[[:space:]]*)?(error|exception|failure|failed|permission denial|security exception|[a-z0-9_.]+exception)([[:space:]:]|$)' <<<"$1"
}
install_succeeded() {
  grep -Eq '^Success[[:space:]]*$' <<<"$1" && ! adb_reported_error "$1"
}
say "Installing $(du -h "$APK" | cut -f1) APK"
out=$("${A[@]}" install -r "$APK" 2>&1 </dev/null) || die "Install failed: $out"
install_succeeded "$out" || die "Install failed: $out"
dump=$(sh_ dumpsys package "$PKG") || die "Android could not confirm the installation."
installed=$(awk -v pkg="$PKG" '
  $1=="Package" && $2 ~ /^\[/ {in_app=($2=="[" pkg "]" || $2=="[" pkg "]:"); sections+=in_app}
  in_app && $1 ~ /^versionCode=[1-9][0-9]*$/ && !code {code=substr($1,13)}
  in_app && $1 ~ /^versionName=./ && !name {name=substr($1,13)}
  END {if (sections!=1 || !code || !name) exit 1; print code, name}
' <<<"$dump") || die "Android did not confirm the installed prettTV package and version."
if [ -n "$expected_code" ] && [ "$installed" != "$expected_code $expected_name" ]; then
  die "Installed version ($installed) does not match the release manifest."
fi
audit "install" "$PKG $installed" "adb uninstall $PKG"
if [ -n "$COMPANION" ]; then
  say "Installing included RBTV+ 3.0.320"
  out=$("${A[@]}" install -r "$COMPANION" 2>&1 </dev/null) || die "prettTV installed, but RBTV+ installation failed: $out"
  install_succeeded "$out" || die "prettTV installed, but RBTV+ installation failed: $out"
  audit "install" "com.rblive.app 3.0.320" "adb uninstall com.rblive.app"
fi
launch=$(sh_ am start -W -n "$HOME_ACT" 2>&1) || die "prettTV installed, but launch failed: $launch"
if adb_reported_error "$launch" || ! awk '
  $1 == "Status:" {statuses++; if (NF == 2 && $2 == "ok") ok++}
  END {exit !(statuses == 1 && ok == 1)}
' <<<"$launch"; then
  die "prettTV installed, but Android did not confirm launch: $launch"
fi
note "Android confirmed launch of prettTV."
note "Use Settings → Choose default Home app to select prettTV. The installer does not disable other launchers."
note "To remove it again: ./restore.sh"
