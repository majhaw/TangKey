#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Run bounded disposable Clevis exchanges on a real, approved private LAN.

Paste only the exact Copy Clevis command from TangKey. Parse it as data,
never execute it as shell code. Default: no disks or file writes. Optional
--luks-image creates only a new temporary regular file, never a device. No root
or automatic phone control.
"""
import argparse
import base64
import ipaddress
import os
import secrets
import shutil
import stat
import tempfile
from pathlib import Path
import json
import re
import shlex
import subprocess
import sys
import time

CLEVIS_COMMAND_ENV = "TANGKEY_CLEVIS_COMMAND"
SMOKE_TOOLS = ("clevis", "clevis-encrypt-tang", "clevis-decrypt")
IMAGE_TOOLS = SMOKE_TOOLS + ("clevis-luks-bind", "clevis-luks-pass", "cryptsetup", "curl", "timeout")


def progress(message):
    # Only caller-owned fixed labels and numeric status/counts. Never echo argv,
    # raw subprocess output, pinned configuration, JWE or key bytes.
    print(message, file=sys.stderr, flush=True)


def missing_tools(image, *, which=shutil.which):
    return [tool for tool in (IMAGE_TOOLS if image else SMOKE_TOOLS) if which(tool) is None]


def read_configuration(environ=None, *, prompt=input):
    environ = os.environ if environ is None else environ
    if CLEVIS_COMMAND_ENV in environ:
        try:
            return configuration(environ[CLEVIS_COMMAND_ENV])
        except ValueError:
            raise ValueError("Invalid TANGKEY_CLEVIS_COMMAND") from None
    return configuration(prompt("Paste TangKey Copy Clevis command: "))


PAYLOAD = b"TangKey disposable physical smoke test"
PRIVATE = tuple(ipaddress.IPv4Network(n) for n in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16"))


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate configuration member")
        result[key] = value
    return result


def configuration(line):
    if len(line) > 1024:
        raise ValueError("Invalid copied command length")
    parts = shlex.split(line)
    if len(parts) != 4 or parts[:3] != ["clevis", "encrypt", "tang"]:
        raise ValueError("Expected the Copy Clevis command, not a binding command")
    value = json.loads(parts[3], object_pairs_hook=unique_object)
    if not isinstance(value, dict) or set(value) != {"url", "thp"}:
        raise ValueError("Expected exactly URL and pinned thumbprint")
    if not isinstance(value["url"], str) or not isinstance(value["thp"], str):
        raise ValueError("Invalid configuration types")
    match = re.fullmatch(r"http://([0-9.]+):([0-9]{1,5})", value["url"])
    if not match:
        raise ValueError("Expected exact private IPv4 endpoint")
    address = ipaddress.IPv4Address(match[1])
    port = int(match[2])
    if not any(address in network for network in PRIVATE) or not 1024 <= port <= 65535 or str(port) != match[2]:
        raise ValueError("Invalid private endpoint or port")
    thp = value["thp"]
    if not re.fullmatch(r"[A-Za-z0-9_-]{43}", thp):
        raise ValueError("Invalid SHA-256 thumbprint")
    raw = base64.urlsafe_b64decode(thp + "=")
    if len(raw) != 32 or base64.urlsafe_b64encode(raw).decode().rstrip("=") != thp:
        raise ValueError("Noncanonical thumbprint")
    return json.dumps(value, separators=(",", ":"))


def clevis(args, data):
    try:
        result = subprocess.run(["clevis", *args], input=data, capture_output=True,
                                timeout=10, check=False)
    except subprocess.TimeoutExpired:
        progress("Clevis command timed out (10 seconds).")
        return "timeout", b""
    except OSError:
        progress("Clevis command could not be started.")
        return "client-unavailable", b""
    if result.returncode:
        progress(f"Clevis command failed (exit {result.returncode}). Check client prerequisites and Recovery state.")
        return "client-error", b""
    if not 0 < len(result.stdout) <= 65536:
        progress("Clevis returned an unexpected output length.")
        return "unexpected-output", b""
    return "ok", result.stdout


def observe(config, duration, interval, *, run=clevis, clock=time.monotonic, sleep=time.sleep):
    if not 10 <= duration <= 900 or not 5 <= interval <= 60 or interval > duration:
        raise ValueError("Invalid observation bounds")
    result = {"status": "FAIL", "configuredSeconds": duration, "intervalSeconds": interval,
              "successfulDecryptions": 0, "elapsedSeconds": 0, "reason": None}
    progress("Enrolling disposable payload with pinned Tang configuration.")
    status, jwe = run(["encrypt", "tang", config], PAYLOAD)
    if status != "ok":
        result["reason"] = "enrollment-" + status
        return result
    start = clock()
    while True:
        before = clock()
        status, recovered = run(["decrypt"], jwe)
        now = clock()
        result["elapsedSeconds"] = round(now - start, 2)
        if status != "ok" or recovered != PAYLOAD:
            result["reason"] = "recovery-" + status if status != "ok" else "plaintext-mismatch"
            return result
        result["successfulDecryptions"] += 1
        progress(f"Successful recoveries: {result['successfulDecryptions']} (elapsed {result['elapsedSeconds']} s).")
        if before - start >= duration:
            result["status"] = "PASS"
            result["reason"] = "completed"
            return result
        sleep(max(0, min(interval, start + duration - now)))


IMAGE_SIZE = 32 * 1024 * 1024


class ImageCheck(Exception):
    def __init__(self, status, reason, exit_code=None):
        self.status = status
        self.reason = reason
        self.exit_code = exit_code


def image_command(args, data=b""):
    """Bounded argv only; suppress tool output including disposable keys."""
    env = dict(os.environ, LC_ALL="C", no_proxy="*", NO_PROXY="*")
    try:
        proc = subprocess.run(["timeout", "--kill-after=2s", "60s", *args],
                              input=data, capture_output=True, env=env,
                              timeout=65, check=False)
    except (OSError, subprocess.TimeoutExpired):
        return 125, b""
    return proc.returncode, proc.stdout


def image_observe(config, *, run=image_command, pause=input):
    """Only creates its own regular file. Never opens a device mapping.
    The caller must not run as root. No supplied disk or file path is accepted."""
    result = {"status": "INCONCLUSIVE", "completed": [], "reason": None,
              "actualBootTest": False}
    try:
        with tempfile.TemporaryDirectory(prefix="tangkey-image-") as directory:
            volume = Path(directory) / "volume.img"
            fallback = Path(directory) / "fallback"
            with volume.open("xb") as file:
                os.fchmod(file.fileno(), 0o600)
                file.truncate(IMAGE_SIZE)
            with fallback.open("xb") as file:
                os.fchmod(file.fileno(), 0o600)
                file.write(secrets.token_hex(32).encode("ascii"))

            def identity(path, size):
                st = path.lstat()
                if (not stat.S_ISREG(st.st_mode) or st.st_nlink != 1
                        or st.st_uid != os.geteuid() or st.st_size != size
                        or stat.S_IMODE(st.st_mode) & 0o077):
                    raise ImageCheck("INCONCLUSIVE", "unsafe-disposable-file")
                return st.st_dev, st.st_ino

            original = (identity(volume, IMAGE_SIZE), identity(fallback, 64))
            def guard():
                if original != (identity(volume, IMAGE_SIZE), identity(fallback, 64)):
                    raise ImageCheck("INCONCLUSIVE", "disposable-file-replaced")

            def command(args, data=b""):
                guard()
                value = run(args, data)
                guard()
                return value

            def require_ok(args, reason, data=b""):
                progress(f"LUKS2: {reason}...")
                status, output = command(args, data)
                if status != 0:
                    raise ImageCheck("FAIL" if status == 1 else "INCONCLUSIVE", reason, status)
                return output

            def fallback_test():
                require_ok(["cryptsetup", "open", "--test-passphrase", "--key-slot", "0",
                            "--key-file", str(fallback), str(volume)], "fallback-verification")

            def recovered_test():
                key = require_ok(["clevis", "luks", "pass", "-d", str(volume), "-s", "1"],
                                 "clevis-recovery")
                if not 0 < len(key) <= 4096:
                    raise ImageCheck("FAIL", "invalid-recovered-key-output")
                require_ok(["cryptsetup", "open", "--test-passphrase", "--key-slot", "1",
                            "--key-file", "-", str(volume)], "recovered-keyslot-verification", key)

            # Low-cost KDF is for this throwaway file ONLY, never a deployment recommendation.
            require_ok(["cryptsetup", "luksFormat", "--type", "luks2", "--batch-mode",
                        "--key-slot", "0", "--pbkdf", "pbkdf2", "--pbkdf-force-iterations",
                        "1000", "--key-file", str(fallback), str(volume)], "image-format")
            require_ok(["cryptsetup", "isLuks", "--type", "luks2", str(volume)], "image-type")
            fallback_test()
            result["completed"].append("initial-fallback")
            # -f is the existing CI bind mode; never use -y or an unpinned config.
            require_ok(["clevis", "luks", "bind", "-f", "-s", "1", "-t", "0",
                        "-k", str(fallback), "-d", str(volume), "tang", config], "pinned-bind")
            recovered_test()
            fallback_test()
            result["completed"].append("online-binding-and-fallback")

            pause("Stop TangKey Recovery, then press Enter (Ctrl-C cancels): ")
            endpoint = json.loads(config)["url"] + "/adv"
            progress("LUKS2: checking endpoint denial...")
            status, _ = command(["curl", "--noproxy", "*", "--connect-timeout", "3",
                                 "--max-time", "5", "-sS", "-o", "/dev/null", endpoint])
            if status == 0:
                raise ImageCheck("FAIL", "endpoint-still-responding")
            if status not in (7, 56):
                raise ImageCheck("INCONCLUSIVE", "endpoint-denial-not-established", status)
            fallback_test()
            progress("LUKS2: checking offline recovery denial...")
            status, output = command(["clevis", "luks", "pass", "-d", str(volume), "-s", "1"])
            if status == 0 or output:
                raise ImageCheck("FAIL", "unexpected-offline-key-output")
            if status != 1:
                raise ImageCheck("INCONCLUSIVE", "offline-recovery-result", status)
            result["completed"].append("offline-denial-and-fallback")

            pause("Re-enable the same TangKey identity/endpoint, then press Enter: ")
            recovered_test()
            fallback_test()
            result["completed"].append("restored-recovery-and-fallback")
            result["status"] = "PASS"
            result["reason"] = "completed"
    except ImageCheck as error:
        result["status"] = error.status
        result["reason"] = error.reason
        if error.exit_code is not None:
            result["exitCode"] = error.exit_code
            if error.exit_code in (124, 137):
                progress("Command timed out or was killed; do not retry as root.")
            elif error.exit_code in (125, 126, 127):
                progress("Command launcher or executable failed; check client tools.")
            elif error.reason == "pinned-bind" and error.exit_code == 2:
                progress("Clevis bind usage or client error; check clevis-luks installation and supported options.")
            progress(f"LUKS2: {error.reason} (exit {error.exit_code}).")
        else:
            progress(f"LUKS2: {error.reason}.")
    except OSError:
        result["status"] = "INCONCLUSIVE"
        result["reason"] = "disposable-file-or-tool-error"
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--duration", type=int, default=600)
    parser.add_argument("--interval", type=int, default=15)
    parser.add_argument("--luks-image", action="store_true",
                        help="Disposable 32 MiB regular-file LUKS2 test, no device mapping or boot")
    args = parser.parse_args()
    if args.luks_image and os.geteuid() == 0:
        progress("Image test unavailable: run as a normal user, never as root.")
        return 2
    missing = missing_tools(args.luks_image)
    if missing:
        progress("Missing required client tools: " + ", ".join(missing))
        if args.luks_image and any(tool.startswith("clevis-luks-") for tool in missing):
            progress("On Debian/Raspberry Pi OS install the clevis-luks package separately.")
        return 2
    try:
        config = read_configuration()
    except (ValueError, EOFError):
        source = CLEVIS_COMMAND_ENV if CLEVIS_COMMAND_ENV in os.environ else "copied Clevis command"
        progress(f"Invalid or missing {source}; expected an exact Copy Clevis command. No valid result.")
        return 2
    except KeyboardInterrupt:
        progress("Observation interrupted. No PASS result.")
        return 130
    try:
        if args.luks_image:
            print("This test creates and removes only its own temporary image and synthetic fallback.")
            if input("Type TEST to confirm the disposable image test: ") != "TEST":
                return 2
            result = image_observe(config)
        else:
            result = observe(config, args.duration, args.interval)
    except (ValueError, EOFError):
        print("Invalid input or observation bounds. No valid result.")
        return 2
    except KeyboardInterrupt:
        print("Observation interrupted. No PASS result.")
        return 130
    print(json.dumps(result, indent=2))
    return 0 if result["status"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
