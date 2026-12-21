#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Assign an increasing Android build number to the TiktokF You release line."""
from pathlib import Path
from struct import pack_into, unpack_from
from sys import argv
from zipfile import ZipFile

YOU_10 = 2024709030
TIKTOKF_131 = 2024801030
YOU_101 = TIKTOKF_131 + 1
MANIFEST = 'AndroidManifest.xml'


def require(condition, message):
    if not condition:
        raise ValueError(message)


def version(data):
    """Return the location and value of the root android:versionCode attribute.

    Two nested metadata values also contain the old number. They describe the
    actual client base and must stay untouched.
    """
    require(unpack_from('<HHI', data) == (3, 8, len(data)), 'Expected binary Android XML')
    pos = 8
    ids = ()
    while pos < len(data):
        kind, header, size = unpack_from('<HHI', data, pos)
        require(8 <= header <= size and pos + size <= len(data), 'Bad XML chunk')
        if kind == 0x180:
            require(header == 8 and size % 4 == 0 and not ids, 'Invalid XML resource map')
            ids = unpack_from(f'<{(size - header) // 4}I', data, pos + header)
        if kind == 0x102:
            require(ids and header == 16 and size >= header + 20, 'Expected manifest root')
            start, stride, count = unpack_from('<HHH', data, pos + header + 8)
            require(start == 20 and stride == 20 and header + start + count * stride == size,
                    'Invalid manifest attributes')
            found = []
            for idx in range(count):
                offset = pos + header + start + idx * stride
                ns, key, raw, n, zero, typ, code = unpack_from('<IIIHBBI', data, offset)
                if key < len(ids) and ids[key] == 0x0101021b:
                    require(ns != 0xffffffff and raw == 0xffffffff and (n, zero, typ) == (8, 0, 16),
                            'Expected a decimal Android version code')
                    found.append((offset + 16, code))
            require(len(found) == 1, 'No unique android:versionCode on the root element')
            return found[0]
        pos += size
    raise ValueError('No root element')


def release_manifest(data):
    offset, code = version(data)
    require(code == YOU_10 and code < YOU_101 <= 2100000000, 'Unexpected version sequence')
    result = bytearray(data)
    pack_into('<I', result, offset, YOU_101)
    require(version(result) == (offset, YOU_101), 'Unexpected resulting version')
    return bytes(result)


if __name__ == '__main__':
    with ZipFile(argv[1]) as apk:
        payload = release_manifest(apk.read(MANIFEST))
    with Path(argv[2]).open('xb') as output:
        output.write(payload)
    print(f'Android versionCode {YOU_10} -> {YOU_101}, TikTok base retained')
