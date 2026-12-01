#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

HELPER = Path(__file__).with_name('stop-android-emulator.sh')


class EmulatorTeardownTests(unittest.TestCase):
    def run_case(self, ignore_term, adb_body):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            adb = root / 'adb'
            adb.write_text('#!/bin/bash\n' + adb_body + '\n')
            adb.chmod(0o700)
            ready = root / 'ready'
            script = r'''
set -euo pipefail
source "$1"
python3 -c 'import pathlib, signal, sys, time; signal.signal(signal.SIGTERM, signal.SIG_IGN if sys.argv[2] == "yes" else signal.SIG_DFL); pathlib.Path(sys.argv[1]).touch(); time.sleep(120)' "$3" "$4" &
child=$!
trap 'kill -KILL "$child" 2>/dev/null || true' EXIT
for ((i=0;i<100;i++)); do
  [[ -f "$3" ]] && break
  sleep 0.02
done
[[ -f "$3" ]]
export TEST_EMULATOR_PID="$child"
stop_android_emulator "$2" "$child"
! kill -0 "$child" 2>/dev/null
'''
            return subprocess.run(['bash', '-c', script, 'test', str(HELPER), str(adb), str(ready),
                                   'yes' if ignore_term else 'no'],
                                  capture_output=True, text=True, timeout=30, check=True).stdout

    def test_graceful_exit(self):
        out = self.run_case(False, 'kill -TERM "$TEST_EMULATOR_PID"')
        self.assertIn('Emulator teardown complete', out)
        self.assertNotIn('sending TERM', out)
        self.assertNotIn('sending KILL', out)

    def test_hung_adb_and_ignored_term_are_bounded(self):
        out = self.run_case(True, 'exec sleep 120')
        self.assertIn('sending TERM', out)
        self.assertIn('sending KILL', out)
        self.assertIn('Emulator teardown complete', out)


if __name__ == '__main__':
    unittest.main()
