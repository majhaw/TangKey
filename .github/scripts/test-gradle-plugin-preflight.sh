#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
script="$(cd "$(dirname "$0")" && pwd)/gradle-plugin-preflight.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
cat > "$work/bin/gradle" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
echo "$*" >> "$CALLS"
count="$(wc -l < "$CALLS")"
[[ "$*" == *" help" ]]
[[ "$*" != *assemble* && "$*" != *:test* ]]
if [[ "$MODE" == success || ( "$MODE" == recover && "$count" == 2 ) ]]; then
    echo 'BUILD SUCCESSFUL'
    exit 0
fi
if [[ "$MODE" == unrelated ]]; then
    echo 'Unrelated configuration error'
    exit 8
fi
echo "Plugin [id: 'org.jetbrains.kotlin.jvm', version: '2.4.21', apply: false] was not found"
echo "could not resolve plugin artifact"
if [[ "$MODE" == verification ]]; then echo 'Dependency verification failed'; fi
if [[ "$MODE" == rate_limit ]]; then echo 'Failed to get resource: GET. [HTTP 429: https://repo.maven.apache.org/maven2/example.pom)]'; fi
if [[ "$MODE" == rate_limit_status ]]; then echo 'Received status code 429 from server: Too Many Requests'; fi
exit 7
MOCK
printf '#!/usr/bin/env bash\nexit 0\n' > "$work/bin/sleep"
chmod +x "$work/bin/gradle" "$work/bin/sleep"
export PATH="$work/bin:$PATH" CALLS="$work/calls"
check() {
    export MODE="$1"
    : > "$CALLS"
    local status=0
    bash "$script" > "$work/output" 2>&1 || status=$?
    test "$status" -eq "$2"
    test "$(wc -l < "$CALLS")" -eq "$3"
    if head -n1 "$CALLS" | grep -q -- --refresh-dependencies; then exit 1; fi
    if (( $3 > 1 )); then
        test "$(grep -c -- --refresh-dependencies "$CALLS")" -eq "$(($3 - 1))"
    fi
}
check success 0 1
check recover 0 2
check permanent 7 3
check unrelated 8 1
check verification 7 1
check rate_limit 7 1
check rate_limit_status 7 1
echo 'Gradle plugin preflight: 7 mock cases passed (configuration only)'
