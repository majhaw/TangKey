#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""PR-only compilation. Missing post-merge evidence blocks qualification and signing."""
import datetime as dt
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.parse
import urllib.request
from pathlib import Path

SHA = re.compile(r"[0-9a-f]{40}\Z")
DOC = re.compile(r"(?:README|CONTRIBUTING|AGENTS|SECURITY)\.md|docs/[A-Za-z0-9_-]+\.md")
WORKFLOW = ".github/workflows/android-bootstrap.yml"
WORKFLOW_ID = 434146545
# All CI changes require independent predecessor-policy approval of the
# original full PR proof, not another compilation solely because of a path.
REQUIRED_ARTIFACTS = frozenset({
    "tangkey-bootstrap-debug",
    "tangkey-qualified-release-unsigned",
    "tangkey-release-audit",
})
FULL_STEPS = (
    "Set up Java 25 LTS",
    "Install Android SDK components",
    "Download and verify Gradle",
    "Prepare host cryptographic interoperability tools",
    "Verify HTTP protocol and Debian 13 Clevis interoperability",
    "Run unit tests, lint and debug build",
    "Verify that unit tests executed",
    "Verify APK native libraries and alignment",
    "Verify release packaging and inventory",
    "Upload release audit evidence",
    "Run Android API 29 instrumentation smoke tests",
    "Run Android API 36 targeted instrumentation",
    "Verify debug APK and checksum",
    "Upload debug APK",
    "Verify unsigned release APK and checksum",
    "Upload unsigned release APK",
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


def qualification_ci_changed(delta):
    """Any CI change needs an additional independent proof check."""
    return any(path == ".github" or path.startswith(".github/") for _, _, _, path in delta)


def validate_docs(delta, target):
    for old, new, status, path in delta:
        if not DOC.fullmatch(path) or new != "100644" or status not in ("A", "M"):
            continue
        content = git("show", target + ":" + path).decode("utf-8")
        if not content.strip() or re.search(r"^(?:<{7}|={7}|>{7})(?: |$)", content, re.M):
            raise ValueError("Invalid Markdown or conflict marker: " + path)


def marker(mode, tree):
    return f"Qualified {mode} tree {tree}"


def succeeded_job(job, mode, tree, pr=True):
    if job.get("name") != "build-debug" or job.get("conclusion") != "success":
        return False
    steps = job.get("steps", [])
    common = COMMON_STEPS if pr else COMMON_STEPS[1:]
    required = common + (FULL_STEPS if mode == "full" else ()) + (marker(mode, tree),)
    # Unique names, successful status, and explicit evidence marker. A skipped
    # step, cached test result without a successful verification, or docs marker
    # cannot establish a full qualification.
    return all(sum(s.get("name") == name and s.get("conclusion") == "success"
                   for s in steps) == 1 and
               sum(s.get("name") == name for s in steps) == 1 for name in required)


def date(value):
    return dt.datetime.fromisoformat(value.replace("Z", "+00:00"))


def merged_pr(api, repo, current, before):
    # Resolve from the immutable merged commit, not run.pull_requests:
    # GitHub may remove the latter association after branch deletion.
    pulls = api(f"/commits/{current}/pulls?per_page=20")
    candidates = [p for p in pulls if p.get("merged_at") and
                  p.get("merge_commit_sha") == current and
                  p.get("base", {}).get("ref") == "main" and
                  p.get("base", {}).get("sha") == before and
                  (p.get("base", {}).get("repo") or {}).get("full_name") == repo and
                  (p.get("head", {}).get("repo") or {}).get("full_name") == repo]
    return candidates[0] if len(candidates) == 1 else None


def reuse_proof(api, repo, current, before, tree, mode, *, available=False):
    # Only a single squash-style commit on main and a same-repository merged PR.
    pr = merged_pr(api, repo, current, before)
    if pr is None:
        return None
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
            or run.get("path") != WORKFLOW or run.get("workflow_id") != WORKFLOW_ID
            or (run.get("repository") or {}).get("full_name") != repo
            or (run.get("head_repository") or {}).get("full_name") != repo):
            continue
        if not (merged - dt.timedelta(days=7) <= date(run["updated_at"]) <= merged):
            continue
        rid, attempt = run["id"], run["run_attempt"]
        if type(rid) is not int or type(attempt) is not int or min(rid, attempt) < 1:
            continue
        jobs = api(f"/actions/runs/{rid}/attempts/{attempt}/jobs?per_page=100")["jobs"]
        matching = [job for job in jobs if job.get("name") == "build-debug"]
        if len(matching) == 1 and succeeded_job(matching[0], mode, tree):
            # A newer successful run with deleted/expired artifacts must not
            # obscure another still usable original proof for this same tree.
            if available and mode == "full" and not reusable_artifacts(api, rid):
                continue
            return rid
    return None


