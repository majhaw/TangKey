#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
: "${ANDROID_HOME:?ANDROID_HOME is required}"
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
manager="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
repo="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$repo"
source "$repo/tang-core/native/stop-android-emulator.sh"
api="${1:-29}"
case "$api" in
  29) memory=3072 ;;
  36) memory=4096 ;;
  *) echo "Unsupported qualification API" >&2; exit 1 ;;
esac
avd="tangkey-api$api"
test -e /dev/kvm || { echo "Hardware acceleration is required"; exit 1; }
# GitHub-hosted Ubuntu runners support KVM. Grant the runner group access only.
sudo chown root:kvm /dev/kvm
sudo chmod 0660 /dev/kvm
if ! test -r /dev/kvm || ! test -w /dev/kvm; then
  sudo setfacl -m "u:$(id -un):rw" /dev/kvm
fi
# Both SDK tools and emulator must resolve the same isolated AVD directory.
: "${RUNNER_TEMP:?RUNNER_TEMP is required}"
export ANDROID_USER_HOME="$RUNNER_TEMP/tangkey-android-$api"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
unset ANDROID_SDK_HOME
mkdir -p "$ANDROID_AVD_HOME"
"$manager" create avd --force --name "$avd" \
  --path "$ANDROID_AVD_HOME/$avd.avd" \
  --package "system-images;android-$api;google_apis;x86_64" <<< 'no'
test -s "$ANDROID_AVD_HOME/$avd.ini"
config="$ANDROID_AVD_HOME/$avd.avd/config.ini"
test -s "$config"
# Avoid unspecified heap defaults on the old API29 image. Explicit AVD
# configuration only: no change to application manifest or Android permissions.
sed -i -E '/^[[:space:]]*vm\.heapSize[[:space:]]*=/d' "$config"
printf '\nvm.heapSize=512\n' >> "$config"
grep -Fx 'vm.heapSize=512' "$config"
# Read SDK package metadata instead of starting QEMU without -no-audio.
# Version logging is advisory, never a new emulator launch or dependency.
if [[ -r "$ANDROID_HOME/emulator/source.properties" ]]; then
  grep -E '^Pkg\.Revision[[:space:]]*=' "$ANDROID_HOME/emulator/source.properties" || true
