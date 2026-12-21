#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
"${JAVAC:-javac}" -proc:none --release 8 -encoding UTF-8 -d "$classes" ui/ReleaseInfo.java tests/ReleaseInfoTest.java
"${JAVA:-java}" -cp "$classes" app.morphe.extension.tiktok.download.ReleaseInfoTest
python3 -B -m unittest discover -s tests -p 'test_manifest.py'
