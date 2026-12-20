"""Select the next akiHz-style tag and validate its changelog before signing."""
import os
import re
import subprocess
import time
from pathlib import Path


def release_notes(channel, version):
    section = "Unreleased" if channel == "beta" else version
    heading = rf"^## \[{re.escape(section)}\]"
    if channel == "stable":
        heading += r" - \d{4}-\d{2}-\d{2}"
    changelog = Path("CHANGELOG.md").read_text()
    match = re.search(heading + r"[ \t]*$", changelog, re.MULTILINE)
    if not match:
        raise SystemExit(f"::error::Missing changelog heading for {section}")
    notes = re.split(r"^## ", changelog[match.end():], maxsplit=1, flags=re.MULTILINE)[0]
    if not notes.strip():
        raise SystemExit(f"::error::Empty changelog section for {section}")
    return notes.strip("\n")


def next_version(beta):
    gradle = Path("android/app/build.gradle.kts").read_text()
    base = re.search(r'^val baseVersion = "(\d+\.\d+)"$', gradle, re.MULTILINE)
    if not base:
        raise SystemExit("::error::Expected a major.minor baseVersion")
    prefix = base[1]
    tags = subprocess.check_output(["git", "tag", "-l", f"v{prefix}.*"], text=True)

    def last_number(pattern, default):
        return max(map(int, re.findall(pattern, tags, re.MULTILINE)), default=default)

    patch = last_number(rf"^v{re.escape(prefix)}\.(\d+)$", -1) + 1
    version = f"{prefix}.{patch}"
    if beta:
        number = last_number(rf"^v{re.escape(version)}-beta\.(\d+)$", 0) + 1
        version += f"-beta.{number}"
    return version


if __name__ == "__main__":
    channel = os.environ["CHANNEL"]
    beta = channel == "beta"
    version = next_version(beta)
    release_notes(channel, version)
    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        print(f"tag=v{version}", file=output)
        print(f"version_name={version}", file=output)
        # Seconds since 2024-01-01 keep both channels on one upgrade sequence.
        print(f"version_code={int(time.time()) - 1704067200}", file=output)
        print(f"is_beta={str(beta).lower()}", file=output)
