#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
: "${sdk:?Set ANDROID_HOME to the Android SDK directory}"
export ANDROID_NDK_ROOT="$sdk/ndk/30.0.16248370"
toolchain="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin"
test -x "$toolchain/aarch64-linux-android29-clang"
export PATH="$toolchain:$PATH"
out="$repo/android-app/build/generated/tangkey-native"
mkdir -p "$repo/tang-core/build"
work="$(mktemp -d "$repo/tang-core/build/android-native.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
archive="$work/openssl-4.1.0.tar.gz"
base="https://github.com/openssl/openssl/releases/download/openssl-4.1.0"
curl --fail --show-error --silent --location --retry 3 --proto '=https' --proto-redir '=https' "$base/openssl-4.1.0.tar.gz" -o "$archive"
printf '%s  %s\n' '50c17baf54cb008f6ce42d50deb4b28050a1aad711636cabd4b241c7e90cc2fd' "$archive" | sha256sum --check
# A checksum pinned from the official release API is mandatory. Verify the
# detached upstream signature against the published primary signing key too.
curl --fail --show-error --silent --location --retry 3 --proto '=https' --proto-redir '=https' "$base/openssl-4.1.0.tar.gz.asc" -o "$archive.asc"
curl --fail --show-error --silent --location --retry 3 --proto '=https' --proto-redir '=https' https://openssl-library.org/source/pubkeys.asc -o "$work/pubkeys.asc"
mkdir -m 700 "$work/gnupg"
fingerprint=B146647E45A7B33947AB226B2A2C87D161692D40
gpg --batch --homedir "$work/gnupg" --import "$work/pubkeys.asc"
gpg --batch --homedir "$work/gnupg" --status-fd 1 --verify "$archive.asc" "$archive" > "$work/signature.status"
awk -v fp="$fingerprint" '$2=="VALIDSIG" && ($3==fp || $NF==fp) { ok=1 } END {exit !ok}' "$work/signature.status"

# Publish generated directories only once all architectures have built and
# passed the ELF checks. A failure never substitutes a host or platform crypto library.
stage="$work/stage"
mkdir -p "$stage/jniLibs" "$stage/productJniLibs" "$stage/assets/licenses"
for abi in arm64-v8a armeabi-v7a x86_64 x86; do
  case "$abi" in
    arm64-v8a) target=android-arm64; cc=aarch64-linux-android29-clang ;;
    armeabi-v7a) target=android-arm; cc=armv7a-linux-androideabi29-clang ;;
    x86_64) target=android-x86_64; cc=x86_64-linux-android29-clang ;;
    x86) target=android-x86; cc=i686-linux-android29-clang ;;
  esac
  src="$work/$abi"
  mkdir -p "$src" "$stage/jniLibs/$abi" "$stage/productJniLibs/$abi"
  tar -xzf "$archive" --strip-components=1 -C "$src"
  (
    cd "$src"
    perl Configure "$target" -D__ANDROID_API__=29 -fPIC \
      no-shared no-module no-dso no-pinshared no-autoload-config no-tests no-apps
    make -j "$(nproc)" build_libs > "$work/make-$abi.log" 2>&1 || { tail -n 100 "$work/make-$abi.log"; exit 1; }
  )
  lib="$stage/jniLibs/$abi/libtangkey_ecmr.so"
  "$toolchain/$cc" -std=c17 -O2 -Wall -Wextra -Werror -fPIC -fvisibility=hidden \
    -fstack-protector-strong -D_FORTIFY_SOURCE=2 -shared \
    -I"$src/include" "$repo/tang-core/native/ecmr_jni.c" "$src/libcrypto.a" \
    -Wl,--exclude-libs,ALL -Wl,--version-script="$repo/tang-core/native/exports.map" \
    -Wl,-z,relro,-z,now,-z,max-page-size=16384,--no-undefined \
    -Wl,-soname,libtangkey_ecmr.so -ldl -lm -o "$lib"
  "$toolchain/llvm-readelf" -lW "$lib" | gawk '$1=="LOAD" {n++; if (strtonum($NF)<16384) bad=1} END {exit (n==0 || bad)}'
  "$toolchain/llvm-readelf" -dW "$lib" > "$work/dynamic-$abi.txt"
  if grep -Eq 'NEEDED.*(libcrypto|libssl|libjose)' "$work/dynamic-$abi.txt"; then
    echo "Unexpected external crypto dependency for $abi" >&2; exit 1
  fi
  "$toolchain/llvm-nm" -D --defined-only "$lib" > "$work/exports-$abi.txt"
  grep -q 'Java_io_github_majhaw_tangkey_core_OpenSslEcmrCandidate_multiplyNative$' "$work/exports-$abi.txt"
  grep -q 'Java_io_github_majhaw_tangkey_core_OpenSslEcmrCandidate_versionNative$' "$work/exports-$abi.txt"
  awk '{print $NF}' "$work/exports-$abi.txt" | grep -Ev '^Java_io_github_majhaw_tangkey_core_OpenSslEcmrCandidate_(multiplyNative|versionNative)$' > "$work/unexpected-$abi.txt" || true
  test ! -s "$work/unexpected-$abi.txt"
  "$toolchain/llvm-strip" --strip-unneeded "$lib"
  cp "$lib" "$stage/productJniLibs/$abi/libtangkey_ecmr.so"
  probe="$stage/jniLibs/$abi/libtangkey_ingress_probe.so"
  "$toolchain/$cc" -std=c17 -O2 -Wall -Wextra -Werror -fPIC -fvisibility=hidden \
    -fstack-protector-strong -D_FORTIFY_SOURCE=2 -shared \
    "$repo/tang-core/native/ingress_probe.c" \
    -Wl,--version-script="$repo/tang-core/native/ingress_exports.map" \
    -Wl,-z,relro,-z,now,-z,max-page-size=16384,--no-undefined \
    -Wl,-soname,libtangkey_ingress_probe.so -o "$probe"
  "$toolchain/llvm-readelf" -lW "$probe" | gawk '$1=="LOAD" {n++; if (strtonum($NF)<16384) bad=1} END {exit (n==0 || bad)}'
  "$toolchain/llvm-nm" -D --defined-only "$probe" > "$work/probe-exports-$abi.txt"
  grep -q 'Java_io_github_majhaw_tangkey_security_IngressCapabilityProbe_probeLoopbackNative$' "$work/probe-exports-$abi.txt"
  grep -q 'Java_io_github_majhaw_tangkey_security_IngressCapabilityProbe_probeWifiBindNative$' "$work/probe-exports-$abi.txt"
  grep -q 'Java_io_github_majhaw_tangkey_security_IngressCapabilityProbe_probeWifiListenerNative$' "$work/probe-exports-$abi.txt"
  grep -q 'Java_io_github_majhaw_tangkey_security_BoundWifiNative_runNative$' "$work/probe-exports-$abi.txt"
  awk '{print $NF}' "$work/probe-exports-$abi.txt" | grep -Ev '^Java_io_github_majhaw_tangkey_security_(IngressCapabilityProbe_(probeLoopbackNative|probeWifiBindNative|probeWifiListenerNative)|BoundWifiNative_runNative)$' > "$work/probe-unexpected-$abi.txt" || true
  test ! -s "$work/probe-unexpected-$abi.txt"
  "$toolchain/llvm-strip" --strip-unneeded "$probe"
  product="$stage/productJniLibs/$abi/libtangkey_ingress_probe.so"
  "$toolchain/$cc" -std=c17 -O2 -Wall -Wextra -Werror -fPIC -fvisibility=hidden \
    -fstack-protector-strong -D_FORTIFY_SOURCE=2 -DTANGKEY_PRODUCT_ONLY -shared \
    "$repo/tang-core/native/ingress_probe.c" \
    -Wl,--version-script="$repo/tang-core/native/ingress_product_exports.map" \
    -Wl,-z,relro,-z,now,-z,max-page-size=16384,--no-undefined \
    -Wl,-soname,libtangkey_ingress_probe.so -o "$product"
  "$toolchain/llvm-readelf" -lW "$product" | gawk '$1=="LOAD" {n++; if (strtonum($NF)<16384) bad=1} END {exit (n==0 || bad)}'
  "$toolchain/llvm-nm" -D --defined-only "$product" > "$work/product-exports-$abi.txt"
  grep -q 'Java_io_github_majhaw_tangkey_security_BoundWifiNative_runNative "$stage/assets/licenses/OpenSSL-LICENSE.txt"
  echo "Verified native ABI: $abi"
  rm -rf "$src"
