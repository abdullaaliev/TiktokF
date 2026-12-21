#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${JAVA_HOME:?Set JAVA_HOME}"
tools="${BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
android="$ANDROID_HOME/platforms/android-36/android.jar"
keys="${TIKTOKF_SIGNING_DIR:-.signing}"
out="${TIKTOKF_YOU_OUT:-out}"
base="${BASE_APK:-input/you52.apk}"
cli="${CLI:-tools/morphe.jar}"
javac="${JAVAC:-$JAVA_HOME/bin/javac}"
java="$JAVA_HOME/bin/java"
name=TiktokF-You-1.0.1-47.9.3-arm64.apk
check() {
    test "$(shasum -a 256 "$1" | cut -d' ' -f1)" = "$2" || {
        echo "Unexpected input: $1" >&2
        exit 1
    }
}
check "$base" 493d9a5bd318cf11fc817ee3908f57f93ff98e72fda50cce1d16ad8dedc67fda
check "$cli" 75553a93e8fe8e12032a0e0ce1129191a8acd6e8198362e43dc2611214e5ead0
mkdir -p work "$out"
test ! "$base" -ef "$out/$name"
tmp=$(mktemp -d "$PWD/work/you.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/tool" "$tmp/dex"
"$javac" -proc:none -encoding UTF-8 -cp "$cli" -d "$tmp/tool" you/Wire.java you/tests/ComparePlayer.java
unzip -p "$base" classes3.dex > "$tmp/original.dex"
"$java" -Xmx2800m -XX:ActiveProcessorCount=4 -cp "$cli:$tmp/tool" Wire "$tmp/original.dex" "$tmp/classes3.dex"
"$java" -Xmx2800m -XX:ActiveProcessorCount=4 -cp "$cli:$tmp/tool" ComparePlayer \
    "$tmp/original.dex" "$tmp/classes3.dex" "$tmp"
"$javac" -proc:none --release 8 -encoding UTF-8 -cp "$android" -d "$tmp/classes" you/src/*.java
"$java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 23 --lib "$android" \
    --output "$tmp/dex" "$tmp/classes"/dev/tiktokf/you/*.class
test ! -f "$tmp/dex/classes2.dex"
mv "$tmp/dex/classes.dex" "$tmp/classes59.dex"
python3 -B you/package_version.py "$base" "$tmp/AndroidManifest.xml"
cat "$base" > "$tmp/app.apk"
zip -qd "$tmp/app.apk" META-INF/MANIFEST.MF META-INF/BNDLTOOL.SF META-INF/BNDLTOOL.RSA
touch -t 202612210000 "$tmp/classes3.dex" "$tmp/classes59.dex" "$tmp/AndroidManifest.xml"
zip -Xqj "$tmp/app.apk" "$tmp/classes3.dex" "$tmp/classes59.dex" "$tmp/AndroidManifest.xml"
"$tools/zipalign" -P 16 4 "$tmp/app.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$keys/tiktokf.p12" --ks-key-alias tiktokf --ks-pass "file:$keys/password" \
    --v4-signing-enabled false --out "$tmp/signed.apk" "$tmp/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$tmp/signed.apk" > "$tmp/cert"
grep -Fq "Signer #1 certificate SHA-256 digest: $(cat "$keys/cert.sha256")" "$tmp/cert"
grep -E '^Verified using v[123] scheme.*true' "$tmp/cert"
"$tools/zipalign" -c -P 16 4 "$tmp/signed.apk"
python3 -B you/compare.py "$base" "$tmp/signed.apk" "$tmp/classes3.dex" "$tmp/classes59.dex"
"$tools/aapt2" dump badging "$tmp/signed.apk" > "$tmp/package"
grep -Fq "package: name='com.zhiliaoapp.musically' versionCode='2024801031' versionName='47.9.3'" "$tmp/package"
cp "$tmp/signed.apk" "$out/$name"
(cd "$out" && shasum -a 256 "$name" > "$name.sha256" && cat "$name.sha256")
