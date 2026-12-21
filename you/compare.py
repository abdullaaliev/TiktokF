#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Audit every APK entry, including native libraries and AndroidManifest.xml."""
import re
import sys
from pathlib import Path
from zipfile import ZipFile
from package_version import MANIFEST, release_manifest


def require(test, label):
    if not test:
        raise ValueError(label)


def contents(z):
    names = z.namelist()
    require(len(names) == len(set(names)), 'Duplicate ZIP entry')
    return {s for s in names if not re.fullmatch(
        r'META-INF/(MANIFEST\.MF|[A-Za-z0-9_-]+\.(?:RSA|DSA|EC|SF))', s, re.I)}


def verify(original, signed, player, panel):
    with ZipFile(original) as a, ZipFile(signed) as b:
        old, new = contents(a), contents(b)
        # apksigner discards the previous distributor's source stamp when re-signing.
        require('stamp-cert-sha256' in old and 'stamp-cert-sha256' not in new, 'Source stamp')
        old.remove('stamp-cert-sha256')
        require('classes59.dex' not in old and new == old | {'classes59.dex'}, 'Unexpected payload')
        require(b.read('classes3.dex') == Path(player).read_bytes(), 'Wrong controller')
        require(b.read('classes59.dex') == Path(panel).read_bytes(), 'Wrong module')
        require(b.read(MANIFEST) == release_manifest(a.read(MANIFEST)), 'Unexpected manifest change')
        for name in sorted(old - {'classes3.dex', MANIFEST}):
            require(a.getinfo(name).compress_type == b.getinfo(name).compress_type, name)
            with a.open(name) as left, b.open(name) as right:
                while True:
                    x = left.read(1024 * 1024)
                    require(x == right.read(1024 * 1024), name)
                    if not x:
                        break
        print(f'Verified {len(old)-2} unchanged entries, versionCode, one edited DEX and one new DEX')


if __name__ == '__main__':
    verify(*sys.argv[1:])
