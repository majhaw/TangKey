#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?JAVA_HOME must point to the build JDK}"
mkdir -p build/native
# Host distro-maintained OpenSSL only; never package this library in Android.
gcc -std=c17 -O2 -Wall -Wextra -Werror -fPIC -shared \
  -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
  $(pkg-config --cflags libcrypto) native/ecmr_jni.c \
  -o build/native/libtangkey_ecmr.so $(pkg-config --libs libcrypto)
