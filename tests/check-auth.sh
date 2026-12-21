#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Exercise the release scanner without a TikTok APK or an account. Fixtures are
# throwaway unsigned ZIPs, created from two dummy Java classes and a no-op stub.
set -eu
umask 077
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Please set ANDROID_HOME}"
: "${JAVA_HOME:?Please set JAVA_HOME}"
BUILD_TOOLS=${BUILD_TOOLS:-"$ANDROID_HOME/build-tools/36.0.0"}
export PATH="$JAVA_HOME/bin:$PATH"
test -f tools/morphe.jar || { echo 'Prepare dependencies first with python3 prepare.py' >&2; exit 1; }
tmp=$(mktemp -d)
tmp=$(cd "$tmp" && pwd)
trap 'rm -rf "$tmp"' EXIT
cp=tools/morphe.jar
"${JAVAC:-javac}" -proc:none -cp "$cp" -d "$tmp" tests/AuthSurfaceTest.java
cat > "$tmp/WebFont.java" <<'JAVA'
package app.morphe.extension.tiktok.font;
public final class WebFont {
    public static int marker;
    public static int read() {return 1;}
    public static class Inner {public static int marker;}
}
JAVA
fixture() {
    target="$tmp/$1"
    mkdir "$target"
    cat >"$tmp/Example.java" <<JAVA
package sample;
import app.morphe.extension.tiktok.font.WebFont;
class EmailWebView {public static int style(){return $2;}}
class LoginForm {public static int label(){return 3;}}
class Outside {public static int value(){return $3;}}
JAVA
    "${JAVAC:-javac}" -proc:none --release 8 -d "$target" "$tmp/Example.java" "$tmp/WebFont.java"
    (cd "$target" && zip -q -r "$tmp/$1.jar" sample app)
    "$BUILD_TOOLS/d8" --min-api 26 --lib "$ANDROID_HOME/platforms/android-36/android.jar" \
        --output "$tmp/$1.zip" "$tmp/$1.jar"
}
fixture original 1 0
fixture changed 2 0
fixture method 1 'WebFont.read()'
fixture field 1 'WebFont.marker'
fixture inner 1 'WebFont.Inner.marker'
probe() {
    name=$1
    # Even two identical samples must be rejected as a release, since neither
    # contains the expected original app. The comparison counts distinguish them.
    if "$JAVA_HOME/bin/java" -cp "$cp:$tmp" AuthSurfaceTest "$tmp/original.zip" "$tmp/$name.zip" >"$tmp/result" 2>&1; then
        echo 'Unexpected acceptance of a synthetic fixture' >&2
        exit 1
    fi
    grep -Fq 'Login classes 1, methods 2. Web classes 1, methods 2.' "$tmp/result" ||
        { cat "$tmp/result"; exit 1; }
    grep -Fq "Changed or added $2, absent 0, ARM64 libraries 0, direct optional references $3" "$tmp/result" ||
        { cat "$tmp/result"; exit 1; }
    grep -Fq 'Review the build profile and baseline' "$tmp/result"
    printf '%s recognized, incomplete fixture rejected\n' "$name"
}
probe original 0 0
probe changed 1 0
probe method 0 1
probe field 0 1
probe inner 0 1
