#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import warnings
import zipfile
from build_provenance import ASSET, metadata, verify_apk


class BuildProvenanceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.repo = self.root / "source"
        self.repo.mkdir()
        self.git("init", "-q")
        self.git("config", "user.name", "Synthetic")
        self.git("config", "user.email", "synthetic@example.invalid")
        (self.repo / "source.txt").write_text("one")
        self.git("add", "source.txt")
        self.git("commit", "-qm", "Synthetic source")
        self.commit = self.git("rev-parse", "HEAD")
        self.tree = self.git("rev-parse", "HEAD^{tree}")
        self.env = {"GITHUB_ACTIONS": "true", "GITHUB_SHA": self.commit,
                    "GITHUB_RUN_ID": "123", "GITHUB_RUN_ATTEMPT": "1"}

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.repo), *args],
                                       text=True, stderr=subprocess.DEVNULL).strip()

    def test_exact_ci_identity_is_stable(self):
        with patch.dict(os.environ, self.env):
            expected = {"format": 1, "checkoutCommit": self.commit, "sourceTree": self.tree,
                        "sourceState": "tracked-clean", "buildId": "github:123:1"}
            self.assertEqual(expected, metadata(self.repo))
            self.assertEqual(expected, metadata(self.repo))

    def test_ci_rejects_dirty_source_and_bad_run_or_checkout(self):
        for changed in ({"GITHUB_SHA": "0"*40}, {"GITHUB_RUN_ID": "x"},
                        {"GITHUB_RUN_ATTEMPT": "0"}):
            with patch.dict(os.environ, self.env | changed):
                with self.assertRaises(ValueError):
                    metadata(self.repo)
        (self.repo / "source.txt").write_text("modified")
        with patch.dict(os.environ, self.env):
            with self.assertRaises(ValueError):
                metadata(self.repo)

    def test_local_dirty_or_unknown_are_explicit_and_unique(self):
        (self.repo / "source.txt").write_text("modified")
        with patch.dict(os.environ, {"GITHUB_ACTIONS": "false"}):
            a, b = metadata(self.repo), metadata(self.repo)
            self.assertEqual("tracked-dirty", a["sourceState"])
            self.assertNotEqual(a["buildId"], b["buildId"])
            self.assertTrue(a["buildId"].startswith("local:"))
            unknown = metadata(self.root)
            self.assertEqual(("unknown", "unknown", "unknown"),
                             (unknown["checkoutCommit"], unknown["sourceTree"], unknown["sourceState"]))

    def test_packaged_bytes_and_unique_entry_are_required(self):
        with patch.dict(os.environ, self.env):
            assets = self.root / "assets"
            file = assets / ASSET
            file.parent.mkdir(parents=True)
            data = json.dumps(metadata(self.repo)).encode()
            file.write_bytes(data)
            apk = self.root / "test.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("assets/" + ASSET, data)
            verify_apk(self.repo, assets, apk)
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("assets/" + ASSET, data + b" ")
            with self.assertRaisesRegex(ValueError, "Packaged"):
                verify_apk(self.repo, assets, apk)
            with warnings.catch_warnings(), zipfile.ZipFile(apk, "w") as archive:
                warnings.simplefilter("ignore", UserWarning)
                archive.writestr("assets/" + ASSET, data)
                archive.writestr("assets/" + ASSET, data)
            with self.assertRaisesRegex(ValueError, "Packaged"):
                verify_apk(self.repo, assets, apk)
            file.write_text("{}")
            with self.assertRaisesRegex(ValueError, "Generated"):
                verify_apk(self.repo, assets, apk)


if __name__ == "__main__":
    unittest.main()
