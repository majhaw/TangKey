#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
: "${SIGNING_KID:?}" "${EXCHANGE_KID:?}"
[[ "$SIGNING_KID" =~ ^[A-Za-z0-9_-]{43}$ && "$EXCHANGE_KID" =~ ^[A-Za-z0-9_-]{43}$ ]]
. /etc/os-release
test "$VERSION_ID" = 13
dpkg-query -W clevis jose
url=http://127.0.0.1:9090
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
curl -fsS --max-time 10 "$url/adv" > "$work/adv"
curl -fsS --max-time 10 "$url/adv/$SIGNING_KID" > "$work/pinned-adv"
cmp "$work/adv" "$work/pinned-adv"
test "$(curl -sS -o /dev/null -w '%{http_code}' "$url/adv/$(printf 'Z%.0s' {1..43})")" = 404
test "$(curl -sS -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/jwk+json' --data-binary '{}' "$url/rec/$EXCHANGE_KID")" = 400
printf 'TangKey disposable interop plaintext\n' > "$work/plain"
config="$(printf '{"url":"%s","thp":"%s"}' "$url" "$SIGNING_KID")"
timeout 30 clevis encrypt tang "$config" < "$work/plain" > "$work/jwe"
timeout 30 clevis decrypt < "$work/jwe" > "$work/recovered"
cmp "$work/plain" "$work/recovered"
wrong="$(printf '{"url":"%s","thp":"%s"}' "$url" "$(printf 'Z%.0s' {1..43})")"
if timeout 15 clevis encrypt tang "$wrong" < "$work/plain" > "$work/wrong" 2>/dev/null; then
    echo "Untrusted signing key was accepted" >&2; exit 1
fi
echo 'Debian 13 Clevis pinned enrollment, decryption and wrong-thumbprint rejection passed'
