#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import unittest
from build_version import BASE, WORKFLOW_ID, WORKFLOW_PATH, REPO, MAX_CODE, OFFSET, FLOOR, version, from_env, from_run, verify_manifest

class BuildVersionTests(unittest.TestCase):
    def env(self):
        return {"GITHUB_ACTIONS": "true", "GITHUB_REPOSITORY": REPO, "GITHUB_WORKFLOW_REF": f"{REPO}/{WORKFLOW_PATH}@refs/pull/42/merge",
                "GITHUB_RUN_ATTEMPT": "1", "GITHUB_EVENT_NAME": "pull_request", "GITHUB_RUN_NUMBER": "138"}

    def test_increasing_and_local(self):
        self.assertEqual((1038, BASE + ".1038"), version(138))
        self.assertGreater(version(139)[0], version(138)[0])
        self.assertEqual((900, BASE + ".local"), from_env({}))

    def test_delivered_floor(self):
        self.assertEqual(1037, FLOOR)
        for previous in (1, 100, 137):
            with self.subTest(previous=previous), self.assertRaises(ValueError):
                version(previous)
        env = self.env()
        env["GITHUB_RUN_NUMBER"] = "137"
        with self.assertRaises(ValueError):
            from_env(env)
        self.assertEqual(FLOOR + 1, version(138)[0])

    def test_invalid_and_overflow(self):
        for x in ("0", "-1", "01", "", "1.5", True, MAX_CODE - OFFSET + 1):
            with self.subTest(x=x), self.assertRaises(ValueError):
                version(x)
        self.assertEqual(MAX_CODE, version(MAX_CODE - OFFSET)[0])

    def test_ci_context_and_retry(self):
        env = self.env()
        self.assertEqual(version(138), from_env(env))
        for key, value in (("GITHUB_RUN_ATTEMPT","2"),("GITHUB_EVENT_NAME","push"),("GITHUB_WORKFLOW_REF","other"),("GITHUB_REPOSITORY","other"),("GITHUB_RUN_NUMBER","")):
            with self.subTest(key=key), self.assertRaises(ValueError):
                from_env(env | {key:value})

    def test_source_run_namespace(self):
        run = {"workflow_id":WORKFLOW_ID,"path":WORKFLOW_PATH,"run_attempt":1,"event":"pull_request","head_repository":{"full_name":REPO},"run_number":138}
        self.assertEqual(version(138), from_run(run))
        for key,value in (("workflow_id",1),("path","other"),("run_attempt",2),("event","push"),("head_repository",{})):
            with self.subTest(key=key), self.assertRaises(ValueError):
                from_run(run | {key:value})

    def test_actual_manifest(self):
        expected = version(138)
        debug = "package: name='io.github.majhaw.tangkey.debug' versionCode='1038' versionName='0.9.0-dev.1038-debug' platformBuildVersionName='16'"
        release = "package: name='io.github.majhaw.tangkey' versionCode='1038' versionName='0.9.0-dev.1038'"
        verify_manifest(debug, "debug", expected)
        verify_manifest(release, "release", expected)
        for bad in (debug.replace("1038","900"),debug.replace("-debug",""),debug+"\n"+debug,""):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                verify_manifest(bad, "debug", expected)
        with self.assertRaises(ValueError):
            verify_manifest(debug,"release",expected)

if __name__ == "__main__":
    unittest.main()
