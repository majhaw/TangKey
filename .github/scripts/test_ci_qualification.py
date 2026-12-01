#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import copy
import datetime as dt
import os
import subprocess
import tempfile
from pathlib import Path
import unittest
from unittest.mock import patch
from ci_qualification import main, docs_only, marker, succeeded_job, reuse_proof, signing_source_proof, automatic_signing_source, qualification_ci_changed, reusable_artifacts, predecessor_accepts, plan, WORKFLOW_ID, COMMON_STEPS, FULL_STEPS

TREE, HEAD, BASE, MERGE = ("a" * 40, "b" * 40, "c" * 40, "d" * 40)
REPO = "owner/project"


def entry(path, status="M", old="100644", new="100644"):
    return old, new, status, path


def job(mode="full", tree=TREE):
    names = COMMON_STEPS + (FULL_STEPS if mode == "full" else ()) + (marker(mode, tree),)
    return {"name": "build-debug", "conclusion": "success",
            "steps": [{"name": n, "conclusion": "success"} for n in names]}


def fixture():
    pr = {"merged_at": "2026-11-29T12:00:00Z", "merge_commit_sha": MERGE,
          "base": {"ref": "main", "sha": BASE, "repo": {"full_name": REPO}},
          "head": {"sha": HEAD, "repo": {"full_name": REPO}}}
    run = {"event": "pull_request", "head_sha": HEAD, "status": "completed",
           "conclusion": "success", "path": ".github/workflows/android-bootstrap.yml",
           "repository": {"full_name": REPO}, "head_repository": {"full_name": REPO},
           "updated_at": "2026-11-29T11:59:00Z", "id": 1, "run_attempt": 2,
           "workflow_id": WORKFLOW_ID}
    return pr, run, job()


def proof(pr, run, j, mode="full", jobs=None):
    def api(path):
        if path.startswith("/commits/"):
            return [pr]
        if path.startswith("/actions/workflows/"):
            return {"workflow_runs": [run]}
        if path == "/actions/runs/1/attempts/2/jobs?per_page=100":
            return {"jobs": [j] if jobs is None else jobs}
        raise AssertionError(path)
    return reuse_proof(api, REPO, MERGE, BASE, TREE, mode)


def signing_fixture():
    pr, run, j = fixture()
    run.update(workflow_id=434146545, pull_requests=[])
    commit = {"sha": MERGE, "tree": {"sha": TREE}, "parents": [{"sha": BASE}]}
    return pr, run, j, commit


def signing_proof(pr, run, j, commit, pulls=None, jobs=None):
    def api(path):
        if path == "/actions/runs/1":
            return run
        if path == f"/git/commits/{MERGE}":
            return commit
        if path == f"/commits/{MERGE}/pulls?per_page=20":
            return [pr] if pulls is None else pulls
        if path == "/actions/runs/1/attempts/2/jobs?per_page=100":
            return {"jobs": [j] if jobs is None else jobs}
        raise AssertionError(path)
    return signing_source_proof(api, REPO, MERGE, TREE, 1)


def live_artifacts():
    return [dict(id=i, name=n, size_in_bytes=10, expired=False,
                 digest="sha256:"+"a"*64, expires_at="2099-12-03T00:00:00Z")
            for i,n in enumerate(("tangkey-bootstrap-debug",
                "tangkey-qualified-release-unsigned", "tangkey-release-audit"), 1)]


