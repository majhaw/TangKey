#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Source this helper in the shell that owns the emulator child.
# Never wait for a live child without a deadline.
wait_for_emulator_exit() {
  local child="$1" seconds="$2" deadline
  deadline=$((SECONDS + seconds))
  while kill -0 "$child" 2>/dev/null; do
    (( SECONDS < deadline )) || return 1
    sleep 1
  done
  # Bash has already reaped the child; the cached wait status is immediate.
  wait "$child" 2>/dev/null || true
  return 0
}

stop_android_emulator() {
  local adb="$1" child="$2"
  [[ "$child" =~ ^[1-9][0-9]*$ ]] || return 1
  echo 'Emulator teardown: requesting graceful shutdown'
  if ! kill -0 "$child" 2>/dev/null; then
    wait "$child" 2>/dev/null || true
    return 0
  fi
  timeout --kill-after=2s 5s "$adb" emu kill >/dev/null 2>&1 || true
  if ! wait_for_emulator_exit "$child" 5; then
    echo 'Emulator teardown: sending TERM'
    kill -TERM "$child" 2>/dev/null || true
    if ! wait_for_emulator_exit "$child" 5; then
      echo 'Emulator teardown: sending KILL'
      kill -KILL "$child" 2>/dev/null || true
      if ! wait_for_emulator_exit "$child" 5; then
        echo 'Emulator teardown failed: child still present after KILL' >&2
        return 1
      fi
    fi
  fi
  echo 'Emulator teardown complete'
}
