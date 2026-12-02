#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
: "${SIGNING_KID:?}" "${EXCHANGE_KID:?}"
[[ "$SIGNING_KID" =~ ^[A-Za-z0-9_-]{43}$ && "$EXCHANGE_KID" =~ ^[A-Za-z0-9_-]{43}$ ]]
. /etc/os-release
test "$VERSION_ID" = 13
dpkg-query -W clevis clevis-luks cryptsetup-bin jose
url=http://127.0.0.1:9090

# Dedicated disposable container. Never accept a host-supplied device path.
umask 077
work=/tmp/tangkey-luks-qualification
volume="$work/volume.img"
fallback="$work/fallback"
recovered="$work/recovered-key"

case "${1:-}" in
online)
    mkdir -m 700 "$work"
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
    else
        status=$?
        test "$status" -eq 1
    fi
    echo 'Debian 13 Clevis pinned enrollment, decryption and wrong-thumbprint rejection passed'

    # A regular sparse file, not a block device. Low KDF cost is for CI only.
    truncate -s 32M "$volume"
    [[ -f "$volume" && ! -L "$volume" && ! -b "$volume" ]]
    od -An -v -tx1 -N32 /dev/urandom | tr -d ' \n' > "$fallback"
    test "$(wc -c < "$fallback")" -eq 64
    cryptsetup luksFormat --type luks2 --batch-mode --key-slot 0 \
        --pbkdf pbkdf2 --pbkdf-force-iterations 1000 --key-file "$fallback" "$volume"
    cryptsetup isLuks --type luks2 "$volume"
    cryptsetup open --test-passphrase --key-slot 0 --key-file "$fallback" "$volume"
    # Do not use -y: the signing thumbprint must be checked.
    timeout 60 clevis luks bind -f -s 1 -t 0 -k "$fallback" -d "$volume" tang "$config"
    timeout 30 clevis luks pass -d "$volume" -s 1 > "$recovered"
    test -s "$recovered"
    cryptsetup open --test-passphrase --key-slot 1 --key-file "$recovered" "$volume"
    rm -f "$recovered"
    cryptsetup open --test-passphrase --key-slot 0 --key-file "$fallback" "$volume"
    echo 'LUKS2 pinned binding, recovered keyslot 1 and retained fallback keyslot 0 passed'
    ;;
