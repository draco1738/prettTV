"""Build and benchmark a single dedicated, idle Android TV. Never use connectedCheck."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import uuid

from compare import CLASS, RUNNER, compare, read_run, require

HERE = Path(__file__).resolve().parent
TARGET = "dev.zane.pretttv.perf"


def command(*args, timeout=120, capture=True):
    result = subprocess.run(args, cwd=HERE, stdin=subprocess.DEVNULL, timeout=timeout,
                            stdout=subprocess.PIPE if capture else None, stderr=subprocess.STDOUT,
                            text=True, encoding="utf-8", errors="replace")
    require(result.returncode == 0, f"{Path(args[0]).name} exited {result.returncode}")
    return result.stdout.strip() if capture else ""


def sha(data):
    return hashlib.sha256(data).hexdigest()


def harness_hash():
    files = [HERE / name for name in ("build.gradle.kts", "gradle.properties",
                                       "settings.gradle.kts", "run.py")]
    for module in ("runner", "target"):
        files.append(HERE / module / "build.gradle.kts")
        files.extend(p for p in (HERE / module / "src").rglob("*") if p.is_file())
    return sha(b"".join(p.relative_to(HERE).as_posix().encode() + b"\0" +
                        p.read_bytes().replace(b"\r\n", b"\n") for p in sorted(files)))


def apk(module, expected):
    folder = HERE / module / "build/outputs/apk/release"
    metadata = json.loads((folder / "output-metadata.json").read_text(encoding="utf-8"))
    require(metadata["applicationId"] == expected and len(metadata["elements"]) == 1,
            "unexpected APK variant")
    path = (folder / metadata["elements"][0]["outputFile"]).resolve()
    require(path.parent == folder and path.suffix == ".apk", "unexpected APK path")
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    require(sdk, "set ANDROID_HOME to the SDK containing build-tools 35.0.0")
    aapt = Path(sdk) / "build-tools/35.0.0" / ("aapt2.exe" if os.name == "nt" else "aapt2")
    badging = command(aapt, "dump", "badging", path)
    require(f"package: name='{expected}'" in badging, "unexpected package inside APK")
    if module == "target":
        require("application-debuggable" not in badging, "debuggable target")
    return path


def idle(shell):
    require("mWakefulness=Awake" in shell("dumpsys", "power"), "lab display must be awake")
    media = shell("dumpsys", "media_session")
    require("session" in media.lower() and "Permission Denial" not in media
            and not re.search(r"\bstate\s*=\s*(?:[3-689]|1[01]|PLAYING|BUFFERING|CONNECTING)\b",
                              media, re.I), "playback active or media status unavailable")


def main(args):
    require(args.idle_lab and args.serial.strip(), "explicit idle lab and serial required")
    out = args.out.resolve()
    require(not out.exists(), "use a new results directory")
    if args.baseline:
        read_run(args.baseline)
    wrapper = HERE.parents[1] / "launcher" / ("gradlew.bat" if os.name == "nt" else "gradlew")
    command(*([wrapper] if os.name == "nt" else ["sh", wrapper]), "--no-daemon", "-p", HERE,
            ":target:assembleRelease", ":runner:assembleRelease", timeout=1200, capture=False)
    target, runner = apk("target", TARGET), apk("runner", RUNNER)

    def adb(*parts, timeout=120):
        return command(args.adb, "-s", args.serial, *parts, timeout=timeout)

    def shell(*parts):
        return adb("shell", *parts)

    require(adb("get-state") == "device", "ADB device unavailable")
    require(int(shell("getprop", "ro.build.version.sdk")) >= 31, "need API 31+")
    require(shell("getprop", "ro.kernel.qemu") != "1" and
            "feature:android.software.leanback" in shell("pm", "list", "features"),
            "need a physical Android TV")
    require(shell("am", "get-current-user") == "0", "requires the primary lab user")
    installed = shell("pm", "list", "packages", "--show-versioncode")
    require("package:android " in installed and
            not re.search(r"(?m)^package:dev\.zane\.pretttv(?:\s|$)", installed),
            "use a dedicated lab TV without production prettTV")
    idle(shell)
    out.mkdir(parents=True)
    run = uuid.uuid4().hex
    remote = f"/sdcard/Android/media/{RUNNER}/{run}"
    for package, path in ((TARGET, target), (RUNNER, runner)):
        require("Success" in adb("install", "--user", "0", "-r", path), "lab install failed")
        require(shell("pm", "path", package).startswith("package:"), "lab package not present")
    require(shell("pm", "clear", "--user", "0", TARGET) == "Success", "fixture reset failed")
    idle(shell)
    output = adb("shell", "am", "instrument", "-w", "-r", "-e", "class", CLASS,
                 "-e", "additionalTestOutputDir", remote,
                 f"{RUNNER}/androidx.test.runner.AndroidJUnitRunner", timeout=1800)
    (out / "instrumentation.txt").write_text(output, encoding="utf-8")
    require("OK (2 tests)" in output and "INSTRUMENTATION_CODE: -1" in output
            and "FAILURES!!!" not in output, "instrumentation failed, see private results")
    adb("pull", f"{remote}/{RUNNER}-benchmarkData.json", out / "benchmark.json")
    if args.traces:
        adb("pull", remote, out / "artifacts", timeout=600)
    packages = sorted(p for p in installed.splitlines() if not p.startswith(f"package:{TARGET}"))
    display = [shell("wm", "size"), shell("wm", "density")]
    display += [shell("settings", "get", "global", setting) for setting in
                ("window_animation_scale", "transition_animation_scale", "animator_duration_scale")]
    display += [shell("settings", "get", "system", "font_scale")]
    metadata = {"run": run, "device": sha((args.serial + "\n" + "\n".join(packages)).encode()),
                "display": sha("\n".join(display).encode()), "harness": harness_hash(),
                "apk": sha(target.read_bytes())}
    (out / "run.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    _, _, summary = read_run(out)
    if args.baseline:
        return compare(args.baseline, out)
    print("Baseline collected (ms)", summary)
    return 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--idle-lab", action="store_true", required=True,
                        help="Confirm this is an idle dedicated lab TV with no personal accounts.")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--baseline", type=Path)
    parser.add_argument("--traces", action="store_true", help="Also copy private Perfetto traces.")
    try:
        sys.exit(main(parser.parse_args()))
    except (OSError, ValueError, KeyError, TypeError, OverflowError, subprocess.TimeoutExpired) as error:
        print("Benchmark stopped:", "command timed out" if isinstance(error, subprocess.TimeoutExpired)
              else str(error), file=sys.stderr)
        sys.exit(2)