fi
free -m
"$emulator" -list-avds | grep -Fx "$avd"
"$emulator" -accel-check
export ANDROID_SERIAL=emulator-5554
"$adb" start-server
"$emulator" -avd "$avd" -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader -accel on -memory "$memory" -cores 2 > "$RUNNER_TEMP/tangkey-emulator-$api.log" 2>&1 &
pid=$!
cleanup() {
  local original_status="$1"
  if (( original_status != 0 )); then
    # Collect before shutting down the device. Only ephemeral CI emulator
    # diagnostics, never a maintainer's physical-device logs. A dead or
    # unreachable system may yield no evidence; keep the original failure.
    echo "::group::Android API $api failure diagnostics (exit $original_status)"
    timeout --kill-after=2s 5 "$adb" get-state || true
    timeout --kill-after=2s 5 "$adb" shell getprop sys.boot_completed || true
    timeout --kill-after=2s 5 "$adb" shell pidof system_server || true
    timeout --kill-after=2s 5 "$adb" shell getprop dalvik.vm.heapsize || true
    timeout --kill-after=2s 5 "$adb" shell getprop dalvik.vm.heapgrowthlimit || true
    timeout --kill-after=2s 5 "$adb" shell getprop qemu.dalvik.vm.heapsize || true
    timeout --kill-after=2s 10 "$adb" logcat -b crash -d -t 200 -v threadtime || true
    timeout --kill-after=2s 10 "$adb" logcat -b system -d -t 400 -v threadtime || true
    timeout --kill-after=2s 10 "$adb" logcat -b events -d -t 400 -v threadtime || true
    timeout --kill-after=2s 10 "$adb" logcat -b main -d -t 300 -v threadtime \
      AndroidRuntime:V ActivityManager:W Watchdog:V '*:S' || true
    ps -p "$pid" -o pid,stat,rss,etime || true
    free -m || true
    echo "::endgroup::"
  fi
  if ! stop_android_emulator "$adb" "$pid"; then
    echo "Android API $api emulator teardown did not complete" >&2
    if (( original_status == 0 )); then original_status=1; fi
  fi
  tail -n 30 "$RUNNER_TEMP/tangkey-emulator-$api.log" || true
  return "$original_status"
}
# Explicitly propagate cleanup failure as well as the original test status.
trap 'status=$?; trap - EXIT; cleanup "$status" || status=$?; exit "$status"' EXIT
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
"$adb" shell getprop ro.build.version.sdk | tr -d '\r' | grep -Fx "$api"
"$adb" shell getprop ro.product.cpu.abi | tr -d '\r' | grep -Fx x86_64
# A boot-completed flag alone can survive a system_server crash. Require
# a responsive package manager and the same system process across a bounded
# settling window before either APK is installed; never retry the test suite.
system_pid() {
  timeout 5 "$adb" shell pidof system_server | tr -d '\r'
}
system_before="$(system_pid)"
[[ "$system_before" =~ ^[0-9]+$ ]]
heap="$(timeout 5 "$adb" shell getprop dalvik.vm.heapsize | tr -d '\r')"
growth="$(timeout 5 "$adb" shell getprop dalvik.vm.heapgrowthlimit | tr -d '\r')"
printf 'API %s runtime heap=%s growth=%s system_server=%s\n' "$api" "$heap" "$growth" "$system_before"
# ART falls back to 16m when no heapsize is supplied; detect that environment
# failure before installation rather than reporting an application test failure.
[[ "$heap" =~ ^([0-9]{1,5})[mM]$ ]] && (( 10#${BASH_REMATCH[1]} >= 128 )) ||
  { echo "Invalid emulator runtime heap: $heap" >&2; exit 1; }
if [[ -n "$growth" ]]; then
  [[ "$growth" =~ ^([0-9]{1,5})[mM]$ ]] && (( 10#${BASH_REMATCH[1]} >= 64 )) ||
    { echo "Invalid emulator growth limit: $growth" >&2; exit 1; }
fi
for _ in 1 2 3; do
  sleep 4
  [[ "$(system_pid)" == "$system_before" ]]
  timeout 10 "$adb" shell pm path android | tr -d '\r' | grep -q '^package:'
done
"$adb" shell input keyevent 82 || true
"$adb" install -r android-app/build/outputs/apk/debug/android-app-debug.apk
"$adb" install -r android-app/build/outputs/apk/androidTest/debug/android-app-debug-androidTest.apk
# One invocation per clean emulator. Keep API29 full coverage; API36 targets
# the production-facing lifecycle, security and UI regressions, not debug-only
# diagnostic listener startup. No automatic retry or skip on failure.
if [[ "$api" == 29 ]]; then
  classes='io.github.majhaw.tangkey.NativeCryptoTest,io.github.majhaw.tangkey.NetworkMonitorTest,io.github.majhaw.tangkey.NettyRuntimeTest,io.github.majhaw.tangkey.IdentityStoreTest,io.github.majhaw.tangkey.SettingsStoreTest,io.github.majhaw.tangkey.IngressCapabilityTest,io.github.majhaw.tangkey.ProbeReportTest,io.github.majhaw.tangkey.LoopbackServiceTest,io.github.majhaw.tangkey.WifiBindDiagnosticTest,io.github.majhaw.tangkey.WifiListenerDiagnosticTest,io.github.majhaw.tangkey.IdentityPanelActionsTest,io.github.majhaw.tangkey.SettingsPanelActionsTest,io.github.majhaw.tangkey.NetworkReadinessTest,io.github.majhaw.tangkey.LocalActivityJournalTest,io.github.majhaw.tangkey.IdentityBackupTest,io.github.majhaw.tangkey.KeyringStoreTest,io.github.majhaw.tangkey.EncryptedArchiveIoTest,io.github.majhaw.tangkey.BackupWorkflowTest,io.github.majhaw.tangkey.SecureBackupScreenTest,io.github.majhaw.tangkey.RotationActionsTest,io.github.majhaw.tangkey.RecoveryServiceInterlockTest,io.github.majhaw.tangkey.BiometricGrantGateTest,io.github.majhaw.tangkey.BoundWifiListenerTest,io.github.majhaw.tangkey.StartTicketSlotTest,io.github.majhaw.tangkey.TangRecoveryServiceTest,io.github.majhaw.tangkey.DashboardNavigationTest'
  # RC6 adds five SecureBackupScreen and one KeyringStore method (extension checks, display, verification and import).
  # RC7 adds deterministic display expiry/cancellation coverage.
  expected=217
else
  classes='io.github.majhaw.tangkey.NativeCryptoTest,io.github.majhaw.tangkey.NetworkMonitorTest,io.github.majhaw.tangkey.NetworkReadinessTest,io.github.majhaw.tangkey.BiometricGrantGateTest,io.github.majhaw.tangkey.TangRecoveryServiceTest,io.github.majhaw.tangkey.DashboardNavigationTest,io.github.majhaw.tangkey.SecureBackupScreenTest,io.github.majhaw.tangkey.IdentityStoreTest,io.github.majhaw.tangkey.BackupWorkflowTest,io.github.majhaw.tangkey.RotationActionsTest,io.github.majhaw.tangkey.BoundWifiListenerTest,io.github.majhaw.tangkey.SettingsStoreTest,io.github.majhaw.tangkey.SettingsPanelActionsTest'
  # RC6 adds five SecureBackupScreen methods to the targeted suite.
  # RC7 adds the same expiry/cancellation method.
  expected=141
fi
report="$RUNNER_TEMP/tangkey-instrumentation-$api.txt"
"$adb" logcat -c
timeout 240 "$adb" shell am instrument -w -r -e class "$classes" \
  io.github.majhaw.tangkey.debug.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r' | tee "$report"
if ! grep -Fx "OK ($expected tests)" "$report"; then
  echo "Android API $api qualification requires exactly $expected successful tests; observed summary:" >&2
  grep -E '^OK \([0-9]+ tests?\)$|^Tests run:|^FAILURES!!!' "$report" >&2 || true
  exit 1
fi
[[ "$(system_pid)" == "$system_before" ]]
IFS=, read -r -a class_array <<< "$classes"
for class in "${class_array[@]}"; do
  grep -Fq "INSTRUMENTATION_STATUS: class=$class" "$report"
done
# Preserve bounded, synthetic-only timing observations and JCA provider names
# before the API36 VPN fixture clears logcat. Presence is required; no latency
# threshold is used as a claim of side-channel safety.
"$adb" logcat -d -s TangKeyCryptoProbe:I '*:S' | tee "$RUNNER_TEMP/tangkey-crypto-observations-$api.txt"
for round in 1 2; do
  [[ "$(grep -c "WIDTH round=$round n=64 units=ns short256 " "$RUNNER_TEMP/tangkey-crypto-observations-$api.txt")" == 1 ]]
done
grep -Fq 'JCA probe: keygen=' "$RUNNER_TEMP/tangkey-crypto-observations-$api.txt"
grep -Fq 'Not proof of constant time. No identity data used.' "$RUNNER_TEMP/tangkey-crypto-observations-$api.txt"
# The existing API29 full suite still requires actual native diagnostic output.
if [[ "$api" == 29 ]]; then
  "$adb" logcat -d -s TangKeyIngress:I '*:S' | tee "$RUNNER_TEMP/tangkey-ingress-probe.txt"
  grep -Eq 'status=(LOOPBACK_INHERITED|UNAVAILABLE) stage=[0-9]+ errno=[0-9]+' "$RUNNER_TEMP/tangkey-ingress-probe.txt"
fi

# Run the positive VPN observation fixture only after the clean API36 suite.
# This separate testOnly APK never enters either TangKey artifact.
if [[ "$api" == 36 ]]; then
  qemu="$(timeout 5 "$adb" shell getprop ro.kernel.qemu | tr -d '\r')"
  boot_qemu="$(timeout 5 "$adb" shell getprop ro.boot.qemu | tr -d '\r')"
  [[ "$qemu" == 1 || "$boot_qemu" == 1 ]] || { echo "VPN fixture requires an emulator" >&2; exit 1; }
  "$adb" install -t -r vpn-fixture/build/outputs/apk/debug/vpn-fixture-debug.apk
  fixture_report="$RUNNER_TEMP/tangkey-vpn-fixture-$api.txt"
  "$adb" logcat -c
  timeout 150 "$adb" shell am instrument -w -r -e class io.github.majhaw.tangkey.VpnContinuityFixtureTest \
    io.github.majhaw.tangkey.debug.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r' | tee "$fixture_report"
  grep -Fx 'OK (1 test)' "$fixture_report"
  grep -Fq 'INSTRUMENTATION_STATUS: class=io.github.majhaw.tangkey.VpnContinuityFixtureTest' "$fixture_report"
  "$adb" logcat -d -s TangKeyVpnFixtureTest:I '*:S' | tee "$RUNNER_TEMP/tangkey-vpn-underlay-$api.txt"
  grep -Fq 'UNDERLAY_REMOVED same_handle=true same_link=true policy=DENIED witness=OBSERVED_MATCH' "$RUNNER_TEMP/tangkey-vpn-underlay-$api.txt"
  grep -Fq 'UNDERLAY_RESTORED same_handle=true old_grant=DENIED' "$RUNNER_TEMP/tangkey-vpn-underlay-$api.txt"
  [[ "$(system_pid)" == "$system_before" ]]
  "$adb" uninstall io.github.majhaw.tangkey.vpnfixture
fi
