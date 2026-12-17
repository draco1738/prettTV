"""Verify a staged prettTV release offline with Android build tools and isolated fake ADB.

Run from a trusted source checkout, never from an extracted release. The ZIP is data
only. No APK is installed, no signing key is needed and nothing is published.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import zipfile


ROOT = Path(__file__).resolve().parents[1]
SIGNER = "46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded"
RBTV = "RBTV-3.0.320.apk"
RBTV_SHA = "5e7f0b4eb571d4c662678cad8cd18254ec8abd55ead230d2f8e7ab684ff8f279"
RBTV_SIGNER = "9dc7d4202e31b81fcef60937d02cfeac67e260559c299b47d82cc0c521f9117e"
MANIFEST = "update-manifest.json"
CHANNELS = ("stable", "beta", "experimental")
REQUIRED = {"install.sh", "install.ps1", "restore.sh", "adb/common.sh", "LICENSE",
            "THIRD_PARTY_NOTICES.md"}


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def sha256(stream):
    digest = hashlib.sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(chunk)
    return digest.hexdigest()


def file_hash(path):
    with path.open("rb") as stream:
        return sha256(stream)


def version():
    gradle = (ROOT / "launcher/app/build.gradle.kts").read_text(encoding="utf-8")
    names = re.findall(r'(?m)^\s*versionName\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)"\s*$', gradle)
    codes = re.findall(r"(?m)^\s*versionCode\s*=\s*([1-9][0-9]*)\s*$", gradle)
    require(len(names) == len(codes) == 1, "Expected one release version and code in app/build.gradle.kts")
    return names[0], int(codes[0])


def publication_plan(name, code, channel, tag=None):
    """Describe the exact GitHub target, never publish or mutate a remote release."""
    require(channel in CHANNELS, "Unknown release channel")
    number = r"(?:0|[1-9][0-9]{0,8})"
    require(re.fullmatch(rf"{number}\.{number}\.{number}", name) and 0 < code <= 2_147_483_647,
            "Version or build number is outside the updater's supported range")
    preview = channel != "stable"
    expected = f"v{name}-{channel}.{code}" if preview else f"v{name}"
    require(tag is None or tag == expected, f"Expected {channel} tag {expected}")
    base = f"https://github.com/draco1738/prettTV/releases/download/{expected}"
    return dict(channel=channel, tag=expected, prerelease=preview, makeLatest=not preview,
                manifestUrl=f"{base}/{MANIFEST}", apkUrl=f"{base}/prettTV-{name}.apk")


def unique(pairs):
    result = dict(pairs)
    require(len(result) == len(pairs), "Duplicate JSON key in update manifest")
    return result


def asset_hashes(stage, name, code):
    launcher = f"prettTV-{name}.apk"
    archive = f"prettTV-{name}-with-RBTV.zip"
    files = {launcher, archive, MANIFEST, RBTV}
    if (stage / "companion-apps.md").exists():
        files.add("companion-apps.md")
    entries = {p.name: p for p in stage.iterdir()}
    for key in files | {"SHA256SUMS.txt"}:
        p = entries.get(key)
        require(p and p.is_file() and not p.is_symlink() and p.stat().st_size, f"Missing or unsafe asset: {key}")
    require({k for k in entries if k.lower().endswith((".zip", ".apk"))} == {launcher, archive, RBTV},
            "Unexpected APK or ZIP in staging directory")
    require((stage / MANIFEST).stat().st_size <= 32768 and (stage / "SHA256SUMS.txt").stat().st_size <= 32768,
            "Oversized release metadata")
    sums = {}
    for line in (stage / "SHA256SUMS.txt").read_text(encoding="utf-8-sig").splitlines():
        match = re.fullmatch(r"([a-fA-F0-9]{64}) [ *]([a-zA-Z0-9._-]+)", line)
        require(match and match[2] in files and match[2] not in sums, "Unexpected, malformed or duplicate checksum")
        sums[match[2]] = match[1].lower()
    require(set(sums) == files, "Missing release checksum")
    require(sums[RBTV] == RBTV_SHA, "RBTV+ is not the pinned companion")
    for key, expected in sums.items():
        require(file_hash(stage / key) == expected, f"Checksum mismatch: {key}")
    meta = json.loads((stage / MANIFEST).read_text(encoding="utf-8-sig"), object_pairs_hook=unique)
    expected = dict(schemaVersion=1, packageName="dev.zane.pretttv", versionCode=code, versionName=name,
                    apkAsset=launcher, apkSha256=sums[launcher], signingCertificateSha256=SIGNER)
    require(meta == expected and type(meta["schemaVersion"]) is int and type(meta["versionCode"]) is int,
            "Manifest must match checkout version, launcher digest and official signer")
    return launcher, archive, sums


def check_bundle(path, launcher, sums):
    embedded = {launcher, MANIFEST, RBTV}
    with zipfile.ZipFile(path) as z:
        names = set()
        total = 0
        for entry in z.infolist():
            name = entry.filename.rstrip("/")
            parts = name.split("/")
            require(entry.orig_filename == entry.filename and name and "\\" not in name and ":" not in name
                    and all(part and part == part.rstrip(" .") for part in parts)
                    and name.casefold() not in names and not stat.S_ISLNK(entry.external_attr >> 16),
                    f"Unsafe or duplicate ZIP path: {name!r}")
            names.add(name.casefold())
            total += entry.file_size
            require(total <= 512 * 1024 * 1024, "Bundle exceeds 512 MiB uncompressed")
            if entry.is_dir():
                continue
            if name in embedded:
                with z.open(entry) as stream:
                    require(sha256(stream) == sums[name], f"Bundle payload mismatch: {name}")
            elif name in REQUIRED or name.lower().endswith((".ps1", ".sh", ".py", ".mjs")):
                source = ROOT / name
                require(source.is_file() and ROOT in source.resolve().parents and entry.file_size <= 4 * 1024 * 1024,
                        f"Unknown or oversized bundled script: {name}")
                data = z.read(entry)
                require(not name.endswith(".sh") or b"\r" not in data, f"Require LF line endings: {name}")
                require(data.replace(b"\r\n", b"\n") == source.read_bytes().replace(b"\r\n", b"\n"),
                        f"Bundle differs from checkout: {name}")
            else:
                require(name in {"README.md", "docs/installation.md", "companion-apps.md", "SHA256SUMS.txt"},
                        f"Unexpected bundled file: {name}")
        missing = (REQUIRED | embedded) - {i.filename for i in z.infolist() if not i.is_dir()}
        require(not missing, f"Required ZIP entries missing: {sorted(missing)}")
        require(z.testzip() is None, "Corrupt ZIP member")


def run(args, env, cwd=ROOT, timeout=90):
    result = subprocess.run(args, cwd=cwd, env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, encoding="utf-8", errors="replace", timeout=timeout)
    require(result.returncode == 0, f"{Path(args[0]).name} failed ({result.returncode})\n{result.stdout[-2000:]}")
    return result.stdout


def verify_apk(path, package, name, code, signer, tools, java, env):
    # The pinned digest in the manifest alone cannot authenticate an APK.
    result = run([java, "-Djava.io.tmpdir=" + env["TMPDIR"], "-jar", tools / "lib/apksigner.jar",
                  "verify", "--verbose", "--print-certs", path], env)
    certs = re.findall(r"(?m)^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", result)
    require([s.lower() for s in certs] == [signer] and "CN=Android Debug" not in result
            and re.search(r"(?m)^Verified using v2 scheme .*: true$", result),
            f"Expected one pinned APK v2 signer for {path.name}")
    aapt = tools / ("aapt2.exe" if os.name == "nt" else "aapt2")
    badging = run([aapt, "dump", "badging", path], env)
    identity = re.findall(r"(?m)^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    require(identity == [(package, str(code), name)] and "application-debuggable" not in badging,
            f"Package, version or debuggable flag mismatch for {path.name}")


def git_bash():
    if os.environ.get("PRETTTV_TEST_BASH"):
        return os.environ["PRETTTV_TEST_BASH"]
    if os.name == "nt":
        git = shutil.which("git")
        shell = Path(git).parents[1] / "bin/bash.exe" if git else None
        require(shell and shell.exists(), "Set PRETTTV_TEST_BASH to Git for Windows bash.exe")
        return str(shell)
    return "bash"


def simulate(bundle, env):
    # The fixtures inject fake ADB and fake downloads. They read only verified APK
    # and manifest bytes from the ZIP. All executable content comes from source.
    bash = git_bash()
    ps = shutil.which("pwsh") or shutil.which("powershell")
    require(ps, "PowerShell is required to validate the Windows installer")
    proofs = {}
    for shell in ("bash", ps):
        settings = dict(env, PRETTTV_TEST_BUNDLE=str(bundle), PRETTTV_TEST_BASH=bash, PRETTTV_TEST_SHELL=shell)
        result = run([sys.executable, "-I", "-B", "tests/distribution/test_installers.py"], settings, timeout=300)
        summary = re.search(r"(?m)^Ran (\d+) tests in [^\n]+\n\nOK(?: \(skipped=(\d+)\))?$", result)
        require(summary and int(summary[1]) >= 11
                and (not summary[2] or (summary[2] == "1" and os.name == "nt"
                    and re.search(r"(?m)^test_symlink_rejected .* \.\.\. skipped 'Windows does not permit", result)))
                and re.search(r"(?m)^test_real_release_assets_with_current_scripts .* \.\.\. ok$", result),
                f"Missing successful real bundle simulation for {shell}\n{result[-500:]}")
        proofs[Path(shell).name] = summary[0].replace("\n\n", " ")
    result = run([bash, "--noprofile", "--norc", "-c",
                  "export PATH=/usr/bin:/bin; exec bash tests/restore/run.sh"], env, timeout=240)
    passed = re.search(r"(?m)^Passed (\d+) isolated restore scenarios and ADB pipeline checks\.$", result)
    require(passed and int(passed[1]) >= 32, "Missing recovery evidence")
    proofs["recovery"] = result.strip()
    return proofs


def assemble(directory, apk, companion, name, code):
    """Build a new, allowlisted bundle. The caller verifies it before moving it into place."""
    launcher = f"prettTV-{name}.apk"
    for path, filename in ((apk, launcher), (companion, RBTV)):
        require(path.is_file() and not path.is_symlink(), f"Missing or unsafe APK: {path}")
        shutil.copyfile(path, directory / filename)
    require(file_hash(directory / RBTV) == RBTV_SHA, "Unexpected companion APK")
    meta = dict(schemaVersion=1, packageName="dev.zane.pretttv", versionCode=code, versionName=name,
                apkAsset=launcher, apkSha256=file_hash(directory / launcher), signingCertificateSha256=SIGNER)
    (directory / MANIFEST).write_bytes((json.dumps(meta, indent=2) + "\n").encode())
    archive = f"prettTV-{name}-with-RBTV.zip"
    payload = {RBTV, launcher, MANIFEST}
    with zipfile.ZipFile(directory / archive, "x") as bundle:
        for filename in sorted(REQUIRED | payload | {"docs/installation.md"}):
            data = ((directory if filename in payload else ROOT) / filename).read_bytes()
            info = zipfile.ZipInfo(filename)
            info.create_system = 3
            info.external_attr = (stat.S_IFREG | (0o755 if filename.endswith(".sh") else 0o644)) << 16
            if filename not in payload:
                data = data.replace(b"\r\n", b"\n")
                info.compress_type = zipfile.ZIP_DEFLATED
            bundle.writestr(info, data)
    lines = [f"{file_hash(directory / f)}  {f}\n" for f in sorted(payload | {archive})]
    (directory / "SHA256SUMS.txt").write_bytes("".join(lines).encode())


def verify(stage, tools, java):
    name, code = version()
    launcher, archive, sums = asset_hashes(stage, name, code)
    check_bundle(stage / archive, launcher, sums)
    with tempfile.TemporaryDirectory(prefix=".release-check-", dir=ROOT / "tools") as scratch:
        env = dict(os.environ, TEMP=scratch, TMP=scratch, TMPDIR=scratch, TV="SIMULATED")
        for key in ("BASH_ENV", "ENV", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "ANDROID_SERIAL"):
            env.pop(key, None)
        verify_apk(stage / launcher, "dev.zane.pretttv", name, code, SIGNER, tools, java, env)
        verify_apk(stage / RBTV, "com.rblive.app", "3.0.320", 320, RBTV_SIGNER, tools, java, env)
        checks = simulate(stage / archive, env)
    require(asset_hashes(stage, name, code)[2] == sums, "Release files changed during validation")
    return dict(version=name, versionCode=code, verifiedSHA256=sums, verifiedSigners=[SIGNER, RBTV_SIGNER],
                simulations=checks, deviceTests=False)


def stage_verified(target, apk, companion, tools, java):
    require(not target.exists() and not target.is_symlink(), "Choose a new output directory")
    with tempfile.TemporaryDirectory(prefix=".staging-", dir=target.parent) as scratch:
        prepared = Path(scratch) / "bundle"
        prepared.mkdir()
        assemble(prepared, apk, companion, *version())
        result = verify(prepared, tools, java)
        require(not target.exists() and not target.is_symlink(), "Output appeared during verification")
        prepared.rename(target)
        return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("stage", type=Path, help="Directory of signed release assets and SHA256SUMS.txt")
    parser.add_argument("--build-tools", type=Path, required=True, help="Android SDK build-tools/35.0.0 directory")
    parser.add_argument("--apk", type=Path, help="Signed launcher APK to package into a new stage")
    parser.add_argument("--companion", type=Path, help="Pinned RBTV APK to include with --apk")
    parser.add_argument("--channel", choices=CHANNELS, default="stable", help="GitHub release channel (default: stable)")
    parser.add_argument("--tag", help="Reject a proposed GitHub tag that disagrees with this channel and build")
    java_home = os.environ.get("JAVA_HOME")
    parser.add_argument("--java", default=str(Path(java_home) / "bin/java") if java_home else "java")
    args = parser.parse_args()
    plan = publication_plan(*version(), args.channel, args.tag)
    stage, tools = args.stage.absolute(), args.build_tools.resolve()
    if args.apk or args.companion:
        require(args.apk and args.companion, "Use --apk and --companion together")
        result = stage_verified(stage, args.apk, args.companion, tools, args.java)
    else:
        result = verify(stage, tools, args.java)
    require(plan == publication_plan(result["version"], result["versionCode"], args.channel, args.tag),
            "Release version changed during validation")
    print(json.dumps(dict(result, githubPlan=plan), indent=2))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, zipfile.BadZipFile, subprocess.SubprocessError, RuntimeError) as exc:
        sys.exit(f"Release verification failed: {exc}")
