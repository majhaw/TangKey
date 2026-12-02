#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
repo="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo"
# Resolve the official distribution image to an immutable digest for this test.
# Record digest and package versions; security updates intentionally follow Trixie.
docker pull debian:13-slim
base="$(docker image inspect --format '{{index .RepoDigests 0}}' debian:13-slim)"
[[ "$base" =~ @sha256:[a-f0-9]{64}$ ]]
echo "Debian reference image: $base"
docker build --build-arg "BASE=$base" --tag tangkey-clevis-interop:local interop-tests
work="$(mktemp -d)"
pid=
client=
trap 'if [[ -n "$client" ]]; then docker rm -f "$client" >/dev/null 2>&1 || true; fi; if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi; cat "$work/server.log" 2>/dev/null || true; rm -rf "$work"' EXIT
export JAVA_OPTS="--enable-native-access=ALL-UNNAMED -Djava.library.path=$repo/tang-core/build/native -Dsun.net.httpserver.maxReqTime=5 -Dsun.net.httpserver.maxRspTime=5 -Dsun.net.httpserver.maxReqHeaders=32 -Dsun.net.httpserver.maxReqHeaderSize=8192 -Djdk.httpserver.maxConnections=16"
engine="${TANGKEY_HTTP_ENGINE:-jdk}"
args=()
case "$engine" in
    jdk) ;;
    netty) args+=(--netty) ;;
    *) echo "Invalid HTTP engine" >&2; exit 1 ;;
esac
echo "Testing HTTP engine: $engine"
# Isolated local control pipe; no HTTP rotation endpoint or secret file.
mkfifo -m 600 "$work/control"
exec 3<>"$work/control"
interop-tests/build/install/interop-tests/bin/interop-tests "${args[@]}" <&3 > "$work/server.log" 2>&1 &
pid=$!
for ((i=0;i<30;i++)); do
    kill -0 "$pid" || exit 1
    if grep -q '^EXCHANGE_KID=' "$work/server.log" && curl -fsS --max-time 2 http://127.0.0.1:9090/adv >/dev/null; then break; fi
    sleep 1
done
signing="$(sed -n 's/^SIGNING_KID=//p' "$work/server.log")"
exchange="$(sed -n 's/^EXCHANGE_KID=//p' "$work/server.log")"
[[ "$signing" =~ ^[A-Za-z0-9_-]{43}$ && "$exchange" =~ ^[A-Za-z0-9_-]{43}$ ]]
# The isolated CI runner is the only host; no mounts, no devices, no added capabilities.
# The same disposable container retains the test image across both phases.
client="$(docker run -d --rm --network host --cap-drop ALL --security-opt no-new-privileges \
    -e "SIGNING_KID=$signing" -e "EXCHANGE_KID=$exchange" --entrypoint /bin/sleep tangkey-clevis-interop:local infinity)"
timeout 180 docker exec "$client" /bin/bash /usr/local/bin/clevis-roundtrip online
# Rotate once while the same server and disposable LUKS image are live.
printf 'rotate\n' >&3
for ((i=0;i<30;i++)); do
    kill -0 "$pid" || exit 1
    if grep -q '^ROTATED_EXCHANGE_KID=' "$work/server.log"; then break; fi
    sleep 1
done
new_signing="$(sed -n 's/^ROTATED_SIGNING_KID=//p' "$work/server.log")"
new_exchange="$(sed -n 's/^ROTATED_EXCHANGE_KID=//p' "$work/server.log")"
[[ "$new_signing" =~ ^[A-Za-z0-9_-]{43}$ && "$new_exchange" =~ ^[A-Za-z0-9_-]{43}$ ]]
[[ "$new_signing" != "$signing" && "$new_exchange" != "$exchange" ]]
timeout 180 docker exec -e "NEW_SIGNING_KID=$new_signing" -e "NEW_EXCHANGE_KID=$new_exchange" "$client" /bin/bash /usr/local/bin/clevis-roundtrip rotated
for phase in promoted deleted; do
    case "$phase" in
        promoted) command=promote-original; marker=PROMOTED ;;
        deleted) command=delete-rotated; marker=DELETED ;;
    esac
    printf '%s\n' "$command" >&3
    echo "Waiting for fixture phase: $phase"
    for ((i=0;i<30;i++)); do
        kill -0 "$pid" || exit 1
        if grep -q "^${marker}_EXCHANGE_KID=" "$work/server.log"; then break; fi
        sleep 1
    done
    observed_signing="$(sed -n "s/^${marker}_SIGNING_KID=//p" "$work/server.log")"
    observed_exchange="$(sed -n "s/^${marker}_EXCHANGE_KID=//p" "$work/server.log")"
    if [[ "$observed_signing" != "$signing" || "$observed_exchange" != "$exchange" ]]; then
        echo "Fixture $phase did not confirm the original active identity" >&2
        exit 1
    fi
    timeout 180 docker exec -e "NEW_SIGNING_KID=$new_signing" -e "NEW_EXCHANGE_KID=$new_exchange" "$client" /bin/bash /usr/local/bin/clevis-roundtrip "$phase"
done
exec 3>&-
# Stop the actual server, not merely the client or its network route.
kill "$pid"
wait "$pid" || true
pid=
timeout 60 docker exec "$client" /bin/bash /usr/local/bin/clevis-roundtrip offline
