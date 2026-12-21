#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
set -eu
umask 077
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${JAVA_HOME:?Set JAVA_HOME}"
tools="${BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
android="$ANDROID_HOME/platforms/android-36/android.jar"
keys="${TIKTOKF_SIGNING_DIR:-.signing}"
out="${TIKTOKF_VIDEO_OUT:-out}"
name=TiktokF-Video-1.0.apk
mkdir -p work "$out"
tmp=$(mktemp -d "$PWD/work/video.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex" "$tmp/src"
"$tools/aapt2" compile --dir video/res -o "$tmp/res.zip"
"$tools/aapt2" link --manifest video/AndroidManifest.xml -I "$android" --java "$tmp/src" \
    -o "$tmp/app.apk" "$tmp/res.zip"
"${JAVAC:-$JAVA_HOME/bin/javac}" -proc:none --release 8 -encoding UTF-8 -cp "$android" \
    -d "$tmp/classes" video/*.java "$tmp/src/dev/tiktokf/video/R.java"
"$JAVA_HOME/bin/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 29 \
    --lib "$android" --output "$tmp/dex" "$tmp/classes"/dev/tiktokf/video/*.class
zip -qj "$tmp/app.apk" "$tmp/dex/classes.dex"
"$tools/zipalign" -P 16 4 "$tmp/app.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$keys/tiktokf.p12" --ks-key-alias tiktokf --ks-pass "file:$keys/password" \
    --v4-signing-enabled false --out "$tmp/video.apk" "$tmp/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$tmp/video.apk" >"$tmp/cert"
grep -Fq "Signer #1 certificate SHA-256 digest: $(cat "$keys/cert.sha256")" "$tmp/cert"
"$tools/zipalign" -c -P 16 4 "$tmp/video.apk"
"$tools/aapt2" dump permissions "$tmp/video.apk" >"$tmp/permissions"
grep -Fxq "package: dev.tiktokf.video" "$tmp/permissions"
if grep -q 'uses-permission' "$tmp/permissions"; then echo 'Unexpected permission' >&2; exit 1; fi
cp "$tmp/video.apk" "$out/$name"
(cd "$out" && shasum -a 256 "$name" > "$name.sha256" && cat "$name.sha256")
