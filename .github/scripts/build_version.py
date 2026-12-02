#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Stable per-workflow build numbers; verify actual APK manifest, not just metadata."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess

BASE = "1.0.0-rc.3"
OFFSET = 900
WORKFLOW_ID = 434146545
WORKFLOW_PATH = ".github/workflows/android-bootstrap.yml"
REPO = "majhaw/TangKey"
MAX_CODE = 2_100_000_000
# Last delivered Release-test candidate (1050); physical campaign has outstanding UX corrections.
# Review the floor with each new grouped candidate. Never reset the namespace at 1.0.
FLOOR = 1050
LOCAL_CODE = 900

def positive(value):
    if not isinstance(value, str) or not re.fullmatch(r"[1-9][0-9]{0,9}", value):
        raise ValueError("Invalid positive build number")
    return int(value)

def version(number):
    code = OFFSET + positive(str(number))
    if not FLOOR < code <= MAX_CODE:
        raise ValueError("Build code outside permitted increasing range")
    return code, f"{BASE}.{code}"

def from_env(env):
    if env.get("GITHUB_ACTIONS") != "true":
        return LOCAL_CODE, BASE + ".local"
    if (env.get("GITHUB_REPOSITORY") != REPO
        or not env.get("GITHUB_WORKFLOW_REF", "").startswith(f"{REPO}/{WORKFLOW_PATH}@")
        or env.get("GITHUB_RUN_ATTEMPT") != "1"
        or env.get("GITHUB_EVENT_NAME") != "pull_request"):
        raise ValueError("Unapproved build context")
    return version(env.get("GITHUB_RUN_NUMBER", ""))

def from_run(run):
    if (run.get("workflow_id") != WORKFLOW_ID or run.get("path") != WORKFLOW_PATH
        or run.get("run_attempt") != 1 or run.get("event") != "pull_request"
        or run.get("head_repository", {}).get("full_name") != REPO):
        raise ValueError("Unexpected qualification workflow identity")
    return version(run.get("run_number"))

def verify_manifest(text, variant, expected):
    if variant not in ("debug", "release"):
        raise ValueError("Invalid APK variant")
    lines = [line for line in text.splitlines() if line.startswith("package: ")]
    if len(lines) != 1:
        raise ValueError("Missing or duplicate package metadata")
    match = re.match(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'(?: |$)", lines[0])
    suffix = ".debug" if variant == "debug" else ""
    name_suffix = "-debug" if variant == "debug" else ""
    if not match or match.groups() != ("io.github.majhaw.tangkey" + suffix, str(expected[0]), expected[1] + name_suffix):
        raise ValueError("APK package/version mismatch")

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-run", type=Path)
    parser.add_argument("--verify-current-run", type=Path)
    parser.add_argument("--verify-apk", type=Path)
    parser.add_argument("--variant", choices=("debug", "release"))
    parser.add_argument("--aapt")
    args = parser.parse_args()
    expected = from_run(json.loads(args.source_run.read_text())) if args.source_run else from_env(os.environ)
    if args.verify_current_run:
        run = json.loads(args.verify_current_run.read_text())
        if str(run.get("id")) != os.environ.get("GITHUB_RUN_ID") or from_run(run) != expected:
            raise ValueError("Live workflow identity or run number mismatch")
    if args.verify_apk:
        if not args.variant or not args.aapt:
            raise ValueError("Manifest verification needs variant and aapt")
        text = subprocess.check_output([args.aapt, "dump", "badging", str(args.verify_apk)], text=True, timeout=30)
        verify_manifest(text, args.variant, expected)
    print(f"{expected[0]}:{expected[1]}")

if __name__ == "__main__":
    main()
