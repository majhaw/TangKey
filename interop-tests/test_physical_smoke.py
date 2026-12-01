# SPDX-License-Identifier: GPL-3.0-only
import importlib.util
import io
import json
import unittest
from contextlib import redirect_stderr
from unittest.mock import patch
from pathlib import Path

spec = importlib.util.spec_from_file_location("physical_smoke", Path(__file__).with_name("physical-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
THP = "A" * 43
CFG = {"url": "http://192.168.1.2:9090", "thp": THP}


def copied(cfg):
    return "clevis encrypt tang '" + json.dumps(cfg) + "'"


class PhysicalSmokeTest(unittest.TestCase):
    def test_environment_command_required_without_prompt(self):
        with patch("builtins.input", side_effect=AssertionError("Must not prompt for Clevis command")):
            self.assertEqual(json.loads(smoke.read_configuration(
                {smoke.CLEVIS_COMMAND_ENV: copied(CFG)})), CFG)
            for env in ({}, {smoke.CLEVIS_COMMAND_ENV: ""},
                        {smoke.CLEVIS_COMMAND_ENV: "not a command"},
                        {smoke.CLEVIS_COMMAND_ENV: copied(CFG) + "; echo unwanted"}):
                with self.assertRaisesRegex(ValueError, "Invalid or missing TANGKEY_CLEVIS_COMMAND"):
                    smoke.read_configuration(env)

    def test_preflight_distinguishes_luks_subcommands(self):
        present = set(smoke.SMOKE_TOOLS + ("cryptsetup", "curl", "timeout"))
        which = lambda name: "/usr/bin/" + name if name in present else None
        self.assertEqual(smoke.missing_tools(False, which=which), [])
        self.assertEqual(smoke.missing_tools(True, which=which),
                         ["clevis-luks-bind", "clevis-luks-pass"])
        self.assertEqual(smoke.missing_tools(True, which=lambda name: "/bin/" + name), [])

    def test_sanitized_client_error_does_not_log_command_or_output(self):
        stderr = io.StringIO()
        with patch.object(smoke.subprocess, "run", return_value=smoke.subprocess.CompletedProcess(
                ["clevis"], 2, b"secret stdout", b"secret stderr")), redirect_stderr(stderr):
            self.assertEqual(smoke.clevis(["encrypt", "tang", "secret config"], b"payload"),
                             ("client-error", b""))
        self.assertIn("exit 2", stderr.getvalue())
        self.assertNotIn("secret", stderr.getvalue())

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


class DisposableImageTest(unittest.TestCase):
    def simulate(self, *, curl_status=7, offline_status=1, offline_output=b"",
                 online_failure=False, replace_file=False, bind_status=None):
        calls, pauses, paths = [], [], []
        def run(args, data):
            calls.append((args, data))
            if args[:2] == ["cryptsetup", "luksFormat"]:
                volume = Path(args[-1])
                paths.append(volume)
                self.assertEqual(volume.name, "volume.img")
                self.assertTrue(volume.is_file() and not volume.is_symlink())
                self.assertEqual(volume.stat().st_size, smoke.IMAGE_SIZE)
                self.assertEqual(volume.stat().st_mode & 0o077, 0)
                self.assertNotIn("/dev/", str(volume))
                if replace_file:
                    volume.unlink()
                    volume.symlink_to("/dev/null")
                return 0, b""
            if args[:3] == ["clevis", "luks", "bind"]:
                self.assertNotIn("-y", args)
                self.assertEqual(json.loads(args[-1]), CFG)
                return (bind_status if bind_status is not None else (1 if online_failure else 0)), b""
            if args[0] == "curl":
                return curl_status, b""
            if args[:3] == ["clevis", "luks", "pass"]:
                return ((offline_status, offline_output) if len(pauses) == 1 else (0, b"synthetic-recovered"))
            if args[:2] == ["cryptsetup", "open"]:
                self.assertIn("--test-passphrase", args)
                if args[args.index("--key-slot") + 1] == "1":
                    self.assertEqual(data, b"synthetic-recovered")
            return 0, b""
        result = smoke.image_observe(json.dumps(CFG), run=run, pause=pauses.append)
        self.assertTrue(all(not path.parent.exists() for path in paths))
        self.assertFalse(result["actualBootTest"])
        return result, calls, pauses

    def test_complete_image_sequence(self):
        result, calls, pauses = self.simulate()
        self.assertEqual(result["status"], "PASS")
        self.assertEqual(len(result["completed"]), 4)
        self.assertEqual(len(pauses), 2)
        self.assertEqual(sum(a[:2] == ["cryptsetup", "luksFormat"] for a, _ in calls), 1)
        self.assertEqual(sum(a[:3] == ["clevis", "luks", "pass"] for a, _ in calls), 3)

    def test_offline_response_and_timeout_not_pass(self):
        for status, expected in ((0, "FAIL"), (28, "INCONCLUSIVE")):
            result, _, pauses = self.simulate(curl_status=status)
            self.assertEqual(result["status"], expected)
            self.assertEqual(len(pauses), 1)

    def test_offline_key_and_timeout_not_pass(self):
        for status, output, expected in ((0, b"key", "FAIL"), (1, b"key", "FAIL"),
                                         (124, b"", "INCONCLUSIVE")):
            result, _, pauses = self.simulate(offline_status=status, offline_output=output)
            self.assertEqual(result["status"], expected)
            self.assertEqual(len(pauses), 1)

    def test_bind_exit_code_and_progress_are_sanitized(self):
        stderr = io.StringIO()
        with redirect_stderr(stderr):
            result, _, pauses = self.simulate(bind_status=2)
        self.assertEqual(result["status"], "INCONCLUSIVE")
        self.assertEqual(result["reason"], "pinned-bind")
        self.assertEqual(result["exitCode"], 2)
        self.assertEqual(result["completed"], ["initial-fallback"])
        self.assertFalse(pauses)
        self.assertIn("pinned-bind", stderr.getvalue())
        self.assertIn("clevis-luks", stderr.getvalue())
        self.assertNotIn(CFG["url"], stderr.getvalue())
        self.assertNotIn(CFG["thp"], stderr.getvalue())

    def test_failures_stop_without_retry(self):
        result, calls, pauses = self.simulate(online_failure=True)
        self.assertEqual(result["status"], "FAIL")
        self.assertFalse(pauses)
        self.assertEqual(sum(a[:3] == ["clevis", "luks", "bind"] for a, _ in calls), 1)
        result, calls, pauses = self.simulate(replace_file=True)
        self.assertEqual(result["status"], "INCONCLUSIVE")
        self.assertEqual(len(calls), 1)
        self.assertFalse(pauses)


if __name__ == "__main__":
    unittest.main()
