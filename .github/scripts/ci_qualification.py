#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Conservative CI selection. Missing evidence always requires the full suite."""
import datetime as dt
import json
import os
import re
import subprocess
import urllib.parse
import urllib.request
from pathlib import Path

SHA = re.compile(r"[0-9a-f]{40}\Z")
DOC = re.compile(r"(?:README|CONTRIBUTING|AGENTS|SECURITY)\.md|docs/[A-Za-z0-9_-]+\.md")
WORKFLOW = ".github/workflows/android-bootstrap.yml"
FULL_STEPS = (
    "Set up Java 25 LTS",
    "Install Android SDK components",
    "Download and verify Gradle",
    "Prepare host cryptographic interoperability tools",
    "Verify HTTP protocol and Debian 13 Clevis interoperability",
    "Run unit tests, lint and debug build",
    "Verify that unit tests executed",
    "Verify APK native libraries and alignment",
    "Run Android API 29 instrumentation smoke tests",
    "Verify debug APK and checksum",
    "Upload debug APK",
)
COMMON_STEPS = (
    "Verify development continuity",
    "Test CI qualification policy",
    "Plan qualification",
    "Verify documentation changes",
)


def git(*args):
    return subprocess.check_output(["git", *args], stderr=subprocess.DEVNULL)


def oid(ref):
    return git("rev-parse", "--verify", ref).decode("ascii").strip()


def changes(base, target):
    if not SHA.fullmatch(base) or not SHA.fullmatch(target):
        raise ValueError("Invalid commit")
    raw = git("diff", "--raw", "--no-renames", "--no-abbrev", "-z", base, target, "--")
    parts = raw.split(b"\0")
    if parts[-1] != b"" or (len(parts) - 1) % 2:
        raise ValueError("Unexpected raw diff")
    result = []
    for i in range(0, len(parts) - 1, 2):
        fields = parts[i].decode("ascii").split()
        if len(fields) != 5 or not fields[0].startswith(":"):
            raise ValueError("Unexpected diff entry")
        result.append((fields[0][1:], fields[1], fields[4], parts[i + 1].decode("utf-8")))
    return result


def docs_only(delta):
    # Only ordinary Markdown files outside build inputs. No deletion, rename,
    # symlink, executable bit, submodule, license or configuration exception.
    return bool(delta) and all(
        DOC.fullmatch(path) and new == "100644"
        and ((status == "M" and old == "100644") or (status == "A" and old == "000000"))
        for old, new, status, path in delta
    )


def validate_docs(delta, target):
    for old, new, status, path in delta:
        if not DOC.fullmatch(path) or new != "100644" or status not in ("A", "M"):
            continue
        content = git("show", target + ":" + path).decode("utf-8")
        if not content.strip() or re.search(r"^(?:<{7}|={7}|>{7})(?: |$)", content, re.M):
            raise ValueError("Invalid Markdown or conflict marker: " + path)


def marker(mode, tree):
    return f"Qualified {mode} tree {tree}"


def succeeded_job(job, mode, tree):
    if job.get("name") != "build-debug" or job.get("conclusion") != "success":
        return False
    steps = job.get("steps", [])
    required = COMMON_STEPS + ((FULL_STEPS) if mode == "full" else ()) + (marker(mode, tree),)
    # Unique names, successful status, and explicit evidence marker. A skipped
    # step, cached test result without a successful verification, or docs marker
    # cannot establish a full qualification.
    return all(sum(s.get("name") == name and s.get("conclusion") == "success"
                   for s in steps) == 1 and
               sum(s.get("name") == name for s in steps) == 1 for name in required)


def date(value):
    return dt.datetime.fromisoformat(value.replace("Z", "+00:00"))