class QualificationTests(unittest.TestCase):
    def test_docs_allowlist(self):
        self.assertTrue(docs_only([entry("docs/DEVELOPMENT_STATE.md"), entry("README.md")]))
        self.assertTrue(docs_only([entry("docs/new.md", "A", "000000")]))
        self.assertFalse(docs_only([]))

    def test_mixed_unknown_and_sensitive_paths_full(self):
        for path in ("LICENSE", ".github/workflows/android-bootstrap.yml", "build.gradle.kts",
                     "android-app/src/main/x.kt", "docs/a.sh", "docs/sub/a.md",
                     "transport-netty/licenses/upstream/NOTICE.txt", "docs/.hidden.md"):
            self.assertFalse(docs_only([entry("README.md"), entry(path)]), path)

    def test_file_modes_and_removal_full(self):
        for e in (entry("docs/a.md", "D", new="000000"), entry("docs/a.md", new="120000"),
                  entry("docs/a.md", new="100755"), entry("docs/a.md", old="120000")):
            self.assertFalse(docs_only([e]))

    def test_release_artifact_steps_required_for_full_proof(self):
        pr, run, j = fixture()
        for missing in ("Verify unsigned release APK and checksum", "Upload unsigned release APK"):
            changed = copy.deepcopy(j)
            changed["steps"] = [s for s in changed["steps"] if s["name"] != missing]
            self.assertIsNone(proof(pr, run, changed))
            spr, srun, sj, commit = signing_fixture()
            sj["steps"] = [s for s in sj["steps"] if s["name"] != missing]
            self.assertFalse(signing_proof(spr, srun, sj, commit))

    def test_exact_full_and_docs_proof(self):
        pr, run, j = fixture()
        self.assertEqual(1, proof(pr, run, j))
        self.assertEqual(1, proof(pr, run, job("docs"), "docs"))
        self.assertIsNone(proof(pr, run, job("docs")))
        self.assertIsNone(proof(pr, run, job("full", "e" * 40)))

    def test_skipped_failed_or_duplicate_steps_never_prove(self):
        for name in COMMON_STEPS + FULL_STEPS + (marker("full", TREE),):
            j = job()
            next(s for s in j["steps"] if s["name"] == name)["conclusion"] = "skipped"
            self.assertFalse(succeeded_job(j, "full", TREE), name)
        j = job()
        j["steps"].append(copy.deepcopy(j["steps"][-1]))
        self.assertFalse(succeeded_job(j, "full", TREE))

    def test_wrong_run_and_stale_evidence(self):
        pr, run, j = fixture()
        for field, value in (("event", "push"), ("head_sha", "e" * 40),
                             ("conclusion", "failure"), ("path", "other.yml"), ("workflow_id", 0),
                             ("head_repository", {"full_name": "fork/project"}),
                             ("updated_at", "2026-11-20T00:00:00Z"),
                             ("updated_at", "2026-11-29T12:01:00Z")):
            wrong = dict(run, **{field: value})
            self.assertIsNone(proof(pr, wrong, j), field)

    def test_wrong_merge_base_and_fork_never_reuse(self):
        pr, run, j = fixture()
        for changes in ({"merge_commit_sha": "e" * 40}, {"merged_at": None},
                        {"base": dict(pr["base"], sha="e" * 40)},
                        {"head": dict(pr["head"], repo={"full_name": "fork/project"})}):
            self.assertIsNone(proof(dict(pr, **changes), run, j))

    def test_ambiguous_qualification_job_never_reused(self):
        pr, run, j = fixture()
        self.assertIsNone(proof(pr, run, j, jobs=[j, j]))

    def test_no_chained_reuse(self):
        pr, run, _ = fixture()
        self.assertIsNone(proof(pr, run, job("reuse")))


    def test_signing_accepts_merged_pr_without_run_association(self):
        pr, run, j, commit = signing_fixture()
        self.assertTrue(signing_proof(pr, run, j, commit))

    def test_signing_rejects_missing_ambiguous_or_wrong_pr(self):
        pr, run, j, commit = signing_fixture()
        self.assertFalse(signing_proof(pr, run, j, commit, pulls=[]))
        self.assertFalse(signing_proof(pr, run, j, commit, pulls=[pr, pr]))
        for wrong in (dict(pr, merged_at=None),
                      dict(pr, merge_commit_sha="e" * 40),
                      dict(pr, base=dict(pr["base"], sha="e" * 40)),
                      dict(pr, head=dict(pr["head"], sha="e" * 40)),
                      dict(pr, head=dict(pr["head"], repo={"full_name": "fork/project"}))):
            self.assertFalse(signing_proof(wrong, run, j, commit))

    def test_signing_rejects_bad_commit_and_tree(self):
        pr, run, j, commit = signing_fixture()
        for wrong in (dict(commit, parents=[]),
                      dict(commit, parents=[{"sha": BASE}, {"sha": HEAD}]),
                      dict(commit, tree={"sha": "e" * 40}),
                      dict(commit, sha="e" * 40)):
            self.assertFalse(signing_proof(pr, run, j, wrong))

    def test_signing_rejects_bad_run_identity_or_time(self):
        pr, run, j, commit = signing_fixture()
        for field, value in (("workflow_id", 0), ("id", 2), ("run_attempt", 0),
                             ("path", "other.yml"), ("status", "in_progress"),
                             ("conclusion", "failure"), ("head_sha", "e" * 40),
                             ("head_repository", {"full_name": "fork/project"}),
                             ("repository", {"full_name": "fork/project"}),
                             ("updated_at", "2026-11-20T00:00:00Z"),
                             ("updated_at", "2026-11-29T12:01:00Z")):
            self.assertFalse(signing_proof(pr, dict(run, **{field: value}), j, commit), field)

    def test_signing_rejects_reuse_docs_duplicate_or_skipped_steps(self):
        pr, run, j, commit = signing_fixture()
        for wrong in (job("docs"), job("reuse"), job("full", "e" * 40)):
            self.assertFalse(signing_proof(pr, run, wrong, commit))
        self.assertFalse(signing_proof(pr, run, j, commit, jobs=[j, j]))
        for name in COMMON_STEPS + FULL_STEPS:
            wrong = copy.deepcopy(j)
            next(s for s in wrong["steps"] if s["name"] == name)["conclusion"] = "skipped"
            self.assertFalse(signing_proof(pr, run, wrong, commit), name)

    def test_signing_accepts_full_main_run_not_reuse_or_other_branch(self):
        pr, run, j, commit = signing_fixture()
        run.update(event="push", head_sha=MERGE, head_branch="main")
        j["steps"][0]["conclusion"] = "skipped"  # PR-only continuity gate
        self.assertTrue(signing_proof(pr, run, j, commit))
        self.assertFalse(signing_proof(pr, dict(run, head_branch="develop"), j, commit))
        self.assertFalse(signing_proof(pr, dict(run, head_sha=HEAD), j, commit))
        self.assertFalse(signing_proof(pr, run, job("reuse"), commit))


