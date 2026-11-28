#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
: "${ANDROID_HOME:?ANDROID_HOME is required}"
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
manager="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
repo="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$repo"
test -e /dev/kvm || { echo "Hardware acceleration is required"; exit 1; }
# GitHub-hosted Ubuntu runners support KVM. Grant the runner group access only.
sudo chown root:kvm /dev/kvm
sudo chmod 0660 /dev/kvm
if ! test -r /dev/kvm || ! test -w /dev/kvm; then
  sudo setfacl -m "u:$(id -un):rw" /dev/kvm
fi
echo no | "$manager" create avd --force --name tangkey-api29 --package 'system-images;android-29;google_apis;x86_64'
"$emulator" -avd tangkey-api29 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -accel on -memory 2048 -cores 2 > "$RUNNER_TEMP/tangkey-emulator.log" 2>&1 &
pid=$!
trap '"$adb" emu kill >/dev/null 2>&1 || true; kill "$pid" >/dev/null 2>&1 || true; tail -n 30 "$RUNNER_TEMP/tangkey-emulator.log" || true' EXIT
timeout 180 "$adb" wait-for-device
timeout 300 bash -c 'until [[ "$("$1" shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" == 1 ]]; do sleep 3; done' _ "$adb"
"$adb" shell input keyevent 82 || true
"$adb" install -r android-app/build/outputs/apk/debug/android-app-debug.apk
"$adb" install -r android-app/build/outputs/apk/androidTest/debug/android-app-debug-androidTest.apk
timeout 120 "$adb" shell am instrument -w -r -e class io.github.majhaw.tangkey.NativeCryptoTest \
  io.github.majhaw.tangkey.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/tangkey-instrumentation.txt"
grep -Eq '^OK \(4 tests\)' "$RUNNER_TEMP/tangkey-instrumentation.txt"
