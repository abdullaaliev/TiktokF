#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Fail the build if the panel accidentally includes the standalone APK adapter."""
from hashlib import sha256
from io import BytesIO
from pathlib import Path
from sys import argv
from xml.etree import ElementTree
from zipfile import ZipFile


def check(condition, message):
    if not condition:
        raise ValueError(message)


def validate(path):
    with ZipFile(path) as archive:
        expected = {'R.txt', 'AndroidManifest.xml', 'classes.jar',
                    'META-INF/com/android/build/gradle/aar-metadata.properties'}
        check(len(archive.namelist()) == len(expected) and set(archive.namelist()) == expected,
              'Unexpected archive contents')
        manifest = ElementTree.fromstring(archive.read('AndroidManifest.xml'))
        check(manifest.tag == 'manifest' and [node.tag for node in manifest.iter()] ==
              ['manifest', 'uses-sdk'], 'Library must not add components or permissions')
        with ZipFile(BytesIO(archive.read('classes.jar'))) as jar:
            names = [info.filename for info in jar.infolist() if not info.is_dir()]
            check(len(names) == len(set(names)), 'Duplicate class')
            prefix = 'dev/tiktokf/you/'
            check({prefix + 'DownloadPanel.class', prefix + 'YouButton.class'} <= set(names), 'Missing UI')
            for name in names:
                check(name.endswith('.class') and name[:-6].split('$', 1)[0] in
                      {prefix + 'DownloadPanel', prefix + 'YouButton'}, 'Unexpected class ' + name)
                data = jar.read(name)
                for symbol in (b'java/net/', b'android/accounts/', b'android/webkit/',
                               b'android/service/autofill/', b'android/accessibilityservice/',
                               b'android/credentials/', b'java/lang/reflect/', b'com/ss/android/'):
                    check(symbol not in data, 'Unexpected dependency in ' + name)
    print(len(names), 'UI classes. No permissions or manifest components.')
    print(sha256(path.read_bytes()).hexdigest(), path.name)


if __name__ == '__main__':
    validate(Path(argv[1]) if len(argv) == 2 else Path(__file__).resolve().parents[1]
             / 'build/outputs/aar/you-button-release.aar')
