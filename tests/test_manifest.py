# SPDX-License-Identifier: GPL-3.0-only
"""Test package preservation without redistributing any input APK."""
from pathlib import Path
from struct import pack, unpack_from
import unittest
from zipfile import ZipFile

from manifest import ORIGINAL, VERSION_ACTIVITY, resource_names, with_settings_screen
from shortcut import LABEL, SHORTCUT, XML, append_pool, with_shortcut

NONE = 0xffffffff
BASE = Path('input/TikTok-48.1.3.apk')
PREVIOUS = Path('out/TiktokF-v1.3.0-arm64.apk')


def example(package=ORIGINAL, applications=1, exported=0x01010010):
    names = ['name', 'exported'] + [f'attr{i}' for i in range(9)] + [
             'http://schemas.android.com/apk/res/android',
             'manifest', 'package', package, 'application', 'activity']
    strings = bytearray()
    offsets = []
    for value in names:
        offsets.append(len(strings))
        strings += pack('<H', len(value)) + value.encode('utf-16le') + b'\0\0'
    strings += bytes(-len(strings) % 4)
    start = 28 + 4*len(names)
    pool = (pack('<HHIIIIII', 1, 28, start+len(strings), len(names), 0, 0, start, 0)
            + pack(f'<{len(names)}I', *offsets) + strings)

    def element(tag, body=b'', attributes=b''):
        head = pack('<HHIIIIIHHHHHH', 0x102, 16, 36+len(attributes), 1, NONE, NONE,
                    names.index(tag), 20, 20, len(attributes)//20, 0, 0, 0)
        return head + attributes + body + pack('<HHIIIII', 0x103, 16, 24, 1, NONE, NONE, names.index(tag))

    resource_map = pack('<HHI11I', 0x180, 8, 52, 0x01010003, exported, *range(0x01010020, 0x01010029))
    data = resource_map + element('manifest', element('application', element('activity'))*applications,
                                  pack('<IIIHBBI', NONE, names.index('package'), names.index(package),
                                       8, 0, 3, names.index(package)))
    return pack('<HHI', 3, 8, 8+len(pool)+len(data)) + pool + data


def node_list(raw):
    pos = 8+unpack_from('<I', raw, 12)[0]
    nodes = []
    while pos < len(raw):
        size = unpack_from('<I', raw, pos+4)[0]
        if size < 8 or pos+size > len(raw):
            raise ValueError('bad chunk')
        nodes.append(raw[pos:pos+size])
        pos += size
    return nodes


class ManifestTest(unittest.TestCase):
    def assert_only_private_activity(self, original):
        output = with_settings_screen(original)
        self.assertEqual(len(output), unpack_from('<I', output, 4)[0])
        self.assertEqual(output.count(VERSION_ACTIVITY.encode('utf-16le')), 1)
        old, new = node_list(original), node_list(output)
        self.assertEqual(len(new), len(old)+2)
        idx = next(i for i, (left, right) in enumerate(zip(old, new)) if left != right)
        self.assertEqual(new[:idx]+new[idx+2:], old)
        start, end = new[idx:idx+2]
        self.assertEqual(unpack_from('<HHI', start), (0x102, 16, 76))
        self.assertEqual(unpack_from('<HHI', end), (0x103, 16, 24))
        self.assertEqual(unpack_from('<H', start, 28)[0], 2)
        self.assertEqual(unpack_from('<I', start, 20), unpack_from('<I', end, 20))
        self.assertEqual(unpack_from('<BI', start, 51), (3, unpack_from('<I', original, 16)[0]))
        exported_idx = unpack_from('<I', start, 60)[0]
        self.assertEqual(unpack_from('<I', new[0], 8+4*exported_idx)[0], 0x01010010)
        self.assertEqual(unpack_from('<BI', start, 71), (0x12, 0))
        with self.assertRaises(ValueError):
            with_settings_screen(output)

    def test_existing_nodes_unchanged(self):
        self.assert_only_private_activity(example())

    def test_wrong_package(self):
        with self.assertRaises(ValueError):
            with_settings_screen(example('dev.tiktokf.android.fold'))

    def test_application_required_once(self):
        for count in (0, 2):
            with self.subTest(count=count), self.assertRaises(ValueError):
                with_settings_screen(example(applications=count))

    def test_wrong_attribute_id(self):
        with self.assertRaises(ValueError):
            with_settings_screen(example(exported=0x0101000e))

    def test_wrong_size(self):
        with self.assertRaises(ValueError):
            with_settings_screen(example()[:-1])

    def test_launcher_required_for_static_shortcut(self):
        with self.assertRaises(ValueError):
            with_settings_screen(example(), SHORTCUT)

    def test_utf8_pool_preserves_styles(self):
        # The first offset is a string. The second one belongs to a style.
        prefix = pack('<HHIIIIII', 1,28,44,1,1,0x100,36,40)
        old = prefix + pack('<II',0,0) + b'\1\1A\0' + bytes([255])*4
        output, index = append_pool(old, ('Настройки', XML))
        self.assertEqual(index, 1)
        count, styles, _, first, style = unpack_from('<5I', output, 8)
        self.assertEqual((count, styles, first), (3,1,44))
        self.assertEqual(output[style:], old[40:])
        positions = unpack_from('<4I', output, 28)
        self.assertEqual(positions[:2], (0,4))
        self.assertEqual(positions[3], 0)
        self.assertEqual(output[first:first+4], old[36:40])
        self.assertEqual(output[first+4:first+6], bytes([9,18]))
        with self.assertRaises(ValueError):
            append_pool(old, ('x'*128,))

    @unittest.skipUnless(BASE.is_file(), 'optional source APK missing')
    def test_launcher_binding(self):
        with ZipFile(BASE) as apk:
            original = apk.read('AndroidManifest.xml')
        output = with_settings_screen(original, SHORTCUT)
        previous, current = node_list(original), node_list(output)
        self.assertEqual(len(current), len(previous)+4)
        new_nodes = []
        i = 0
        for node in current:
            if i < len(previous) and node == previous[i]:
                i += 1
            else:
                new_nodes.append(node)
        self.assertEqual(i,len(previous))
        metadata, _, screen, _ = new_nodes
        self.assertEqual(unpack_from('<BI',metadata,71), (1,SHORTCUT))
        self.assertEqual(unpack_from('<H',screen,28)[0],4)
        self.assertEqual(unpack_from('<BI',screen,71), (0x12,0))
        self.assertEqual(unpack_from('<BI',screen,111), (0x12,NONE))
        self.assertEqual(output.count('android.app.shortcuts'.encode('utf-16le')),1)
        with self.assertRaises(ValueError):
            with_settings_screen(output, SHORTCUT)

    @unittest.skipUnless(BASE.is_file(), 'optional source APK missing')
    def test_unmerged_resources_rejected(self):
        # The original and the patcher's merged table use different key headers.
        with ZipFile(BASE) as apk:
            with self.assertRaisesRegex(ValueError, 'launcher resource table'):
                with_shortcut(apk.read('resources.arsc'),Path('ui/icon'))

    @unittest.skipUnless(PREVIOUS.is_file(), 'optional merged file missing')
    def test_shortcut_resources_are_additive(self):
        with ZipFile(PREVIOUS) as apk:
            original = apk.read('resources.arsc')
        source = Path('ui/icon')
        result = with_shortcut(original,source)
        self.assertEqual(resource_names(original),resource_names(result))
        self.assertIn(XML.encode(), result)
        self.assertIn('Настройки'.encode(), result)
        ids = (source/'stable-ids.txt').read_text()
        self.assertIn(f'string/tiktokf_settings = 0x{LABEL:x}',ids)
        self.assertIn(f'xml/tiktokf_preferences = 0x{SHORTCUT:x}',ids)
        with self.assertRaises(ValueError):
            with_shortcut(result, source)

    @unittest.skipUnless(BASE.is_file(), 'optional source APK missing')
    def test_base_input(self):
        with ZipFile(BASE) as apk:
            self.assert_only_private_activity(apk.read('AndroidManifest.xml'))
            raw = apk.read('resources.arsc')
        packages, links = resource_names(raw)
        self.assertEqual((len(packages), len(links)), (13, 90))
        self.assertEqual(packages[0x7f], ORIGINAL)
        wrong = raw.replace(ORIGINAL.encode('utf-16le'), ('x'+ORIGINAL[1:]).encode('utf-16le'))
        with self.assertRaises(ValueError):
            resource_names(wrong)
