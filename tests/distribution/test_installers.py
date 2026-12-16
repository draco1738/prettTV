"""Exercise the real installers in a throwaway directory. Never connect to a TV."""
import hashlib
import json
import os
from pathlib import Path
import shlex
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile


ROOT = Path(__file__).resolve().parents[2]
SHELL = os.environ.get("PRETTTV_TEST_SHELL", "powershell" if os.name == "nt" else "bash")
SIGNER = "46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded"
COMPANION = "RBTV-3.0.320.apk"
COMPANION_SHA = "5e7f0b4eb571d4c662678cad8cd18254ec8abd55ead230d2f8e7ab684ff8f279"

# Both shims log the same commands and expose the same fixture responses.
BASH_ADB = r"""#!/bin/bash
set -eu
[ "$1 $2" = '-s SIMULATED' ] || exit 91
shift 2
printf '%s\n' "$*" >> commands.log
case "$*" in
  "shell getprop "*) echo Mock ;;
  "shell pm list features") echo feature:android.software.leanback ;;
  "shell pm list packages com.rblive.app") echo "$RBTV_LIST" ;;
  "install -r "*) printf '%s\n' "$INSTALL_RESULT"; exit "$INSTALL_EXIT" ;;
  "shell dumpsys package dev.zane.pretttv") cat package.txt ;;
  "shell am start -W -n dev.zane.pretttv/fi.jommi.rivi.MainActivity") echo "$START_RESULT" ;;
  *) echo "Unexpected command: $*" >&2; exit 92 ;;
esac
"""
PS_ADB = r"""
if (($args[0..3] -join ' ') -ne '-P 5037 -s SIMULATED') { throw 'Unexpected target' }
$cmd = $args[4..($args.Count - 1)] -join ' '
Add-Content -LiteralPath commands.log -Value $cmd -Encoding ASCII
switch -Wildcard ($cmd) {
    'shell pm list features' { 'feature:android.software.leanback' }
    'shell pm list packages com.rblive.app' { $env:RBTV_LIST }
    'install -r *' { $env:INSTALL_RESULT; exit ([int]$env:INSTALL_EXIT) }
    'shell dumpsys package dev.zane.pretttv' { Get-Content -LiteralPath package.txt }
    'shell am start -W -n dev.zane.pretttv/fi.jommi.rivi.MainActivity' { $env:START_RESULT }
    default { throw "Unexpected command $cmd" }
}
exit 0
"""


class DistributionTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="prettTV bundle ")
        self.addCleanup(tmp.cleanup)
        self.base = Path(tmp.name)
        (self.base / "adb").mkdir()
        for filename in ("install.sh", "install.ps1", "adb/common.sh"):
            shutil.copyfile(ROOT / filename, self.base / filename)
        self.mock = self.base / "mock"
        self.mock.mkdir()
        for file, body in {
            "adb": BASH_ADB,
            "curl": "#!/bin/bash\nexit 99\n",
            "python3": "#!/bin/bash\nexec " + shlex.quote(Path(sys.executable).as_posix()) + ' "$@"\n',
            "mock.ps1": PS_ADB,
        }.items():
            target = self.mock / file
            target.write_bytes(body.encode())
            target.chmod(0o755)
        self.log = self.base / "commands.log"
        self.manifest = self.base / "update-manifest.json"
        self.apk = self.base / "prettTV-0.6.2.apk"
        self.apk.write_bytes(b"versioned launcher fixture")
        self.meta = dict(schemaVersion=1, packageName="dev.zane.pretttv", versionCode=31,
                         versionName="0.6.2", apkAsset=self.apk.name,
                         apkSha256=hashlib.sha256(self.apk.read_bytes()).hexdigest(),
                         signingCertificateSha256=SIGNER)
        self.manifest.write_text(json.dumps(self.meta), encoding="utf-8")
        # A missing companion must never cause network requests in these tests.
        (self.base / COMPANION).write_bytes(b"invalid companion")
        self.package = self.base / "package.txt"
        self.report("dev.zane.pretttv", 31, "0.6.2")

    def report(self, package, code, version):
        self.package.write_text(
            f"Packages:\n  Package [{package}] (feed):\n    versionCode={code} minSdk=26\n"
            f"    versionName={version}\n", encoding="utf-8")

    def invoke(self, *, success=True, only=False, no_build=False, **overrides):
        self.log.write_text("", encoding="ascii")
        env = dict(os.environ, TV="SIMULATED", RBTV_APK="", RBTV_LIST="package:com.rblive.app",
                   INSTALL_RESULT="Success", INSTALL_EXIT="0", START_RESULT="Status: ok")
        env.update(overrides)
        if SHELL == "bash":
            command = os.environ.get("PRETTTV_TEST_BASH", "bash")
            cmd = [command, "--noprofile", "--norc", "-c",
                   'export PATH="$PWD/mock:/usr/bin:/bin"; '
                   'test "$(command -v adb)" = "$PWD/mock/adb" || exit 95; '
                   'exec bash ./install.sh "$@"', "fixture"]
            if only:
                cmd.append("--launcher-only")
            if no_build:
                cmd.append("--no-build")
        else:
            # Let each PowerShell version find its own stock modules. A Python
            # child of pwsh otherwise passes PowerShell 7 paths to Windows 5.1.
            env.pop("PSMODULEPATH", None)
            env.pop("PSModulePath", None)
            cmd = [SHELL, "-NonInteractive", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                   str(self.base / "install.ps1"), "-Tv", "SIMULATED", "-Adb", str(self.mock / "mock.ps1")]
            if only:
                cmd.append("-LauncherOnly")
            if no_build:
                cmd.append("-NoBuild")
        run = subprocess.run(cmd, cwd=self.base, env=env, capture_output=True, timeout=35)
        log = self.log.read_text(encoding="ascii").splitlines()
        self.assertEqual(run.returncode == 0, success, (log, run.stdout[-550:], run.stderr[-550:]))
        if success:
            self.assertIn("shell dumpsys package dev.zane.pretttv", log)
            self.assertTrue(log[-1].startswith("shell am start -W "))
        return log

    def rejected(self):
        self.assertEqual([], self.invoke(success=False))

    def test_bundle_without_gradle_and_preserved_companion(self):
        log = self.invoke()
        self.assertIn("shell pm list packages com.rblive.app", log)
        installs = [x for x in log if x.startswith("install ")]
        self.assertEqual(len(installs), 1)
        self.assertTrue(installs[0].endswith(self.apk.name))

    def test_no_build_and_launcher_only(self):
        self.assertFalse(any("com.rblive.app" in x for x in self.invoke(only=True, no_build=True)))

    def test_source_build_path_still_works(self):
        self.manifest.unlink()
        file = self.base / "launcher/app/build/outputs/apk/release/app-release.apk"
        file.parent.mkdir(parents=True)
        self.apk.rename(file)
        self.assertTrue(any(x.endswith("app-release.apk") for x in self.invoke(no_build=True)))

    def test_ambiguous_or_partial_bundle_cannot_fall_back_to_build(self):
        extra = self.base / "prettTV-0.5.1.apk"
        extra.write_bytes(b"stale")
        self.rejected()
        extra.unlink()
        self.manifest.unlink()
        self.rejected()
        self.manifest.write_text(json.dumps(self.meta), encoding="utf-8")
        self.apk.unlink()
        self.rejected()

    def test_manifest_rejections(self):
        for key, value in (("packageName", "dev.zane.pretttv.stability"), ("versionCode", True),
                           ("versionName", "0.6.3"), ("apkAsset", "../" + self.apk.name),
                           ("signingCertificateSha256", "0" * 64), ("schemaVersion", 2)):
            with self.subTest(field=key):
                self.manifest.write_text(json.dumps({**self.meta, key: value}), encoding="utf-8")
                self.rejected()
        for raw in ("{", '[{}]', '{"schemaVersion":2,' + json.dumps(self.meta)[1:],
                    json.dumps(self.meta).replace("apkAsset", "APKASSET")):
            with self.subTest(prefix=raw[:35]):
                self.manifest.write_text(raw, encoding="utf-8")
                self.rejected()

    def test_checksum_mismatch(self):
        self.apk.write_bytes(b"different bytes")
        self.rejected()

    def test_symlink_rejected(self):
        target = self.apk.rename(self.base / "outside.apk")
        try:
            self.apk.symlink_to(target)
        except OSError as exc:
            if getattr(exc, "winerror", None) == 1314:
                self.skipTest("Windows does not permit this user to create symlinks")
            raise
        self.rejected()

    def test_similar_package_does_not_skip_companion_hash(self):
        log = self.invoke(success=False, RBTV_LIST="package:com.rblive.app.example")
        self.assertIn("shell pm list packages com.rblive.app", log)
        self.assertFalse(any(x.startswith("install ") for x in log))

    def test_installed_package_or_version_mismatch_stops_before_launch(self):
        for args in [("dev.zane.pretttv.copy", 31, "0.6.2"), ("dev.zane.pretttv", 32, "0.6.2"),
                     ("dev.zane.pretttv", 31, "0.6.21")]:
            with self.subTest(reported=args):
                self.report(*args)
                log = self.invoke(success=False)
                self.assertEqual(log[-1], "shell dumpsys package dev.zane.pretttv")

    def test_failed_install_and_failed_launch(self):
        for args in [dict(INSTALL_EXIT="1"), dict(INSTALL_RESULT="NotSuccess"),
                     dict(INSTALL_RESULT="Success\nFailure [incompatible]")]:
            with self.subTest(result=args):
                self.assertTrue(self.invoke(success=False, **args)[-1].startswith("install "))
        for reply in ("Error: activity unavailable", "Status: ok\n  Permission Denial: activity",
                      "Status: ok\nStatus: timeout", "Status: ok\nError: activity unavailable"):
            with self.subTest(launch=reply):
                log = self.invoke(success=False, START_RESULT=reply)
                self.assertTrue(log[-1].startswith("shell am start "))

    @unittest.skipUnless(os.environ.get("PRETTTV_TEST_BUNDLE"), "No local release ZIP supplied")
    def test_real_release_assets_with_current_scripts(self):
        # Use the APKs as inert data. Never extract or execute any ZIP-supplied script.
        with zipfile.ZipFile(os.environ["PRETTTV_TEST_BUNDLE"]) as bundle:
            self.manifest.write_bytes(bundle.read("update-manifest.json"))
            meta = json.loads(self.manifest.read_bytes())
            name = meta["apkAsset"]
            self.assertRegex(name, r"^prettTV-[0-9]+\.[0-9]+\.[0-9]+\.apk$")
            self.apk.unlink()
            (self.base / name).write_bytes(bundle.read(name))
            companion = bundle.read(COMPANION)
            self.assertEqual(hashlib.sha256(companion).hexdigest(), COMPANION_SHA)
            (self.base / COMPANION).write_bytes(companion)
        self.report(meta["packageName"], meta["versionCode"], meta["versionName"])
        log = self.invoke(RBTV_LIST="")
        a, b = [x for x in log if x.startswith("install ")]
        self.assertTrue(a.endswith(name))
        self.assertTrue(b.endswith(COMPANION))


if __name__ == "__main__":
    unittest.main(verbosity=2)
