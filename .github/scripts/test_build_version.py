#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import unittest
import re
import subprocess
from pathlib import Path
from build_version import BASE, WORKFLOW_ID, WORKFLOW_PATH, REPO, MAX_CODE, OFFSET, FLOOR, version, from_env, from_run, verify_manifest

class BuildVersionTests(unittest.TestCase):
    def env(self):
        return {"GITHUB_ACTIONS": "true", "GITHUB_REPOSITORY": REPO, "GITHUB_WORKFLOW_REF": f"{REPO}/{WORKFLOW_PATH}@refs/pull/42/merge",
                "GITHUB_RUN_ATTEMPT": "1", "GITHUB_EVENT_NAME": "pull_request", "GITHUB_RUN_NUMBER": "160"}

    def test_increasing_and_local(self):
        self.assertEqual((1060, BASE + ".1060"), version(160))
        self.assertGreater(version(161)[0], version(160)[0])
        self.assertEqual((900, BASE + ".local"), from_env({}))

    def test_delivered_floor(self):
        self.assertEqual(1059, FLOOR)
        for previous in (1, 100, 137, 138, 139, 140, 141, 142, 143, 144, 145, 146, 147, 148, 149, 150, 151, 152, 153, 154, 155, 156, 157, 158, 159):
            with self.subTest(previous=previous), self.assertRaises(ValueError):
                version(previous)
        env = self.env()
        env["GITHUB_RUN_NUMBER"] = "159"
        with self.assertRaises(ValueError):
            from_env(env)
        self.assertEqual(FLOOR + 1, version(160)[0])

    def test_invalid_and_overflow(self):
        for x in ("0", "-1", "01", "", "1.5", True, MAX_CODE - OFFSET + 1):
            with self.subTest(x=x), self.assertRaises(ValueError):
                version(x)
        self.assertEqual(MAX_CODE, version(MAX_CODE - OFFSET)[0])

    def test_ci_context_and_retry(self):
        env = self.env()
        self.assertEqual(version(160), from_env(env))
        for key, value in (("GITHUB_RUN_ATTEMPT","2"),("GITHUB_EVENT_NAME","push"),("GITHUB_WORKFLOW_REF","other"),("GITHUB_REPOSITORY","other"),("GITHUB_RUN_NUMBER","")):
            with self.subTest(key=key), self.assertRaises(ValueError):
                from_env(env | {key:value})

    def test_source_run_namespace(self):
        run = {"workflow_id":WORKFLOW_ID,"path":WORKFLOW_PATH,"run_attempt":1,"event":"pull_request","head_repository":{"full_name":REPO},"run_number":160}
        self.assertEqual(version(160), from_run(run))
        for key,value in (("workflow_id",1),("path","other"),("run_attempt",2),("event","push"),("head_repository",{}),("run_number",159)):
            with self.subTest(key=key), self.assertRaises(ValueError):
                from_run(run | {key:value})

    def test_actual_manifest(self):
        expected = version(160)
        debug = "package: name='io.github.majhaw.tangkey.debug' versionCode='1060' versionName='1.0.0-rc.7.1060-debug' platformBuildVersionName='16'"
        release = "package: name='io.github.majhaw.tangkey' versionCode='1060' versionName='1.0.0-rc.7.1060'"
        verify_manifest(debug, "debug", expected)
        verify_manifest(release, "release", expected)
        for bad_name in ("1.0.0", "1.0.0-rc.7.local", "1.0.0-rc.1.1060", "1.0.0-rc.2.1060", "1.0.0-rc.3.1060", "1.0.0-rc.4.1060", "1.0.0-rc.5.1060", "1.0.0-rc.6.1060", "0.9.0-dev.1060", "1.0.0-rc.7.1061"):
            with self.subTest(bad_name=bad_name), self.assertRaises(ValueError):
                verify_manifest(release.replace("1.0.0-rc.7.1060", bad_name), "release", expected)
        with self.assertRaises(ValueError):
            verify_manifest(release, "production", expected)
        for bad in (debug.replace("1060","900"),debug.replace("-debug",""),debug.replace("1.0.0-rc.7", "0.9.0-dev"),debug+"\n"+debug,""):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                verify_manifest(bad, "debug", expected)
        with self.assertRaises(ValueError):
            verify_manifest(debug,"release",expected)

    def test_independent_signer_gate_matches_qualified_namespace(self):
        # Exercise the literal independent guard in the actual workflow;
        # do not derive its allowlist from the build version policy.
        workflow = (Path(__file__).resolve().parents[1] / "workflows/sign-test-apk.yml").read_text()
        guards = [line.strip() for line in workflow.splitlines()
                  if 'grep -E "' in line and "versionName=" in line]
        self.assertEqual(1, len(guards))
        match = re.fullmatch(r'grep -E "([^"]+)" "\$RUNNER_TEMP/release-badging.txt"', guards[0])
        self.assertIsNotNone(match)
        pattern = match.group(1)
        code, expected = version(160)
        for label, allowed in ((expected, True), ("1.0.0", False),
                ("1.0.0-rc.7.local", False), ("1.0.0-rc.1.1060", False), ("1.0.0-rc.2.1060", False), ("1.0.0-rc.3.1060", False), ("1.0.0-rc.4.1060", False), ("1.0.0-rc.5.1060", False), ("1.0.0-rc.6.1060", False),
                ("0.9.0-dev.1044", False), (expected + "-debug", False),
                ("1.0.0-rc.7.0", False), ("1.0.0-rc.7.01056", False)):
            with self.subTest(label=label):
                line = f"package: name='io.github.majhaw.tangkey' versionCode='{code}' versionName='{label}'\n"
                result = subprocess.run(["grep", "-Eq", pattern], input=line, text=True)
                self.assertEqual(0 if allowed else 1, result.returncode)

if __name__ == "__main__":
    unittest.main()
