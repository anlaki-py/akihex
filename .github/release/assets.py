"""Verify the contents and signatures of all six APKs and prepare the GitHub release bundle."""
import hashlib
import json
import os
import re
import subprocess
import zipfile
from datetime import datetime, timezone
from pathlib import Path

from version import release_notes

env = os.environ
version = env["VERSION_NAME"]
tag = env["RELEASE_TAG"]
channel = env["RELEASE_CHANNEL"]
notes = release_notes(channel, version)
repository = f"{env['GITHUB_SERVER_URL']}/{env['GITHUB_REPOSITORY']}"
changelog = f"{repository}/blob/{tag}/CHANGELOG.md"
package = "hex.anlaki.dev"
apks = Path("android/app/build/outputs/apk")
tools = Path(env["ANDROID_HOME"]) / "build-tools/36.0.0"
# ELF class and machine number. Check the binary itself as well as its path.
architectures = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86": (1, 3), "x86_64": (2, 62)}
out = Path("release-assets")
out.mkdir()


def verify_libraries(apk, abi):
    expected = set(architectures) if abi == "universal" else {abi}
    with zipfile.ZipFile(apk) as archive:
        actual = {name.split("/")[1] for name in archive.namelist() if name.startswith("lib/") and name.endswith(".so")}
        if actual != expected:
            raise SystemExit(f"::error::{apk} contains {actual}, expected {expected}")
        for arch in expected:
            variants = ("base", "dotprod") if arch == "arm64-v8a" else ("base",)
            for variant in variants:
                name = f"lib/{arch}/libhexcore_{variant}.so"
                with archive.open(name) as lib:
                    header = lib.read(20)
                if header[:4] != b"\x7fELF" or (header[4], int.from_bytes(header[18:20], "little")) != architectures[arch]:
                    raise SystemExit(f"::error::Wrong native architecture in {apk}: {name}")


def prepare(abi, build_type):
    apk = apks / build_type / f"app-{abi}-{build_type}.apk"
    verify_libraries(apk, abi)
    badging = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
    expected_id = package + (".debug" if build_type == "debug" else "")
    if f"package: name='{expected_id}'" not in badging or ("application-debuggable" in badging) != (build_type == "debug"):
        raise SystemExit(f"::error::Unexpected package ID or debug flag in {apk}")
    certs = subprocess.check_output([tools / "apksigner", "verify", "--print-certs", apk], text=True)
    digest = re.search(r"^Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]{64})$", certs, re.MULTILINE)
    if not digest:
        raise SystemExit(f"::error::Missing signing certificate digest for {apk}")
    suffix = "-debug" if build_type == "debug" else ""
    target = apk.rename(out / f"hex-android-{tag}-{abi}{suffix}.apk")
    with target.open("rb") as file:
        checksum = hashlib.file_digest(file, "sha256").hexdigest()
    return {
        "abi": abi,
        "file": target.name,
        "url": f"{repository}/releases/download/{tag}/{target.name}",
        "sha256": checksum,
        "size": target.stat().st_size,
    }, digest[1].lower()


assets = []
certificates = set()
for abi in [*architectures, "universal"]:
    asset, certificate = prepare(abi, "release")
    assets.append(asset)
    certificates.add(certificate)
if len(certificates) != 1:
    raise SystemExit("::error::Release APKs have different signing keys")
debug, debug_certificate = prepare("universal", "debug")
if debug_certificate in certificates:
    raise SystemExit("::error::Debug APK used the release signing key")
debug["packageName"] = package + ".debug"
debug["signingCertificate"] = {"sha256": debug_certificate}
(out / "checksums-sha256.txt").write_text("".join(
    f"{asset['sha256']}  ./{asset['file']}\n" for asset in [*assets, debug]
))
(out / "release-notes.md").write_text(f"{notes}\n\n[Full changelog]({changelog})\n")
metadata = {
    "schemaVersion": 1,
    "packageName": package,
    "developer": {"name": "anlaki", "url": "https://github.com/anlaki-py"},
    "versionName": version,
    "versionCode": int(env["VERSION_CODE"]),
    "channel": channel,
    "prerelease": channel == "beta",
    "commit": env["GITHUB_SHA"],
    "releaseDate": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "repository": repository,
    "releaseUrl": f"{repository}/releases/tag/{tag}",
    "changelog": changelog,
    "releaseNotes": notes,
    "minSdk": 30,
    "targetSdk": 36,
    "requirements": {},
    "signingCertificate": {"sha256": certificates.pop()},
    "assets": assets,
    "debugAsset": debug,
}
(out / "release-metadata.json").write_text(json.dumps(metadata, indent=2) + "\n")
with open(env["GITHUB_STEP_SUMMARY"], "a") as summary:
    print(f"## Release assets\n\n- Channel: {channel}\n- Version: {version} ({metadata['versionCode']})", file=summary)
    print(f"- {len(assets)} release APKs and one universal debug APK", file=summary)