class AutomaticSigningTests(unittest.TestCase):
    def check_source(self, mode="full", original_mode="full", changes=None, bad_step=None, wrong_marker=False):
        pr, original, _, commit = signing_fixture()
        trigger = dict(original, id=2, event="push", head_sha=MERGE, head_branch="main")
        trigger.update(changes or {})
        j = job()
        j["steps"][0]["conclusion"] = "skipped"
        if mode != "full":
            j["steps"][-1]["name"] = "Qualified reuse tree " + ("e" * 40 if wrong_marker else TREE)
            for step in j["steps"]:
                if step["name"] in FULL_STEPS:
                    step["conclusion"] = "skipped"
        if bad_step:
            next(s for s in j["steps"] if s["name"] == bad_step)["conclusion"] = "failure"
        def api(path):
            if path == "/actions/runs/2":
                return trigger
            if path == "/actions/runs/1":
                return original
            if path == "/actions/runs/2/attempts/2/jobs?per_page=100":
                return {"jobs": [j]}
            if path == "/actions/runs/1/attempts/2/jobs?per_page=100":
                return {"jobs": [job(original_mode)]}
            if path == f"/git/commits/{MERGE}":
                return commit
            if path == f"/commits/{MERGE}/pulls?per_page=20":
                return [pr]
            if path.startswith("/actions/workflows/"):
                return {"workflow_runs": [original]}
            if path == "/actions/runs/1/artifacts?per_page=100":
                return {"total_count": 3, "artifacts": live_artifacts()}
            raise AssertionError(path)
        return automatic_signing_source(api, REPO, MERGE, TREE, 2)

    def test_full_main_source(self):
        self.assertEqual(2, self.check_source())

    def test_reuse_resolves_original_full_and_docs_skip(self):
        self.assertEqual(1, self.check_source("reuse"))
        self.assertIsNone(self.check_source("reuse", "docs"))

    def test_untrusted_event_never_signs(self):
        for changes in ({"event": "pull_request"}, {"event": "schedule"},
                        {"head_branch": "develop"}, {"head_sha": HEAD},
                        {"conclusion": "failure"}, {"workflow_id": 0},
                        {"head_repository": {"full_name": "fork/project"}}):
            with self.assertRaises(ValueError):
                self.check_source(changes=changes)

    def test_missing_original_or_bad_step_fails(self):
        with self.assertRaises(ValueError):
            self.check_source("reuse", "reuse")
        with self.assertRaises(ValueError):
            self.check_source("reuse", bad_step="Plan qualification")
        with self.assertRaises(ValueError):
            self.check_source("reuse", wrong_marker=True)