rotated)
    : "${NEW_SIGNING_KID:?}" "${NEW_EXCHANGE_KID:?}"
    [[ "$NEW_SIGNING_KID" =~ ^[A-Za-z0-9_-]{43}$ && "$NEW_EXCHANGE_KID" =~ ^[A-Za-z0-9_-]{43}$ ]]
    [[ "$NEW_SIGNING_KID" != "$SIGNING_KID" && "$NEW_EXCHANGE_KID" != "$EXCHANGE_KID" ]]
    [[ -f "$volume" && ! -L "$volume" && ! -b "$volume" ]]
    curl -fsS --max-time 10 "$url/adv" > "$work/rotated-adv"
    curl -fsS --max-time 10 "$url/adv/$NEW_SIGNING_KID" > "$work/rotated-pinned"
    cmp "$work/rotated-adv" "$work/rotated-pinned"
    if cmp -s "$work/adv" "$work/rotated-adv"; then
        echo 'Advertisement did not change on rotation' >&2; exit 1
    fi
    curl -fsS --max-time 10 "$url/adv/$SIGNING_KID" > "$work/retained-adv"
    test "$(curl -sS -o /dev/null -w '%{http_code}' "$url/adv/$EXCHANGE_KID")" = 404

    # Existing JWE and LUKS keyslot must still work after rotation.
    timeout 30 clevis decrypt < "$work/jwe" > "$work/recovered"
    cmp "$work/plain" "$work/recovered"
    timeout 30 clevis luks pass -d "$volume" -s 1 > "$recovered"
    test -s "$recovered"
    cryptsetup open --test-passphrase --key-slot 1 --key-file "$recovered" "$volume"
    rm -f "$recovered"

    # A retained signing thumbprint must authenticate the active exchange key.
    # No trust bypass; actual Clevis 20 checks all advertised verification keys.
    legacy_config="$(printf '{"url":"%s","thp":"%s"}' "$url" "$SIGNING_KID")"
    timeout 30 clevis encrypt tang "$legacy_config" < "$work/plain" > "$work/legacy-jwe"
    timeout 30 clevis decrypt < "$work/legacy-jwe" > "$work/recovered"
    cmp "$work/plain" "$work/recovered"
    legacy_header="$(cut -d. -f1 "$work/legacy-jwe")"
    legacy_kid="$(jose b64 dec -i- <<< "$legacy_header" | jose fmt -j- -Og kid -Su-)"
    test "$legacy_kid" = "$NEW_EXCHANGE_KID"
    echo 'Retained signing thumbprint authenticated the current exchange key'

    # New enrollment pins the new active signing key.
    config="$(printf '{"url":"%s","thp":"%s"}' "$url" "$NEW_SIGNING_KID")"
    timeout 30 clevis encrypt tang "$config" < "$work/plain" > "$work/new-jwe"
    timeout 30 clevis decrypt < "$work/new-jwe" > "$work/recovered"
    cmp "$work/plain" "$work/recovered"
    timeout 60 clevis luks bind -f -s 2 -t 1 -k "$fallback" -d "$volume" tang "$config"
    timeout 30 clevis luks pass -d "$volume" -s 2 > "$recovered"
    test -s "$recovered"
    cryptsetup open --test-passphrase --key-slot 2 --key-file "$recovered" "$volume"
    rm -f "$recovered"
    cryptsetup open --test-passphrase --key-slot 0 --key-file "$fallback" "$volume"
    echo 'LUKS2 rotation retained old keyslot 1, new keyslot 2 and fallback keyslot 0 passed'
    ;;
promoted)
    : "${NEW_SIGNING_KID:?}" "${NEW_EXCHANGE_KID:?}"
    [[ "$NEW_SIGNING_KID" =~ ^[A-Za-z0-9_-]{43}$ && "$NEW_EXCHANGE_KID" =~ ^[A-Za-z0-9_-]{43}$ ]]
    [[ "$NEW_SIGNING_KID" != "$SIGNING_KID" && "$NEW_EXCHANGE_KID" != "$EXCHANGE_KID" ]]
    [[ -f "$volume" && ! -L "$volume" && ! -b "$volume" ]]
    curl -fsS --max-time 10 "$url/adv" > "$work/promoted-adv"
    curl -fsS --max-time 10 "$url/adv/$SIGNING_KID" > "$work/promoted-pinned"
    cmp "$work/promoted-adv" "$work/promoted-pinned"
    for jwe in jwe new-jwe legacy-jwe; do
        timeout 30 clevis decrypt < "$work/$jwe" > "$work/recovered"
        cmp "$work/plain" "$work/recovered"
    done
    for slot in 1 2; do
        timeout 30 clevis luks pass -d "$volume" -s "$slot" > "$recovered"
        test -s "$recovered"
        cryptsetup open --test-passphrase --key-slot "$slot" --key-file "$recovered" "$volume"
        rm -f "$recovered"
    done
    for pin in "$SIGNING_KID" "$NEW_SIGNING_KID"; do
        config="$(printf '{"url":"%s","thp":"%s"}' "$url" "$pin")"
        timeout 30 clevis encrypt tang "$config" < "$work/plain" > "$work/promoted-$pin.jwe"
        header="$(cut -d. -f1 "$work/promoted-$pin.jwe")"
        kid="$(jose b64 dec -i- <<< "$header" | jose fmt -j- -Og kid -Su-)"
        test "$kid" = "$EXCHANGE_KID"
        timeout 30 clevis decrypt < "$work/promoted-$pin.jwe" > "$work/recovered"
        cmp "$work/plain" "$work/recovered"
    done
    echo 'Original generation promoted, both pins use original exchange, both existing LUKS slots recover'
    ;;