done
printf '%s\n' 'OpenSSL 4.1.0 (Apache-2.0)' "Source: $base/openssl-4.1.0.tar.gz" 'SHA-256: 50c17baf54cb008f6ce42d50deb4b28050a1aad711636cabd4b241c7e90cc2fd' 'TangKey source and build instructions: https://github.com/majhaw/TangKey' > "$stage/assets/licenses/OpenSSL-SOURCE.txt"
cp "$repo/LICENSE" "$stage/assets/licenses/TangKey-LICENSE.txt"
rm -rf "$out"
mkdir -p "$(dirname "$out")"
mv "$stage" "$out"
 "$work/product-exports-$abi.txt"
  awk '{print $NF}' "$work/product-exports-$abi.txt" | grep -Ev '^Java_io_github_majhaw_tangkey_security_BoundWifiNative_runNative "$stage/assets/licenses/OpenSSL-LICENSE.txt"
  echo "Verified native ABI: $abi"
  rm -rf "$src"
done
printf '%s\n' 'OpenSSL 4.1.0 (Apache-2.0)' "Source: $base/openssl-4.1.0.tar.gz" 'SHA-256: 50c17baf54cb008f6ce42d50deb4b28050a1aad711636cabd4b241c7e90cc2fd' 'TangKey source and build instructions: https://github.com/majhaw/TangKey' > "$stage/assets/licenses/OpenSSL-SOURCE.txt"
cp "$repo/LICENSE" "$stage/assets/licenses/TangKey-LICENSE.txt"
rm -rf "$out"
mkdir -p "$(dirname "$out")"
mv "$stage" "$out"
 > "$work/product-unexpected-$abi.txt" || true
  test ! -s "$work/product-unexpected-$abi.txt"
  "$toolchain/llvm-strip" --strip-unneeded "$product"
  cp "$src/LICENSE.txt" "$stage/assets/licenses/OpenSSL-LICENSE.txt"
  echo "Verified native ABI: $abi"
  rm -rf "$src"
done
printf '%s\n' 'OpenSSL 4.1.0 (Apache-2.0)' "Source: $base/openssl-4.1.0.tar.gz" 'SHA-256: 50c17baf54cb008f6ce42d50deb4b28050a1aad711636cabd4b241c7e90cc2fd' 'TangKey source and build instructions: https://github.com/majhaw/TangKey' > "$stage/assets/licenses/OpenSSL-SOURCE.txt"
cp "$repo/LICENSE" "$stage/assets/licenses/TangKey-LICENSE.txt"
rm -rf "$out"
mkdir -p "$(dirname "$out")"
mv "$stage" "$out"