class TargetedPostMergeTests(unittest.TestCase):
    def push_plan(self, delta, proof_id=1, ancestry=None, source=True, artifacts=True,
                  previous=True):
        event = {"ref": "refs/heads/main", "before": BASE, "after": MERGE}
        with patch("ci_qualification.git", return_value=(ancestry or MERGE+" "+BASE).encode()), \
             patch("ci_qualification.changes", return_value=delta), \
             patch("ci_qualification.reuse_proof", return_value=proof_id) as proof, \
             patch("ci_qualification.signing_source_proof", return_value=source) as signed, \
             patch("ci_qualification.reusable_artifacts", return_value=artifacts) as available, \
             patch("ci_qualification.predecessor_accepts", return_value=previous) as predecessor:
            result = plan("push", event, MERGE, TREE, REPO, lambda: object())
            return result, proof, signed, available, predecessor

    def test_exact_full_reuse_even_when_ci_changes(self):
        for path in (".github/workflows/sign-test-apk.yml", ".github/dependabot.yml",
                     ".github/workflows/android-bootstrap.yml",
                     ".github/scripts/ci_qualification.py",
                     ".github/scripts/test_ci_qualification.py",
                     ".github/scripts/audit-release-apk.sh",
                     ".github/scripts/install-host-tools.sh",
                     ".github/actions/new/action.yml", ".github/workflows/other.yml"):
            delta = [entry(path), entry("android-app/src/main/x.kt")]
            self.assertTrue(qualification_ci_changed(delta))
            result, proof, signed, available, predecessor = self.push_plan(delta)
            self.assertEqual("reuse", result[0], path)
            proof.assert_called_once()
            self.assertEqual("full", proof.call_args.args[-1])
            signed.assert_called_once()
            available.assert_called_once()
            predecessor.assert_called_once_with(BASE, MERGE, TREE, 1)

    def test_ordinary_code_reuses_without_previous_check(self):
        result, proof, signed, available, predecessor = self.push_plan([entry("code.kt")])
        self.assertEqual("reuse", result[0])
        proof.assert_called_once()
        signed.assert_called_once()
        available.assert_called_once()
        predecessor.assert_not_called()

    def test_ci_file_modes_and_deletion_require_independent_proof(self):
        path = ".github/workflows/sign-test-apk.yml"
        for e in (entry(path, "D", new="000000"),
                  entry(path, new="120000"), entry(path, new="100755"),
                  entry(path, old="120000"), entry(path, "T"),
                  entry(path, "A", "000000")):
            self.assertTrue(qualification_ci_changed([e]))
            result, _, _, _, predecessor = self.push_plan([e], previous=False)
            self.assertEqual("blocked", result[0])
            self.assertIn("Previous protected", result[1])
            predecessor.assert_called_once()

    def test_reuse_requires_proof_and_single_parent(self):
        delta = [entry(".github/workflows/sign-test-apk.yml")]
        result, _, signed, available, predecessor = self.push_plan(delta, proof_id=None)
        self.assertEqual("blocked", result[0])
        signed.assert_not_called()
        available.assert_not_called()
        predecessor.assert_not_called()
        result, proof, _, _, _ = self.push_plan(delta, ancestry=MERGE+" "+BASE+" "+HEAD)
        self.assertEqual("blocked", result[0])
        proof.assert_not_called()

    def test_bad_source_or_missing_artifact_blocks_without_build(self):
        delta = [entry(".github/scripts/audit-release-apk.sh")]
        for kw, reason in (({"source": False}, "signing-proof"),
                           ({"artifacts": False}, "artifacts"),
                           ({"previous": False}, "Previous protected")):
            result, _, _, _, _ = self.push_plan(delta, **kw)
            self.assertEqual("blocked", result[0])
            self.assertIn(reason, result[1])

    def test_docs_reuses_without_artifacts_or_predecessor(self):
        result, proof, signed, available, predecessor = self.push_plan([entry("README.md")])
        self.assertEqual("reuse", result[0])
        self.assertEqual("docs", proof.call_args.args[-1])
        signed.assert_not_called()
        available.assert_not_called()
        predecessor.assert_not_called()

    def test_manual_schedule_blocked_and_pr_never_uses_push_reuse(self):
        for event in ("workflow_dispatch", "schedule"):
            self.assertEqual("blocked", plan(event, {}, MERGE, TREE, REPO, lambda: None)[0])
        event = {"pull_request": {"base": {"sha": BASE}, "head": {"sha": HEAD}}}
        with patch("ci_qualification.oid", side_effect=[BASE, HEAD]), \
             patch("ci_qualification.changes", return_value=[entry(".github/scripts/ci_qualification.py")]), \
             patch("ci_qualification.reuse_proof") as proof:
            self.assertEqual("full", plan("pull_request", event, MERGE, TREE, REPO, lambda: None)[0])
            proof.assert_not_called()


