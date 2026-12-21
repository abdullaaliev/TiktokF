#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Only a disposable offline emulator. No TikTok, credentials or WhatsApp needed.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${JAVA_HOME:?Set JAVA_HOME}"
: "${ANDROID_SERIAL:?Set a disposable emulator serial}"
tools="${BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
sdk="$ANDROID_HOME/platforms/android-36/android.jar"
aar="build/outputs/aar/you-button-release.aar"
python3 -B tests/check-aar.py "$aar"
device() { "$ANDROID_HOME/platform-tools/adb" -s "$ANDROID_SERIAL" "$@"; }
[[ "$ANDROID_SERIAL" == emulator-* ]]
test "$(device shell getprop ro.boot.qemu | tr -d '\r')" = 1
test "$(device shell settings get global airplane_mode_on | tr -d '\r')" = 1
device shell dumpsys connectivity | grep 'Active default network: none' >/dev/null
test "$(device shell dumpsys account | grep -m1 'Accounts:' | tr -d ' \r')" = Accounts:0
test -z "$(device shell pm list packages dev.tiktokf.button.test | tr -d '\r')"
tmp=$(mktemp -d)
installed=0
cleanup() {
    if [[ $installed == 1 ]]; then device uninstall dev.tiktokf.button.test > /dev/null || true; fi
    rm -rf "$tmp"
}
trap cleanup EXIT
mkdir -p "$tmp/classes" "$tmp/assets" "$tmp/dex"
unzip -p "$aar" classes.jar > "$tmp/lib.jar"
for variant in medium high; do
    dim=720x1280
    if [[ "$variant" == high ]]; then dim=1080x1920; fi
    "${FFMPEG:-ffmpeg}" -loglevel error -f lavfi -i "testsrc2=size=$dim:rate=12:duration=1" \
        -c:v libx264 -pix_fmt yuv420p -crf 25 -preset ultrafast "$tmp/assets/$variant.mp4"
done
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -proc:none -cp "$sdk:$tmp/lib.jar" \
    -d "$tmp/classes" tests/Sample.java tests/ButtonTest.java
"$JAVA_HOME/bin/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 29 --lib "$sdk" \
    --output "$tmp/dex" "$tmp/classes"/dev/tiktokf/button/test/*.class "$tmp/lib.jar"
"$tools/aapt2" link --manifest tests/AndroidManifest.xml -A "$tmp/assets" -I "$sdk" -o "$tmp/app.apk"
zip -qj "$tmp/app.apk" "$tmp/dex/classes.dex"
"$tools/zipalign" -P 16 4 "$tmp/app.apk" "$tmp/aligned.apk"
# A disposable test key is generated locally. Never use the app publisher's key here.
"$JAVA_HOME/bin/keytool" -genkeypair -keystore "$tmp/test.p12" -alias fixture \
    -dname 'CN=OfflineFixture' -keyalg EC -storepass fixture -validity 1 >/dev/null 2>&1
"$tools/apksigner" sign --ks "$tmp/test.p12" --ks-pass pass:fixture --out "$tmp/test.apk" "$tmp/aligned.apk"
device install -t "$tmp/test.apk"
installed=1
device shell am instrument -w dev.tiktokf.button.test/.ButtonTest | tee "$tmp/report"
grep -q 'button=passed ' "$tmp/report"
