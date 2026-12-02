#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Resolve pinned plugins before qualification compilation. Never retry a compile,
# test or audit; stop on rate limiting rather than amplify repository traffic.
set -euo pipefail
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
    echo "Gradle plugin configuration preflight: attempt $attempt/3"
    args=(--no-daemon --no-build-cache --console=plain --info)
    if (( attempt > 1 )); then args+=(--refresh-dependencies); fi
    if gradle "${args[@]}" help >"$log" 2>&1; then
        cat "$log"
        exit 0
    else
        status=$?
        cat "$log"
    fi
    if grep -Eiq 'HTTP[^[:digit:]]*429|429[[:space:]]+Too Many Requests|status code[[:space:]]+429' "$log"; then
        echo '::error::Repository rate limit (HTTP 429); stopping without another request or cache refresh.' >&2
        exit "$status"
    fi
    # Match the actual plugin resolution category, not arbitrary task failures.
    # Dependency verification failures are never retried or bypassed.
    if (( attempt == 3 )) ||
        ! grep -Fq 'could not resolve plugin artifact' "$log" ||
        ! grep -Eq "Plugin \[id: '(org\.jetbrains\.kotlin\.(jvm|plugin\.compose)|com\.android\.application)', version: '" "$log" ||
        grep -Eiq 'dependency verification failed|checksum verification failed|signature verification failed' "$log"; then
        exit "$status"
    fi
    echo "::warning::Pinned plugin resolution failed; refreshing dependency metadata before a configuration-only retry."
    sleep "$((attempt * 5))"
done
exit 1