class NoDuplicateCompilationTests(unittest.TestCase):
    def test_pr_reruns_and_invalid_ancestry_block(self):
        event = {"pull_request": {"base": {"sha": BASE}, "head": {"sha": HEAD}}}
        with patch("ci_qualification.oid") as git_oid:
            for attempt in (0, 2, 3, "1", True):
                self.assertEqual("blocked", plan("pull_request", event, MERGE, TREE, REPO,
                                                lambda: None, attempt=attempt)[0])
            git_oid.assert_not_called()
        with patch("ci_qualification.oid", side_effect=[HEAD, BASE]):
            self.assertEqual("blocked", plan("pull_request", event, MERGE, TREE, REPO, lambda: None)[0])

    def test_non_main_push_and_bad_main_range_block(self):
        for event in ({"ref": "refs/heads/develop"}, {"ref": "refs/heads/ci/android-bootstrap"},
                      {"ref": "refs/heads/main", "before": BASE, "after": HEAD},
                      {"ref": "refs/heads/main", "before": "0", "after": MERGE}):
            self.assertEqual("blocked", plan("push", event, MERGE, TREE, REPO, lambda: None)[0])

    def test_planner_exception_records_block_and_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "event").write_text("{}")
            env = {"GITHUB_EVENT_NAME": "push", "GITHUB_EVENT_PATH": str(root / "event"),
                   "GITHUB_REPOSITORY": REPO, "GITHUB_RUN_ATTEMPT": "1",
                   "GITHUB_OUTPUT": str(root / "out"), "GITHUB_STEP_SUMMARY": str(root / "summary")}
            with patch.dict(os.environ, env), patch("ci_qualification.oid", side_effect=[MERGE, TREE]), \
                 patch("ci_qualification.plan", side_effect=RuntimeError("secret details")):
                with self.assertRaisesRegex(SystemExit, "Qualification blocked"):
                    main()
            self.assertIn("mode=blocked", (root / "out").read_text())
            self.assertIn("RuntimeError", (root / "summary").read_text())
            self.assertNotIn("secret details", (root / "summary").read_text())

    def test_workflow_expensive_steps_require_first_attempt_pr(self):
        workflow = (Path(__file__).resolve().parents[1] / "workflows" / "android-bootstrap.yml").read_text()
        header = workflow.split("permissions:", 1)[0]
        self.assertNotIn("schedule:", header)
        self.assertNotIn("workflow_dispatch:", header)
        self.assertIn("branches: [main]", header)
        self.assertIn("types: [opened, synchronize]", header)
        guard = "github.event_name == 'pull_request' && github.run_attempt == 1 && steps.plan.outputs.mode == 'full'"
        for name in FULL_STEPS:
            block = workflow.split("      - name: " + name + "\n", 1)[1].split("      - name:", 1)[0]
            self.assertTrue(any(line.strip() in ("if: " + guard, "if: always() && " + guard)
                                for line in block.splitlines()), name)
        for line in workflow.splitlines():
            if line.strip().startswith("if:") and "mode == 'full'" in line:
                self.assertIn(guard, line)


