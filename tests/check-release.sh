#!/bin/sh
set -eu
umask 077
cd "$(dirname "$0")/.."
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
stable="${TIKTOKF_STABLE_OUT:-out}"
app="$stable/TiktokF-v1.3.1-arm64.apk"
old="$stable/TiktokF-v1.3.0-arm64.apk"
helper=out/TiktokF-Check-1.9.apk
you="$stable/TiktokF-You-1.0-47.9.3-arm64.apk"
fix="$stable/TiktokF-You-1.0.1-47.9.3-arm64.apk"
"${JAVAC:-javac}" -proc:none --release 8 -encoding UTF-8 -d "$dir" \
    diagnostic/Delta.java diagnostic/Recovery.java diagnostic/InstallProfile.java \
    diagnostic/YouUpdate.java tests/YouUpdateTest.java \
    tests/InstallProfileTest.java tests/DeltaTest.java tests/RecoveryTest.java
"${JAVA:-java}" -cp "$dir" dev.tiktokf.check.InstallProfileTest
"${JAVA:-java}" -Xmx96m -cp "$dir" dev.tiktokf.check.YouUpdateTest "$you" "$fix" "$helper"
"${JAVA:-java}" -Xmx96m -cp "$dir" dev.tiktokf.check.RecoveryTest "$you" "$helper"
if ! unzip -Z1 "$helper" | grep -qx 'assets/blocksFix.bin'; then
    exit 0
fi
"${JAVA:-java}" -Xmx96m -cp "$dir" dev.tiktokf.check.RecoveryTest "$fix" "$helper"
"${JAVA:-java}" -Xmx512m -cp "$dir" dev.tiktokf.check.RecoveryTest out/TiktokF-v1.3.2-47.9.3-arm64.apk "$helper"
if test -f "$app"; then
    "${JAVA:-java}" -Xmx512m -cp "$dir" dev.tiktokf.check.RecoveryTest "$app" "$helper"
fi
if test -f "$app" && test -f "$old"; then
    unzip -p "$helper" assets/delta.bin > "$dir/delta.bin"
    "${JAVA:-java}" -Xmx512m -cp "$dir" dev.tiktokf.check.DeltaTest "$dir/delta.bin" "$app" "$old"
fi
