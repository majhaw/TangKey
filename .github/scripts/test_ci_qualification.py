#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import copy
import unittest
from ci_qualification import docs_only, marker, succeeded_job, reuse_proof, signing_source_proof, automatic_signing_source, COMMON_STEPS, FULL_STEPS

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
           "updated_at": "2026-11-29T11:59:00Z", "id": 1, "run_attempt": 2}
    return pr, run, job()


def proof(pr, run, j, mode="full"):
    def api(path):
        if path.startswith("/commits/"):
            return [pr]
        if path.startswith("/actions/workflows/"):
            return {"workflow_runs": [run]}
        if path == "/actions/runs/1/attempts/2/jobs?per_page=100":
            return {"jobs": [j]}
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
                             ("conclusion", "failure"), ("path", "other.yml"),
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
    def check_source(self, mode="full", original_mode="full", changes=None, bad_step=None):
        pr, original, _, commit = signing_fixture()
        trigger = dict(original, id=2, event="push", head_sha=MERGE, head_branch="main")
        trigger.update(changes or {})
        j = job()
        j["steps"][0]["conclusion"] = "skipped"
        if mode != "full":
            j["steps"][-1]["name"] = "Qualified reuse tree " + TREE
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


if __name__ == "__main__":
    unittest.main(verbosity=2)
