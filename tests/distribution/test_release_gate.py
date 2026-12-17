"""Offline release-gate regressions. No signing keys, downloads, SDK or actual ADB."""
import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile


ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("verify_release", ROOT / "tools/verify-release.py")
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)


def digest(data):
    return hashlib.sha256(data).hexdigest()


class ReleaseGateTests(unittest.TestCase):
    def setUp(self):
        sandbox = tempfile.TemporaryDirectory(dir=Path(__file__).parent)
        self.addCleanup(sandbox.cleanup)
        self.stage = Path(sandbox.name)
        self.apk = "prettTV-0.7.0.apk"
        self.zip = "prettTV-0.7.0-with-RBTV.zip"
        self.assets = {self.apk: b"fixture launcher", gate.RBTV: b"fixture companion"}
        fake_pin = patch.object(gate, "RBTV_SHA", digest(self.assets[gate.RBTV]))
        fake_pin.start()
        self.addCleanup(fake_pin.stop)
        self.manifest = dict(schemaVersion=1, packageName="dev.zane.pretttv", versionCode=38,
                             versionName="0.7.0", apkAsset=self.apk, apkSha256=digest(self.assets[self.apk]),
                             signingCertificateSha256=gate.SIGNER)
        self.assets[gate.MANIFEST] = json.dumps(self.manifest).encode()
        self.entries = {name: (ROOT / name).read_bytes() for name in gate.REQUIRED}
        self.write_stage()

    def write_stage(self):
        for name, data in self.assets.items():
            (self.stage / name).write_bytes(data)
        with zipfile.ZipFile(self.stage / self.zip, "w") as z:
            for name, data in {**self.assets, **self.entries}.items():
                # ZipInfo normalizes constructor paths on Windows. Preserve even
                # the malformed backslash path so this is the same test on Linux.
                entry = zipfile.ZipInfo(name)
                entry.filename = name
                z.writestr(entry, data)
        self.checksums = self.stage / "SHA256SUMS.txt"
        self.checksums.write_text("".join(
            f"{digest((self.stage / name).read_bytes())}  {name}\n" for name in [*self.assets, self.zip]
        ), encoding="utf-8")

    def verify(self):
        launcher, archive, sums = gate.asset_hashes(self.stage, "0.7.0", 38)
        gate.check_bundle(self.stage / archive, launcher, sums)

    def test_expected_payload(self):
        self.verify()

    def test_github_plan_matches_channel_tag_and_android_build(self):
        for channel, tag in (("stable", "v0.8.0"), ("beta", "v0.8.0-beta.39"),
                             ("experimental", "v0.8.0-experimental.39")):
            plan = gate.publication_plan("0.8.0", 39, channel, tag)
            self.assertEqual(plan["tag"], tag)
            self.assertEqual(plan["prerelease"], channel != "stable")
            self.assertEqual(plan["makeLatest"], channel == "stable")
            base = "https://github.com/draco1738/prettTV/releases/download/" + tag
            self.assertEqual(plan["manifestUrl"], base + "/update-manifest.json")
            self.assertEqual(plan["apkUrl"], base + "/prettTV-0.8.0.apk")
            for wrong in ("v0.8.0-beta.038", "v0.8.0-beta.40", "preview", "../" + tag):
                with self.assertRaisesRegex(ValueError, "tag"):
                    gate.publication_plan("0.8.0", 39, channel, wrong)
        for invalid in [("0.8.0", 39, "preview"), ("0.8.0-beta.39", 39, "beta"),
                        ("0.08.0", 39, "stable"), ("0.8.0", 0, "experimental")]:
            with self.assertRaises(ValueError):
                gate.publication_plan(*invalid)

    def test_staging_hides_unverified_artifacts_and_preserves_existing_outputs(self):
        target = self.stage / "candidate"
        args = (target, self.stage / self.apk, self.stage / gate.RBTV, self.stage, "java")
        with patch.object(gate, "verify", side_effect=ValueError("bad signature")):
            with self.assertRaisesRegex(ValueError, "bad signature"):
                gate.stage_verified(*args)
        self.assertFalse(target.exists())
        with patch.object(gate, "verify", return_value={"verified": True}):
            self.assertTrue(gate.stage_verified(*args)["verified"])
        launcher, archive, sums = gate.asset_hashes(target, *gate.version())
        gate.check_bundle(target / archive, launcher, sums)
        with zipfile.ZipFile(target / archive) as bundle:
            self.assertTrue(bundle.getinfo("restore.sh").external_attr >> 16 & 0o111)
        with self.assertRaisesRegex(ValueError, "new output"):
            gate.stage_verified(*args)

    def test_wrong_build_even_with_valid_checksums(self):
        with self.assertRaisesRegex(ValueError, "Manifest"):
            gate.asset_hashes(self.stage, "0.7.0", 37)
        for field, replacement in [("schemaVersion", True), ("versionCode", 38.0),
                                   ("signingCertificateSha256", "0" * 64), ("apkSha256", "0" * 64),
                                   ("packageName", "dev.zane.pretttv.stability"),
                                   ("apkAsset", "../" + self.apk), ("versionName", "0.7.1")]:
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, "Manifest"):
                self.assets[gate.MANIFEST] = json.dumps({**self.manifest, field: replacement}).encode()
                self.write_stage()
                self.verify()
        self.assets[gate.MANIFEST] = b'{"schemaVersion":1,' + json.dumps(self.manifest).encode()[1:]
        self.write_stage()
        with self.assertRaisesRegex(ValueError, "Duplicate JSON"):
            self.verify()

    def test_missing_duplicate_or_traversal_checksums(self):
        lines = self.checksums.read_text().splitlines()
        for invalid in (lines[:-1], lines + lines[:1], lines + ["a" * 64 + "  ../extra"]):
            with self.subTest(lines=len(invalid)), self.assertRaisesRegex(ValueError, "checksum"):
                self.checksums.write_text("\n".join(invalid))
                self.verify()

    def test_changed_apk_and_unpinned_companion(self):
        (self.stage / self.apk).write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "Checksum"):
            self.verify()
        self.assets[gate.RBTV] = b"counterfeit companion"
        self.write_stage()
        with self.assertRaisesRegex(ValueError, "pinned companion"):
            self.verify()

    def test_rehashed_archive_still_needs_exact_embedded_assets_and_source(self):
        for name in [*self.assets, *gate.REQUIRED]:
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, "mismatch|differs"):
                self.entries[name] = b"changed"
                self.write_stage()
                self.verify()
            self.entries.pop(name)
            if name in gate.REQUIRED:
                self.entries[name] = (ROOT / name).read_bytes()

    def test_missing_restore_and_unsafe_extra_files(self):
        saved = self.entries.pop("restore.sh")
        self.write_stage()
        with self.assertRaisesRegex(ValueError, "missing"):
            self.verify()
        self.entries["restore.sh"] = saved
        for name in ("../payload", "dir\\payload", "INSTALL.SH", "prettTV-0.5.1.apk", "secrets.jks"):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, "Unsafe|Unexpected"):
                self.entries[name] = b"fixture"
                self.write_stage()
                self.verify()
            self.entries.pop(name)

    def test_android_tools_must_confirm_one_pinned_signer_and_release_identity(self):
        verified = ("Verified using v2 scheme (APK Signature Scheme v2): true\n"
                    f"Signer #1 certificate SHA-256 digest: {gate.SIGNER}\n")
        badge = "package: name='dev.zane.pretttv' versionCode='38' versionName='0.7.0'\n"

        def check(signature, badging):
            with patch.object(gate, "run", side_effect=[signature, badging]) as command:
                gate.verify_apk(self.stage / self.apk, "dev.zane.pretttv", "0.7.0", 38,
                                gate.SIGNER, self.stage, "java", {"TMPDIR": str(self.stage)})
                self.assertIn("verify", command.call_args_list[0].args[0])
                self.assertIn("badging", command.call_args_list[1].args[0])

        check(verified, badge)
        for signature in [verified.replace(gate.SIGNER, "f" * 64), verified.replace("true", "false"),
                          verified + verified.replace("#1", "#2"), verified + "CN=Android Debug"]:
            with self.assertRaisesRegex(ValueError, "signer"):
                check(signature, badge)
        for output in [badge.replace("38", "37"), badge.replace("pretttv", "other"),
                       badge.replace("0.7.0", "0.7.1"), badge + "application-debuggable"]:
            with self.assertRaisesRegex(ValueError, "Package"):
                check(verified, output)

    def test_installer_or_recovery_evidence_cannot_silently_disappear(self):
        passed = ("test_real_release_assets_with_current_scripts (fixture) ... ok\n"
                  "Ran 11 tests in 0.25s\n\nOK\n")
        recovery = "Passed 32 isolated restore scenarios and ADB pipeline checks.\n"
        with patch.object(gate, "git_bash", return_value="bash"), patch.object(gate.shutil, "which", return_value="pwsh"):
            for reports in ([passed, passed, recovery], [passed.replace("11", "1")],
                            [passed, passed.replace("OK", "OK (skipped=1)")],
                            [passed.replace("test_real_release_assets_with_current_scripts", "test_different")],
                            [passed, passed, recovery.replace("32", "1")]):
                with self.subTest(reports=reports), patch.object(gate, "run", side_effect=reports):
                    if reports == [passed, passed, recovery]:
                        proof = gate.simulate(self.stage / self.zip, {})
                        self.assertEqual(set(proof), {"bash", "pwsh", "recovery"})
                    else:
                        with self.assertRaisesRegex(ValueError, "Missing"):
                            gate.simulate(self.stage / self.zip, {})


if __name__ == "__main__":
    unittest.main(verbosity=2)
