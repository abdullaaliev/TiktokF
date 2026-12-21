#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Offline. Input files must be the exact, already published pair.
set -euo pipefail
umask 077
[[ $# == 2 ]] || { echo 'Expected the original You 5.2 and TiktokF You 1.0.1 APKs.' >&2; exit 2; }
base=$1
release=$2
root=$(cd "$(dirname "$0")/../.." && pwd)
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${JAVA_HOME:?Set JAVA_HOME}"
tools="${BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
cli="${CLI:-$root/tools/morphe.jar}"
check() {
    test "$(shasum -a 256 "$1" | cut -d' ' -f1)" = "$2" || {
        echo 'Unexpected input. Do not draw conclusions about a different build.' >&2
        exit 1
    }
}
check "$base" 493d9a5bd318cf11fc817ee3908f57f93ff98e72fda50cce1d16ad8dedc67fda
check "$release" 90da4ed0defd95d190bb2fb5bc9b10fb138b2f2333acddbf11d39568540a8392
check "$cli" 75553a93e8fe8e12032a0e0ce1129191a8acd6e8198362e43dc2611214e5ead0
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
inspect() {
    "$tools/apksigner" verify --min-sdk-version 37 --max-sdk-version 37 --print-certs "$1" >"$tmp/$2.cert"
    grep -Fq "Signer #1 certificate SHA-256 digest: $3" "$tmp/$2.cert"
    "$tools/aapt2" dump permissions "$1" >"$tmp/$2.permissions"
    "$tools/aapt2" dump badging "$1" >"$tmp/$2.info"
    grep -Fq "package: name='com.zhiliaoapp.musically' versionCode='$4' versionName='47.9.3'" "$tmp/$2.info"
    printf '%s  Android versionCode %s  certificate SHA-256 %s\n' "$2" "$4" "$3"
    unzip -p "$1" classes3.dex >"$tmp/$2.dex"
}
inspect "$base" You 54ae4101cf1b18658c3b1cf0a49bea4d28a3b053a9622251dba92f74fc54dec7 2024709030
inspect "$release" TiktokF 3e1c5ee31e60d6ae5828d6cb9d6129857779e72176780e238df850412033d0eb 2024801031
cmp "$tmp/You.permissions" "$tmp/TiktokF.permissions"
unzip -p "$release" classes59.dex > "$tmp/panel.dex"
"${JAVAC:-$JAVA_HOME/bin/javac}" -encoding UTF-8 -proc:none -cp "$cli" -d "$tmp" "$root/you/tests/ComparePlayer.java"
"$JAVA_HOME/bin/java" -Xmx2400m -cp "$cli:$tmp" ComparePlayer "$tmp/You.dex" "$tmp/TiktokF.dex" "$tmp"
python3 -B "$root/you/compare.py" "$base" "$release" "$tmp/TiktokF.dex" "$tmp/panel.dex"
echo 'Verified the two files only. No account or server was used.'
