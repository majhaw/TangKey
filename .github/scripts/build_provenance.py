#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Generate build-time provenance; verify its exact packaged representation in CI."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import uuid
import zipfile

SHA = re.compile(r"[0-9a-f]{40}")
POSITIVE = re.compile(r"[1-9][0-9]{0,19}")
ASSET = "tangkey/build-info.json"


def git(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args],
                                   stderr=subprocess.DEVNULL, text=True).strip()


def metadata(root):
    ci = os.environ.get("GITHUB_ACTIONS") == "true"
    commit = tree = "unknown"
    state = "unknown"
    try:
        if Path(git(root, "rev-parse", "--show-toplevel")).resolve() != root.resolve():
            raise ValueError("Not the project Git root")
        commit, tree = git(root, "rev-parse", "HEAD"), git(root, "rev-parse", "HEAD^{tree}")
        if not SHA.fullmatch(commit) or not SHA.fullmatch(tree):
            raise ValueError("Invalid source identity")
        state = "tracked-dirty" if git(root, "status", "--porcelain", "--untracked-files=no") else "tracked-clean"
    except (OSError, ValueError, subprocess.SubprocessError):
        commit = tree = state = "unknown"
    if ci:
        run = os.environ.get("GITHUB_RUN_ID", "")
        attempt = os.environ.get("GITHUB_RUN_ATTEMPT", "")
        if (state != "tracked-clean" or commit != os.environ.get("GITHUB_SHA")
                or not POSITIVE.fullmatch(run) or not POSITIVE.fullmatch(attempt)):
            raise ValueError("CI source or build identity unavailable")
        build = "github:" + run + ":" + attempt
    else:
        build = "local:" + uuid.uuid4().hex
    return {"format": 1, "checkoutCommit": commit, "sourceTree": tree,
            "sourceState": state, "buildId": build}


def verify_apk(root, assets, apk_path):
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise ValueError("Exact CI verification requires a GitHub Actions identity")
    expected = metadata(root)
    raw = (assets / ASSET).read_bytes()
    if len(raw) > 1024 or json.loads(raw) != expected:
        raise ValueError("Generated build provenance mismatch")
    with zipfile.ZipFile(apk_path) as apk:
        name = "assets/" + ASSET
        if apk.namelist().count(name) != 1 or apk.read(name) != raw:
            raise ValueError("Packaged build provenance mismatch")
    print("Verified packaged build provenance against exact CI checkout and run.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--verify-apk", type=Path)
    args = parser.parse_args()
    file = args.assets / ASSET
    if args.verify_apk:
        verify_apk(args.root, args.assets, args.verify_apk)
    else:
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(json.dumps(metadata(args.root), sort_keys=True) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
