#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Run bounded disposable Clevis exchanges on a real, approved private LAN.

Paste only the exact Copy Clevis command from TangKey. Parse it as data,
never execute it as shell code. No disks, file writes, root, or phone control.
"""
import argparse
import base64
import ipaddress
import json
import re
import shlex
import subprocess
import time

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
        return "timeout", b""
    except OSError:
        return "client-unavailable", b""
    if result.returncode:
        return "client-error", b""
    if not 0 < len(result.stdout) <= 65536:
        return "unexpected-output", b""
    return "ok", result.stdout


def observe(config, duration, interval, *, run=clevis, clock=time.monotonic, sleep=time.sleep):
    if not 10 <= duration <= 900 or not 5 <= interval <= 60 or interval > duration:
        raise ValueError("Invalid observation bounds")
    result = {"status": "FAIL", "configuredSeconds": duration, "intervalSeconds": interval,
              "successfulDecryptions": 0, "elapsedSeconds": 0, "reason": None}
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
        if before - start >= duration:
            result["status"] = "PASS"
            result["reason"] = "completed"
            return result
        sleep(max(0, min(interval, start + duration - now)))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--duration", type=int, default=600)
    parser.add_argument("--interval", type=int, default=15)
    args = parser.parse_args()
    try:
        config = configuration(input("Paste TangKey Copy Clevis command: "))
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
