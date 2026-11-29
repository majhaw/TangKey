#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import copy
import unittest
from ci_qualification import docs_only, marker, succeeded_job, reuse_proof, COMMON_STEPS, FULL_STEPS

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


if __name__ == "__main__":
    unittest.main(verbosity=2)
