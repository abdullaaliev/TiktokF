#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# For an offline, disposable AVD with the locally signed candidate already installed.
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${JAVA_HOME:?Set JAVA_HOME}"
: "${ANDROID_SERIAL:?Select a disposable offline Android emulator}"
: "${ANDROIDX_CORE:?Path to core-1.12.0.aar}"
tools="${BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
android="$ANDROID_HOME/platforms/android-36/android.jar"
keys="${TIKTOKF_SIGNING_DIR:-.signing}"
file="${TIKTOKF_YOU_OUT:-out}/TiktokF-You-1.0.1-47.9.3-arm64.apk"
javac="${JAVAC:-$JAVA_HOME/bin/javac}"
ffmpeg="${FFMPEG:-ffmpeg}"
device() { "$ANDROID_HOME/platform-tools/adb" -s "$ANDROID_SERIAL" "$@"; }
[[ "$ANDROID_SERIAL" == emulator-* ]]
test "$(device shell getprop ro.boot.qemu | tr -d '\r')" = 1
test "$(device shell settings get global airplane_mode_on | tr -d '\r')" = 1
device shell dumpsys connectivity | grep 'Active default network: none' >/dev/null
test "$(device shell dumpsys account | grep -m1 'Accounts:' | tr -d ' \r')" = Accounts:0
test "$(shasum -a 256 "$ANDROIDX_CORE" | cut -d' ' -f1)" = 42ffa7ca47d7ba8fe1d874c57ef9c7111bc41a2b0c0c21518a39e07d222ded8b
installed=$(device shell pm path com.zhiliaoapp.musically | tr -d '\r' | cut -d: -f2)
test "$(device shell sha256sum "$installed" | cut -d' ' -f1)" = "$(shasum -a 256 "$file" | cut -d' ' -f1)"
mkdir -p work
tmp=$(mktemp -d "$PWD/work/you-test.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex" "$tmp/prod" "$tmp/res/xml" "$tmp/assets"
for dim in 1080x1920 1280x720 360x640; do
    "$ffmpeg" -loglevel error -f lavfi -i "testsrc2=size=${dim}:rate=24:duration=2" \
        -f lavfi -i 'sine=frequency=500:sample_rate=44100:duration=2' -c:v libx264 -threads 3 \
        -pix_fmt yuv420p -crf 24 -preset ultrafast -c:a aac -b:a 96k -movflags +faststart "$tmp/assets/$dim.mp4"
done
"$ffmpeg" -loglevel error -i "$tmp/assets/1280x720.mp4" -c:v copy -an "$tmp/assets/silent.mp4"
cat > "$tmp/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="dev.tiktokf.you.fixture">
 <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="36"/>
 <queries><package android:name="com.zhiliaoapp.musically"/></queries>
 <instrumentation android:name="dev.tiktokf.you.YouTest" android:targetPackage="dev.tiktokf.you.fixture"/>
 <application android:label="Local video checks" android:allowBackup="false" android:testOnly="true">
    <provider android:name="androidx.core.content.FileProvider" android:authorities="dev.tiktokf.you.fixture.fileprovider" android:exported="false" android:grantUriPermissions="true">
      <meta-data android:name="android.support.FILE_PROVIDER_PATHS" android:resource="@xml/paths"/>
    </provider>
 </application>
</manifest>
XML
echo '<paths><external-cache-path name="external_cache_path" path="."/></paths>' > "$tmp/res/xml/paths.xml"
"$tools/aapt2" compile --dir "$tmp/res" -o "$tmp/resources.zip"
"$tools/aapt2" link --manifest "$tmp/AndroidManifest.xml" -I "$android" -A "$tmp/assets" -o "$tmp/app.apk" "$tmp/resources.zip"
"$javac" -proc:none --release 8 -encoding UTF-8 -cp "$android" -d "$tmp/prod" you/src/*.java
"$javac" -proc:none --release 8 -encoding UTF-8 -cp "$android:$tmp/prod" -d "$tmp/classes" you/tests/YouTest.java
unzip -p "$ANDROIDX_CORE" classes.jar >"$tmp/androidx.jar"
"$JAVA_HOME/bin/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 29 --lib "$android" \
    --classpath "$tmp/prod" --output "$tmp/dex" "$tmp/classes"/dev/tiktokf/you/*.class "$tmp/androidx.jar"
# Only production DEX from the signed file is included. $tmp/prod is compile-time only.
unzip -p "$file" classes59.dex > "$tmp/dex/classes2.dex"
zip -qj "$tmp/app.apk" "$tmp/dex/classes.dex" "$tmp/dex/classes2.dex"
"$tools/zipalign" -P 16 4 "$tmp/app.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$keys/tiktokf.p12" --ks-key-alias tiktokf --ks-pass "file:$keys/password" \
    --v4-signing-enabled false --out "$tmp/test.apk" "$tmp/aligned.apk"
device install -r -t "$tmp/test.apk"
device shell am instrument -w dev.tiktokf.you.fixture/dev.tiktokf.you.YouTest | tee "$tmp/report"
grep -Fq 'tests=passed 89' "$tmp/report"
