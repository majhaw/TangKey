# SPDX-License-Identifier: GPL-3.0-only
import importlib.util
import json
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("physical_smoke", Path(__file__).with_name("physical-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
THP = "A" * 43
CFG = {"url": "http://192.168.1.2:9090", "thp": THP}


def copied(cfg):
    return "clevis encrypt tang '" + json.dumps(cfg) + "'"


class PhysicalSmokeTest(unittest.TestCase):
    def test_exact_command(self):
        self.assertEqual(json.loads(smoke.configuration(copied(CFG))), CFG)

    def test_invalid_inputs(self):
        for url in ("http://127.0.0.1:9090", "https://192.168.1.2:9090",
                    "http://192.168.1.2:09090", "http://192.168.1.2:9090/"):
            with self.assertRaises(ValueError):
                smoke.configuration(copied({**CFG, "url": url}))
        for value in (copied(CFG) + "; echo unwanted", "clevis luks bind",
                      copied({**CFG, "thp": "A" * 42 + "B"}),
                      "clevis encrypt tang '{}'", "clevis encrypt tang '{\"thp\":\"x\",\"thp\":\"y\"}'"):
            with self.assertRaises(ValueError):
                smoke.configuration(value)

    def test_duration_and_exact_plaintext(self):
        tick = [0]
        calls = []
        def run(args, data):
            calls.append((args, data))
            return ("ok", b"jwe") if args[0] == "encrypt" else ("ok", smoke.PAYLOAD)
        result = smoke.observe("config", 10, 5, run=run, clock=lambda: tick[0],
                               sleep=lambda delay: tick.__setitem__(0, tick[0] + delay))
        self.assertEqual(result["status"], "PASS")
        self.assertEqual(result["successfulDecryptions"], 3)
        self.assertEqual(result["elapsedSeconds"], 10)
        self.assertEqual(calls[0][0], ["encrypt", "tang", "config"])
        self.assertTrue(all(c == (["decrypt"], b"jwe") for c in calls[1:]))

    def test_failure_not_retried(self):
        for response, reason in [(("timeout", b""), "recovery-timeout"),
                                 (("ok", b"wrong"), "plaintext-mismatch")]:
            calls = []
            def run(args, data):
                calls.append(args)
                return ("ok", b"jwe") if args[0] == "encrypt" else response
            result = smoke.observe("config", 10, 5, run=run, clock=lambda: 0,
                                   sleep=lambda _: self.fail("Failure must not be retried"))
            self.assertEqual(result["status"], "FAIL")
            self.assertEqual(result["reason"], reason)
            self.assertEqual(len(calls), 2)

    def test_enrollment_failure_and_bounds(self):
        result = smoke.observe("config", 10, 5, run=lambda *_: ("client-error", b""))
        self.assertEqual(result["reason"], "enrollment-client-error")
        with self.assertRaises(ValueError):
            smoke.observe("config", 9, 5, run=lambda *_: self.fail("Invalid bounds"))


if __name__ == "__main__":
    unittest.main()