deleted)
    : "${NEW_SIGNING_KID:?}" "${NEW_EXCHANGE_KID:?}"
    [[ "$NEW_SIGNING_KID" =~ ^[A-Za-z0-9_-]{43}$ && "$NEW_EXCHANGE_KID" =~ ^[A-Za-z0-9_-]{43}$ ]]
    [[ "$NEW_SIGNING_KID" != "$SIGNING_KID" && "$NEW_EXCHANGE_KID" != "$EXCHANGE_KID" ]]
    [[ -f "$volume" && ! -L "$volume" && ! -b "$volume" ]]
    test "$(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' "$url/adv/$NEW_SIGNING_KID")" = 404
    for jwe in jwe "promoted-$SIGNING_KID.jwe" "promoted-$NEW_SIGNING_KID.jwe"; do
        timeout 30 clevis decrypt < "$work/$jwe" > "$work/recovered"
        cmp "$work/plain" "$work/recovered"
    done
    for jwe in new-jwe legacy-jwe; do
        if timeout 30 clevis decrypt < "$work/$jwe" > "$work/recovered" 2>/dev/null; then
            echo 'Deleted exchange key unexpectedly recovered' >&2; exit 1
        else
            test "$?" -eq 1
            test ! -s "$work/recovered"
        fi
    done
    config="$(printf '{"url":"%s","thp":"%s"}' "$url" "$NEW_SIGNING_KID")"
    if timeout 15 clevis encrypt tang "$config" < "$work/plain" > "$work/wrong" 2>/dev/null; then
        echo 'Deleted signing pin unexpectedly accepted' >&2; exit 1
    else
        test "$?" -eq 1
    fi
    timeout 30 clevis luks pass -d "$volume" -s 1 > "$recovered"
    cryptsetup open --test-passphrase --key-slot 1 --key-file "$recovered" "$volume"
    rm -f "$recovered"
    if timeout 30 clevis luks pass -d "$volume" -s 2 > "$recovered" 2>/dev/null; then
        echo 'Deleted LUKS exchange key unexpectedly recovered' >&2; exit 1
    else
        test "$?" -eq 1
        test ! -s "$recovered"
    fi
    cryptsetup open --test-passphrase --key-slot 0 --key-file "$fallback" "$volume"
    echo 'Deleted signing/exchange rejected; original generation and fallback recover'
    ;;
offline)
    # The host has stopped the test server. A timeout is not a valid negative result.
    [[ -f "$volume" && ! -L "$volume" && ! -b "$volume" ]]
    test -s "$fallback"
    if curl -fsS --max-time 3 "$url/adv" >/dev/null 2>&1; then
        echo 'Test server unexpectedly available' >&2; exit 1
    else
        status=$?
        test "$status" -eq 7
    fi
    if timeout 30 clevis luks pass -d "$volume" -s 1 > "$recovered" 2>/dev/null; then
        echo 'Clevis unexpectedly recovered a key offline' >&2; exit 1
    else
        status=$?
        test "$status" -eq 1
        test ! -s "$recovered"
    fi
    if timeout 30 clevis luks pass -d "$volume" -s 2 > "$recovered" 2>/dev/null; then
        echo 'Clevis unexpectedly recovered rotated key offline' >&2; exit 1
    else
        status=$?
        test "$status" -eq 1
        test ! -s "$recovered"
    fi
    cryptsetup open --test-passphrase --key-slot 0 --key-file "$fallback" "$volume"
    rm -rf "$work"
    echo 'LUKS2 offline Clevis rejection and fallback keyslot 0 passed'
    ;;
*)
    echo 'Expected online, rotated, promoted, deleted or offline qualification phase' >&2
    exit 2
    ;;
esac
