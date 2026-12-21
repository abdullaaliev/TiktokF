#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
"${JAVAC:-javac}" -proc:none --release 8 -encoding UTF-8 -d "$work" video/TikTokLink.java video/tests/Links.java
"${JAVA:-java}" -cp "$work" dev.tiktokf.video.Links
