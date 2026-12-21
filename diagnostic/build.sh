#!/bin/sh
set -eu
umask 077
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME first}"
: "${JAVA_HOME:?Set JAVA_HOME first}"
tools="${BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
android="$ANDROID_HOME/platforms/android-36/android.jar"
src=diagnostic
keys="${TIKTOKF_SIGNING_DIR:-.signing}"
stable="${TIKTOKF_STABLE_OUT:-out}"
mkdir -p work out
tmp=$(mktemp -d "$PWD/work/check.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
you="$stable/TiktokF-You-1.0-47.9.3-arm64.apk"
fixed="$stable/TiktokF-You-1.0.1-47.9.3-arm64.apk"
python3 "$src/you_delta.py" "$you" "$fixed" "$tmp/assets/you.bin"
python3 "$src/blocks.py" "$you" "$tmp/assets"
test -s "$tmp/assets/blocksYou.bin"
if test "${TIKTOKF_CHECK_FULL:-0}" = 1; then
    python3 "$src/blocks.py" "$fixed" "$tmp/assets"
    python3 "$src/blocks.py" out/TiktokF-v1.3.2-47.9.3-arm64.apk "$tmp/assets"
    test -s "$tmp/assets/blocks479.bin"
    set -- "$stable/TiktokF-v1.3.1-arm64.apk" "$tmp/assets"
    if test -f "$stable/TiktokF-v1.3.0-arm64.apk"; then
        set -- "$@" "$stable/TiktokF-v1.3.0-arm64.apk"
    fi
    python3 "$src/blocks.py" "$@"
    test -s "$tmp/assets/blocks.bin"
fi
"$tools/aapt2" compile --dir "$src/res" -o "$tmp/res.zip"
"$tools/aapt2" link --manifest "$src/AndroidManifest.xml" -I "$android" -A "$tmp/assets" -0 bin -o "$tmp/app.apk" "$tmp/res.zip"
"${JAVAC:-$JAVA_HOME/bin/javac}" -proc:none --release 8 -encoding UTF-8 -cp "$android" -d "$tmp/classes" "$src"/Check.java "$src"/InstallProfile.java "$src"/Recovery.java "$src"/Delta.java "$src"/YouUpdate.java "$src"/SignIn.java "$src"/SignInOptions.java
"$JAVA_HOME/bin/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 29 --lib "$android" --output "$tmp/dex" "$tmp/classes"/dev/tiktokf/check/*.class
zip -qj "$tmp/app.apk" "$tmp/dex/classes.dex"
"$tools/zipalign" -P 16 4 "$tmp/app.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$keys/tiktokf.p12" --ks-key-alias tiktokf --ks-pass "file:$keys/password" --v4-signing-enabled false --out "$tmp/check.apk" "$tmp/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$tmp/check.apk" > "$tmp/verification.txt"
grep -q -F "Signer #1 certificate SHA-256 digest: $(cat "$keys/cert.sha256")" "$tmp/verification.txt"
"$tools/aapt2" dump permissions "$tmp/check.apk" > "$tmp/permissions.txt"
test "$(grep -c '^uses-permission:' "$tmp/permissions.txt")" -eq 1
grep -q 'android.permission.REQUEST_INSTALL_PACKAGES' "$tmp/permissions.txt"
cat "$tmp/permissions.txt"
cp "$tmp/check.apk" out/TiktokF-Check-1.9.apk
cd out
shasum -a 256 TiktokF-Check-1.9.apk > TiktokF-Check-1.9.apk.sha256
cat TiktokF-Check-1.9.apk.sha256
