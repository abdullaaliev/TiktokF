#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
"${JAVAC:-javac}" -proc:none --release 8 -encoding UTF-8 -d "$classes" ui/ReleaseInfo.java tests/ReleaseInfoTest.java \
    diagnostic/SignInOptions.java tests/SignInOptionsTest.java \
    ui/WindowGate.java ui/PauseMode.java tests/WindowGateTest.java
"${JAVA:-java}" -cp "$classes" app.morphe.extension.tiktok.download.ReleaseInfoTest
"${JAVA:-java}" -cp "$classes" dev.tiktokf.check.SignInOptionsTest
"${JAVA:-java}" -cp "$classes" app.morphe.extension.tiktok.download.WindowGateTest
python3 -B -m unittest discover -s tests -p 'test_manifest.py'