def signing_source_proof(api, repo, current, tree, run_id):
    """Authenticate a full, original source run against the protected main tree.

    The caller independently obtains current main from GitHub and checks it
    against the workflow dispatch SHA. No run-provided PR list is required.
    Exceptions are fatal to the signing step; there is no relaxed fallback.
    """
    if (not SHA.fullmatch(current) or not SHA.fullmatch(tree)
            or type(run_id) is not int or run_id < 1):
        return False
    run = api(f"/actions/runs/{run_id}")
    attempt = run.get("run_attempt")
    head = run.get("head_sha", "")
    if (run.get("id") != run_id or type(attempt) is not int or attempt < 1
            or run.get("status") != "completed" or run.get("conclusion") != "success"
            or run.get("workflow_id") != WORKFLOW_ID or run.get("path") != WORKFLOW
            or (run.get("repository") or {}).get("full_name") != repo
            or (run.get("head_repository") or {}).get("full_name") != repo
            or not SHA.fullmatch(head)):
        return False
    event = run.get("event")
    if event == "pull_request":
        commit = api(f"/git/commits/{current}")
        parents = commit.get("parents", [])
        if (commit.get("sha") != current or (commit.get("tree") or {}).get("sha") != tree
                or len(parents) != 1 or not SHA.fullmatch(parents[0].get("sha", ""))):
            return False
        pr = merged_pr(api, repo, current, parents[0]["sha"])
        if pr is None or pr["head"]["sha"] != head:
            return False
        merged = date(pr["merged_at"])
        if not merged - dt.timedelta(days=7) <= date(run["updated_at"]) <= merged:
            return False
    elif event in ("push", "workflow_dispatch", "schedule"):
        if head != current or run.get("head_branch") != "main":
            return False
    else:
        return False
    jobs = api(f"/actions/runs/{run_id}/attempts/{attempt}/jobs?per_page=100")["jobs"]
    matching = [j for j in jobs if j.get("name") == "build-debug"]
    return len(matching) == 1 and succeeded_job(matching[0], "full", tree,
                                                pr=event == "pull_request")