def reuse_proof(api, repo, current, before, tree, mode):
    # Only a single squash-style commit on main and a same-repository merged PR.
    # Never reuse a push/schedule/manual run or a previous reuse marker.
    pulls = api(f"/commits/{current}/pulls?per_page=20")
    candidates = [p for p in pulls if p.get("merged_at") and
                  p.get("merge_commit_sha") == current and
                  p.get("base", {}).get("ref") == "main" and
                  p.get("base", {}).get("sha") == before and
                  (p.get("base", {}).get("repo") or {}).get("full_name") == repo and
                  (p.get("head", {}).get("repo") or {}).get("full_name") == repo]
    if len(candidates) != 1:
        return None
    pr = candidates[0]
    head = pr["head"]["sha"]
    if not SHA.fullmatch(head):
        return None
    merged = date(pr["merged_at"])
    # The filename endpoint limits candidates to this specific workflow.
    query = urllib.parse.urlencode({"event": "pull_request", "head_sha": head,
                                    "status": "success", "per_page": 20})
    runs = api(f"/actions/workflows/android-bootstrap.yml/runs?{query}")["workflow_runs"]
    for run in runs:
        if (run.get("event") != "pull_request" or run.get("head_sha") != head
            or run.get("status") != "completed" or run.get("conclusion") != "success"
            or run.get("path") != WORKFLOW
            or (run.get("repository") or {}).get("full_name") != repo
            or (run.get("head_repository") or {}).get("full_name") != repo):
            continue
        if not (merged - dt.timedelta(days=7) <= date(run["updated_at"]) <= merged):
            continue
        rid, attempt = run["id"], run["run_attempt"]
        if type(rid) is not int or type(attempt) is not int or min(rid, attempt) < 1:
            continue
        jobs = api(f"/actions/runs/{rid}/attempts/{attempt}/jobs?per_page=100")["jobs"]
        if any(succeeded_job(job, mode, tree) for job in jobs):
            return rid
    return None


def make_api(repo, token):
    # Fixed GitHub API host; no redirects to untrusted URLs or credentials in logs.
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo) or not token:
        raise ValueError("Missing API identity")
    def api(path):
        url = "https://api.github.com/repos/" + repo + path
        request = urllib.request.Request(url, headers={
            "Authorization": "Bearer " + token, "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "TangKey-CI"})
        with urllib.request.urlopen(request, timeout=10) as response:
            data = response.read(4_000_001)
        if len(data) > 4_000_000:
            raise ValueError("API response too large")
        return json.loads(data)
    return api


def plan(event_name, event, current, tree, repo, api_factory):
    if event_name == "pull_request":
        pr = event["pull_request"]
        base, head = pr["base"]["sha"], pr["head"]["sha"]
        if oid("HEAD^1") != base or oid("HEAD^2") != head:
            return "full", "Unexpected synthetic merge ancestry", None
        delta = changes(base, current)
        return ("docs" if docs_only(delta) else "full", "PR diff", base)
    if event_name != "push" or event.get("ref") != "refs/heads/main":
        return "full", "Scheduled, manual or non-main qualification", None
    before = event.get("before", "")
    if not SHA.fullmatch(before) or event.get("after") != current:
        return "full", "Unexpected push range", None
    if git("rev-list", "--parents", "-n", "1", current).decode().split() != [current, before]:
        return "full", "Not a single-parent push", None
    delta = changes(before, current)
    # Never reuse qualification across a change to the CI trust boundary.
    if any(path.startswith(".github/") for _, _, _, path in delta):
        return "full", "CI changed", before
    expected = "docs" if docs_only(delta) else "full"
    run = reuse_proof(api_factory(), repo, current, before, tree, expected)
    if run:
        return "reuse", f"Identical tree qualified by PR run {run} ({expected})", before
    return "full", "No trusted exact-tree PR evidence", before


def main():
    current = oid("HEAD")
    tree = oid("HEAD^{tree}")
    if not SHA.fullmatch(tree):
        raise ValueError("Invalid checked-out tree")
    event_name = os.environ["GITHUB_EVENT_NAME"]
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
    try:
        mode, reason, base = plan(event_name, event, current, tree,
                                  os.environ["GITHUB_REPOSITORY"],
                                  lambda: make_api(os.environ["GITHUB_REPOSITORY"], os.environ.get("GH_TOKEN", "")))
    except Exception as error:
        # Fail closed on uncertainty. Do not print exception contents or tokens.
        mode, reason, base = "full", f"Qualification planning fallback ({type(error).__name__})", None
    if base:
        validate_docs(changes(base, current), current)
    # All PRs validate changed documentation, including when full fallback was selected.
    elif event_name == "pull_request":
        validate_docs(changes(event["pull_request"]["base"]["sha"], current), current)
    print(f"Qualification mode: {mode}; tree: {tree}; {reason}")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        out.write(f"mode={mode}\ntree={tree}\n")
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
        out.write(f"### CI qualification\n- Mode: {mode}\n- Tree: {tree}\n- Reason: {reason}\n")


if __name__ == "__main__":
    main()