class ArtifactAndPredecessorTests(unittest.TestCase):
    def test_available_older_original_is_selected_instead_of_rebuilding(self):
        pr, run, j = fixture()
        newer = dict(run, id=2)
        def api(path):
            if path.startswith("/commits/"):
                return [pr]
            if path.startswith("/actions/workflows/"):
                return {"workflow_runs": [newer, run]}
            if path.endswith("/jobs?per_page=100"):
                return {"jobs": [j]}
            if path == "/actions/runs/2/artifacts?per_page=100":
                return {"total_count": 0, "artifacts": []}
            if path == "/actions/runs/1/artifacts?per_page=100":
                return {"total_count": 3, "artifacts": live_artifacts()}
            raise AssertionError(path)
        self.assertEqual(1, reuse_proof(api, REPO, MERGE, BASE, TREE, "full", available=True))

    def test_real_git_predecessor_subprocess_not_worktree(self):
        with tempfile.TemporaryDirectory() as directory:
            def cmd(*args):
                return subprocess.check_output(["git", "-C", directory, *args],
                                               stderr=subprocess.DEVNULL).decode().strip()
            cmd("init", "-q")
            cmd("config", "user.email", "fixture@example.invalid")
            cmd("config", "user.name", "Fixture")
            policy = Path(directory) / ".github/scripts/ci_qualification.py"
            policy.parent.mkdir(parents=True)
            policy.write_text("import sys\nraise SystemExit(0 if sys.argv[1:] == "
                              + repr(["--verify-signing-source", MERGE, TREE, "1"]) + " else 1)\n")
            cmd("add", ".")
            cmd("commit", "-qm", "protected predecessor")
            before = cmd("rev-parse", "HEAD")
            policy.write_text("raise SystemExit(1)\n")
            cmd("add", ".")
            cmd("commit", "-qm", "changed policy")
            changed = cmd("rev-parse", "HEAD")
            cwd = os.getcwd()
            try:
                os.chdir(directory)
                self.assertTrue(predecessor_accepts(before, MERGE, TREE, 1))
                self.assertFalse(predecessor_accepts(changed, MERGE, TREE, 1))
                self.assertFalse(predecessor_accepts(before, MERGE, TREE, 2))
            finally:
                os.chdir(cwd)

    def test_artifacts_must_be_unique_live_and_digest_bound(self):
        now = dt.datetime(2026, 11, 30, tzinfo=dt.timezone.utc)
        valid = [dict(id=i, name=n, size_in_bytes=10, expired=False,
                      digest="sha256:"+"a"*64, expires_at="2026-12-03T00:00:00Z")
                 for i,n in enumerate(("tangkey-bootstrap-debug",
                    "tangkey-qualified-release-unsigned", "tangkey-release-audit"), 1)]
        def check(items, total=None):
            def api(path):
                self.assertEqual("/actions/runs/1/artifacts?per_page=100", path)
                return dict(artifacts=items, total_count=len(items) if total is None else total)
            return reusable_artifacts(api, 1, now)
        self.assertTrue(check(valid))
        self.assertFalse(check(valid[:-1]))
        self.assertFalse(check(valid+[valid[0]]))
        self.assertFalse(check(valid, total=4))
        for change in (dict(expired=True), dict(expires_at="2026-11-29T00:00:00Z"),
                       dict(digest=None), dict(digest="sha256:bad"), dict(size_in_bytes=0),
                       dict(id=2), dict(id=True)):
            self.assertFalse(check([dict(valid[0], **change), *valid[1:]]))

    def test_predecessor_is_actual_tracked_source_and_failure_denies(self):
        entry = ("100644 blob "+"e"*40+"\t.github/scripts/ci_qualification.py\n").encode()
        with patch("ci_qualification.git", side_effect=[entry, b"print('old')"]) as read, \
             patch("ci_qualification.subprocess.run") as execute:
            def invoke(args, **kw):
                self.assertEqual(Path(args[2]).read_bytes(), b"print('old')")
                self.assertEqual(args[1], "-I")
                self.assertEqual(args[3:], ["--verify-signing-source", MERGE, TREE, "1"])
                self.assertEqual(kw["timeout"], 90)
                return type("Result", (), {"returncode": 0})()
            execute.side_effect = invoke
            self.assertTrue(predecessor_accepts(BASE, MERGE, TREE, 1))
            self.assertEqual(read.call_args_list[1].args, ("show", BASE+":.github/scripts/ci_qualification.py"))
        with patch("ci_qualification.git", return_value=b"120000 blob "+b"e"*40+b"\t.github/scripts/ci_qualification.py\n"), \
             patch("ci_qualification.subprocess.run") as execute:
            self.assertFalse(predecessor_accepts(BASE, MERGE, TREE, 1))
            execute.assert_not_called()
        with patch("ci_qualification.git", side_effect=[entry, b"raise SystemExit(1)"]), \
             patch("ci_qualification.subprocess.run", return_value=type("Result", (), {"returncode": 1})()):
            self.assertFalse(predecessor_accepts(BASE, MERGE, TREE, 1))


if __name__ == "__main__":
    unittest.main(verbosity=2)
