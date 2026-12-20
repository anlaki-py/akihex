"""Verify Hex's signed ARM64 APK and prepare the GitHub release bundle."""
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
apk = Path("android/app/build/outputs/apk/release/app-release.apk")
tools = Path(env["ANDROID_HOME"]) / "build-tools/36.0.0"
certs = subprocess.check_output([tools / "apksigner", "verify", "--print-certs", apk], text=True)
digest = re.search(r"^Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]{64})$", certs, re.MULTILINE)
if not digest:
    raise SystemExit("::error::Missing APK signing certificate digest")

abi = "arm64-v8a"
with zipfile.ZipFile(apk) as archive:
    for variant in ("base", "dotprod"):
        archive.getinfo(f"lib/{abi}/libhexcore_{variant}.so")

out = Path("release-assets")
out.mkdir()
target = apk.rename(out / f"hex-android-{tag}-{abi}.apk")
with target.open("rb") as file:
    checksum = hashlib.file_digest(file, "sha256").hexdigest()
(out / "checksums-sha256.txt").write_text(f"{checksum}  ./{target.name}\n")
(out / "release-notes.md").write_text(f"{notes}\n\n[Full changelog]({changelog})\n")
metadata = {
    "schemaVersion": 1,
    "packageName": "app.hexforandroid",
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
    "signingCertificate": {"sha256": digest[1].lower()},
    "assets": [{
        "abi": abi,
        "file": target.name,
        "url": f"{repository}/releases/download/{tag}/{target.name}",
        "sha256": checksum,
        "size": target.stat().st_size,
    }],
}
(out / "release-metadata.json").write_text(json.dumps(metadata, indent=2) + "\n")
with open(env["GITHUB_STEP_SUMMARY"], "a") as summary:
    print(f"## Release assets\n\n- Channel: {channel}\n- Version: {version} ({metadata['versionCode']})", file=summary)
    print(f"- Signed APK: {target.name}", file=summary)
