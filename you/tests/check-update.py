#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Only the install version and signatures may differ between You 1.0 and 1.0.1."""
import sys
from pathlib import Path
from struct import pack
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from compare import contents, require
from package_version import MANIFEST, YOU_10, YOU_101, TIKTOKF_131, release_manifest, version


def check(previous, update):
    with ZipFile(previous) as old, ZipFile(update) as new:
        names = contents(old)
        require(names == contents(new), 'APK entries changed')
        require({MANIFEST, 'classes3.dex', 'classes59.dex'} <= names, 'Missing files')
        before = old.read(MANIFEST)
        after = new.read(MANIFEST)
        offset, number = version(before)
        require(number == YOU_10 < TIKTOKF_131 < YOU_101, 'Invalid version sequence')
        require(version(after) == (offset, YOU_101), 'Unexpected version')
        require(after == before[:offset]+pack('<I', YOU_101)+before[offset+4:], 'Other manifest edits')
        require(release_manifest(before) == after, 'Manifest not reproducible')
        try:
            release_manifest(after)
        except ValueError:
            pass
        else:
            raise ValueError('Accepted an already updated base')
        for entry in sorted(names - {MANIFEST}):
            with old.open(entry) as source, new.open(entry) as candidate:
                while True:
                    chunk = source.read(262144)
                    require(chunk == candidate.read(262144), entry)
                    if not chunk:
                        break
        print(f'Only versionCode changed in payload. {len(names)-1} identical entries.')


if __name__ == '__main__':
    check(*sys.argv[1:])