def automatic_signing_source(api, repo, current, tree, trigger_id):
    """Only a successful main-push bootstrap run for the exact current commit
    may initiate automatic signing. Prefer its own full proof; a reuse run
    must lead back to the original full PR proof. Docs-only reuse skips signing.
    """
    if not SHA.fullmatch(current) or not SHA.fullmatch(tree) or type(trigger_id) is not int or trigger_id < 1:
        raise ValueError("Invalid automatic signing trigger")
    run = api(f"/actions/runs/{trigger_id}")
    if (run.get("id") != trigger_id or run.get("workflow_id") != WORKFLOW_ID
            or run.get("path") != WORKFLOW or run.get("event") != "push"
            or run.get("head_branch") != "main" or run.get("head_sha") != current
            or run.get("status") != "completed" or run.get("conclusion") != "success"
            or (run.get("repository") or {}).get("full_name") != repo
            or (run.get("head_repository") or {}).get("full_name") != repo):
        raise ValueError("Untrusted automatic signing trigger")
    if signing_source_proof(api, repo, current, tree, trigger_id):
        return trigger_id
    attempt = run.get("run_attempt")
    if type(attempt) is not int or attempt < 1:
        raise ValueError("Invalid trigger attempt")
    jobs = api(f"/actions/runs/{trigger_id}/attempts/{attempt}/jobs?per_page=100")["jobs"]
    matching = [j for j in jobs if j.get("name") == "build-debug"]
    if len(matching) != 1 or matching[0].get("conclusion") != "success":
        raise ValueError("Missing successful trigger job")
    steps = matching[0].get("steps", [])
    if not succeeded_job(matching[0], "reuse", tree, pr=False):
        raise ValueError("Missing exact-tree reuse marker or trigger checks")
    if not all(sum(s.get("name") == n for s in steps) == 1 and
               sum(s.get("name") == n and s.get("conclusion") == "skipped" for s in steps) == 1
               for n in FULL_STEPS):
        raise ValueError("Ambiguous trigger qualification mode")
    commit = api(f"/git/commits/{current}")
    parents = commit.get("parents", [])
    if (commit.get("sha") != current or (commit.get("tree") or {}).get("sha") != tree
            or len(parents) != 1 or not SHA.fullmatch(parents[0].get("sha", ""))):
        raise ValueError("Untrusted merged tree")
    before = parents[0]["sha"]
    original = reuse_proof(api, repo, current, before, tree, "full", available=True)
    if original is not None and signing_source_proof(api, repo, current, tree, original):
        return original
    if reuse_proof(api, repo, current, before, tree, "docs") is not None:
        return None
    raise ValueError("No trusted original full source for automatic signing")


def automatic_signing_cli(args):
    if len(args) != 3:
        raise SystemExit("Expected current commit, tree and triggering run ID")
    current, tree, run_id = args
    api = make_api(os.environ["GITHUB_REPOSITORY"], os.environ.get("GH_TOKEN", ""))
    result = automatic_signing_source(api, os.environ["GITHUB_REPOSITORY"], current, tree, int(run_id))
    print(result if result is not None else "docs-only")


def verify_signing_source_cli(args):
    if len(args) != 3:
        raise SystemExit("Expected current commit, tree and qualification run ID")
    current, tree, run_id = args
    repo = os.environ["GITHUB_REPOSITORY"]
    api = make_api(repo, os.environ.get("GH_TOKEN", ""))
    if not signing_source_proof(api, repo, current, tree, int(run_id)):
        raise SystemExit("No trusted full exact-main-tree qualification source")
    print(f"Verified full source run {run_id} for tree {tree}")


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


def reusable_artifacts(api, run_id, now=None):
    """Check availability of the exact source run's required artifacts.
    Signing still independently downloads and validates their actual bytes."""
    if type(run_id) is not int or run_id < 1:
        return False
    now = dt.datetime.now(dt.timezone.utc) if now is None else now
    payload = api(f"/actions/runs/{run_id}/artifacts?per_page=100")
    artifacts = payload["artifacts"]
    # Fail closed on incomplete or ambiguous evidence, never guess a ZIP.
    if payload["total_count"] != len(artifacts) or len(artifacts) > 100:
        return False
    seen = set()
    for name in REQUIRED_ARTIFACTS:
        matches = [a for a in artifacts if a.get("name") == name]
        if len(matches) != 1:
            return False
        a = matches[0]
        aid, size = a.get("id"), a.get("size_in_bytes")
        if (type(aid) is not int or aid < 1 or aid in seen
                or type(size) is not int or size < 1
                or a.get("expired") is not False
                or not re.fullmatch(r"sha256:[0-9a-f]{64}", a.get("digest") or "")
                or date(a["expires_at"]) <= now):
            return False
        seen.add(aid)
    return True


