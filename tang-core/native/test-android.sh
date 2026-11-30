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
# Both SDK tools and emulator must resolve the same isolated AVD directory.
: "${RUNNER_TEMP:?RUNNER_TEMP is required}"
export ANDROID_USER_HOME="$RUNNER_TEMP/tangkey-android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
unset ANDROID_SDK_HOME
mkdir -p "$ANDROID_AVD_HOME"
"$manager" create avd --force --name tangkey-api29 \
  --path "$ANDROID_AVD_HOME/tangkey-api29.avd" \
  --package 'system-images;android-29;google_apis;x86_64' <<< 'no'
test -s "$ANDROID_AVD_HOME/tangkey-api29.ini"
test -s "$ANDROID_AVD_HOME/tangkey-api29.avd/config.ini"
"$emulator" -list-avds | grep -Fx tangkey-api29
"$emulator" -accel-check
export ANDROID_SERIAL=emulator-5554
"$adb" start-server
"$emulator" -avd tangkey-api29 -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader -accel on -memory 2048 -cores 2 > "$RUNNER_TEMP/tangkey-emulator.log" 2>&1 &
pid=$!
trap '"$adb" emu kill >/dev/null 2>&1 || true; kill "$pid" >/dev/null 2>&1 || true; tail -n 30 "$RUNNER_TEMP/tangkey-emulator.log" || true' EXIT
# Fail promptly if the emulator exits, rather than waiting for an absent device.
deadline=$((SECONDS + 300))
while true; do
  kill -0 "$pid" 2>/dev/null || { echo "Emulator exited before boot" >&2; exit 1; }
  if [[ "$(timeout 5 "$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; then
    break
  fi
  (( SECONDS < deadline )) || { echo "Emulator boot timed out" >&2; exit 1; }
  sleep 3
done
"$adb" shell getprop ro.build.version.sdk | tr -d '\r' | grep -Fx 29
"$adb" shell getprop ro.product.cpu.abi | tr -d '\r' | grep -Fx x86_64
"$adb" shell input keyevent 82 || true
"$adb" install -r android-app/build/outputs/apk/debug/android-app-debug.apk
"$adb" install -r android-app/build/outputs/apk/androidTest/debug/android-app-debug-androidTest.apk
# One instrumentation invocation avoids an ActivityManager restart race between suites.
# All test classes must execute; no test is retried, skipped or ignored on failure.
"$adb" logcat -c
timeout 180 "$adb" shell am instrument -w -r -e class io.github.majhaw.tangkey.NativeCryptoTest,io.github.majhaw.tangkey.NetworkMonitorTest,io.github.majhaw.tangkey.NettyRuntimeTest,io.github.majhaw.tangkey.IdentityStoreTest,io.github.majhaw.tangkey.SettingsStoreTest,io.github.majhaw.tangkey.IngressCapabilityTest,io.github.majhaw.tangkey.ProbeReportTest,io.github.majhaw.tangkey.LoopbackServiceTest,io.github.majhaw.tangkey.WifiBindDiagnosticTest,io.github.majhaw.tangkey.WifiListenerDiagnosticTest,io.github.majhaw.tangkey.IdentityPanelActionsTest,io.github.majhaw.tangkey.SettingsPanelActionsTest,io.github.majhaw.tangkey.NetworkReadinessTest,io.github.majhaw.tangkey.LocalActivityJournalTest,io.github.majhaw.tangkey.IdentityBackupTest,io.github.majhaw.tangkey.KeyringStoreTest,io.github.majhaw.tangkey.EncryptedArchiveIoTest,io.github.majhaw.tangkey.BackupWorkflowTest,io.github.majhaw.tangkey.SecureBackupScreenTest,io.github.majhaw.tangkey.RotationActionsTest,io.github.majhaw.tangkey.RecoveryServiceInterlockTest,io.github.majhaw.tangkey.BiometricGrantGateTest,io.github.majhaw.tangkey.BoundWifiListenerTest,io.github.majhaw.tangkey.StartTicketSlotTest,io.github.majhaw.tangkey.TangRecoveryServiceTest,io.github.majhaw.tangkey.DashboardNavigationTest \
  io.github.majhaw.tangkey.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/tangkey-instrumentation.txt"
grep -Eq '^OK \(146 tests\)' "$RUNNER_TEMP/tangkey-instrumentation.txt"
for class in io.github.majhaw.tangkey.NativeCryptoTest io.github.majhaw.tangkey.NetworkMonitorTest io.github.majhaw.tangkey.NettyRuntimeTest io.github.majhaw.tangkey.IdentityStoreTest io.github.majhaw.tangkey.SettingsStoreTest io.github.majhaw.tangkey.IngressCapabilityTest io.github.majhaw.tangkey.ProbeReportTest io.github.majhaw.tangkey.LoopbackServiceTest io.github.majhaw.tangkey.WifiBindDiagnosticTest io.github.majhaw.tangkey.WifiListenerDiagnosticTest io.github.majhaw.tangkey.IdentityPanelActionsTest io.github.majhaw.tangkey.SettingsPanelActionsTest io.github.majhaw.tangkey.NetworkReadinessTest io.github.majhaw.tangkey.LocalActivityJournalTest io.github.majhaw.tangkey.IdentityBackupTest io.github.majhaw.tangkey.KeyringStoreTest io.github.majhaw.tangkey.EncryptedArchiveIoTest io.github.majhaw.tangkey.BackupWorkflowTest io.github.majhaw.tangkey.SecureBackupScreenTest io.github.majhaw.tangkey.RotationActionsTest io.github.majhaw.tangkey.RecoveryServiceInterlockTest io.github.majhaw.tangkey.BiometricGrantGateTest io.github.majhaw.tangkey.BoundWifiListenerTest io.github.majhaw.tangkey.StartTicketSlotTest io.github.majhaw.tangkey.TangRecoveryServiceTest io.github.majhaw.tangkey.DashboardNavigationTest; do
  grep -Fq "INSTRUMENTATION_STATUS: class=$class" "$RUNNER_TEMP/tangkey-instrumentation.txt"
done
"$adb" logcat -d -s TangKeyIngress:I '*:S' | tee "$RUNNER_TEMP/tangkey-ingress-probe.txt"
grep -Eq 'status=(LOOPBACK_INHERITED|UNAVAILABLE) stage=[0-9]+ errno=[0-9]+' "$RUNNER_TEMP/tangkey-ingress-probe.txt"