def predecessor_accepts(before, current, tree, run_id):
    """Use the verifier from the already-qualified protected predecessor,
    not a second copy of the changed verifier. Both policies must accept.
    The verifier runs read-only with the existing Actions read token.
    This is complementary to mandatory pre-merge review, not protection
    against a malicious authorized change to the workflow itself."""
    if not all(SHA.fullmatch(x) for x in (before, current, tree)):
        return False
    if type(run_id) is not int or run_id < 1:
        return False
    # Require the predecessor policy to be an ordinary tracked file.
    path = ".github/scripts/ci_qualification.py"
    entry = git("ls-tree", before, "--", path).decode("ascii").splitlines()
    if len(entry) != 1 or not re.fullmatch(r"100644 blob [0-9a-f]{40}\t" + re.escape(path), entry[0]):
        return False
    source = git("show", before + ":" + path)
    if not 0 < len(source) <= 1_000_000:
        return False
    with tempfile.TemporaryDirectory(prefix="tangkey-previous-policy-") as directory:
        verifier = Path(directory) / "previous.py"
        verifier.write_bytes(source)
        result = subprocess.run(
            [sys.executable, "-I", str(verifier), "--verify-signing-source",
             current, tree, str(run_id)],
            cwd=directory, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            timeout=90, check=False)
        return result.returncode == 0


def plan(event_name, event, current, tree, repo, api_factory, *, attempt=1):
    if event_name == "pull_request":
        if type(attempt) is not int or attempt != 1:
            return "blocked", "PR re-run compilation prohibited; correct the source in a new commit", None
        pr = event["pull_request"]
        base, head = pr["base"]["sha"], pr["head"]["sha"]
        if oid("HEAD^1") != base or oid("HEAD^2") != head:
            return "blocked", "Unexpected synthetic merge ancestry", None
        delta = changes(base, current)
        return ("docs" if docs_only(delta) else "full", "PR diff", base)
    if event_name != "push" or event.get("ref") != "refs/heads/main":
        return "blocked", "Only first-attempt PR qualification or main verification is permitted", None
    before = event.get("before", "")
    if not SHA.fullmatch(before) or event.get("after") != current:
        return "blocked", "Unexpected push range", None
    if git("rev-list", "--parents", "-n", "1", current).decode().split() != [current, before]:
        return "blocked", "Not a single-parent push", None
    delta = changes(before, current)
    expected = "docs" if docs_only(delta) else "full"
    api = api_factory()
    run = reuse_proof(api, repo, current, before, tree, expected,
                      available=expected == "full")
    if not run:
        return "blocked", "No trusted exact-tree PR evidence with required available artifacts", before
    if expected == "full":
        if not signing_source_proof(api, repo, current, tree, run):
            return "blocked", "Original full source failed independent signing-proof checks", before
        if not reusable_artifacts(api, run):
            return "blocked", "Qualified source artifacts unavailable or ambiguous", before
        if qualification_ci_changed(delta) and not predecessor_accepts(before, current, tree, run):
            return "blocked", "Previous protected qualification policy did not accept original proof", before
    return "reuse", f"Identical tree qualified by PR run {run} ({expected}); original evidence verified", before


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
                                  lambda: make_api(os.environ["GITHUB_REPOSITORY"], os.environ.get("GH_TOKEN", "")),
                                  attempt=int(os.environ["GITHUB_RUN_ATTEMPT"]))
    except Exception as error:
        # Fail closed on uncertainty. Do not print exception contents or tokens.
        mode, reason, base = "blocked", f"Qualification planning denied ({type(error).__name__})", None
    if mode == "blocked":
        # Do not let a secondary documentation error obscure the denial reason.
        pass
    elif base:
        validate_docs(changes(base, current), current)
    # All PRs validate changed documentation, including when full fallback was selected.
    elif event_name == "pull_request":
        validate_docs(changes(event["pull_request"]["base"]["sha"], current), current)
    print(f"Qualification mode: {mode}; tree: {tree}; {reason}")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        out.write(f"mode={mode}\ntree={tree}\n")
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
        out.write(f"### CI qualification\n- Mode: {mode}\n- Tree: {tree}\n- Reason: {reason}\n")
    if mode == "blocked":
        raise SystemExit("Qualification blocked; no compilation or signing permitted.")


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "--verify-signing-source":
        verify_signing_source_cli(sys.argv[2:])
    elif len(sys.argv) > 1 and sys.argv[1] == "--automatic-signing-source":
        automatic_signing_cli(sys.argv[2:])
    elif len(sys.argv) == 1:
        main()
    else:
        raise SystemExit("Unknown qualification command")
