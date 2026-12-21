# SPDX-License-Identifier: GPL-3.0-only
"""Append the two launcher resources to the pinned, merged Android table.

All existing package, type, entry, key and string indices keep their values.
No resource names belonging to another package are used or repurposed.
"""
from struct import pack, pack_into, unpack_from
from xml.etree import ElementTree

from manifest import resource_names

LABEL = 0x7f11ab08
SHORTCUT = 0x7f150020
XML = 'res/xml/tiktokf_preferences.xml'


def check(ok):
    if not ok:
        raise ValueError('Unexpected launcher resource table for 47.9.3')


def chunks(data, start):
    while start < len(data):
        kind, header, length = unpack_from('<HHI', data, start)
        check(8 <= header <= length <= len(data)-start and length % 4 == 0)
        yield kind, header, start, data[start:start+length]
        start += length
    check(start == len(data))


def sized(data):
    pack_into('<I', data, 4, len(data))
    return data


def append_pool(data, additions):
    count, styles, flags, first, style = unpack_from('<5I', data, 8)
    check(flags == 0x100 and first == 28+4*(count+styles))
    check((not styles and not style) or (styles and first <= style <= len(data)))
    end = style or len(data)
    offsets, strings = bytearray(), bytearray()
    for value in additions:
        raw = value.encode('utf-8')
        n = len(value.encode('utf-16le'))//2
        check(0 < n <= len(raw) < 128)
        offsets.extend(pack('<I', end-first+len(strings)))
        strings.extend(bytes((n,len(raw))) + raw + b'\0')
    strings.extend(bytes(-len(strings) % 4))
    pos = 28+4*count
    result = bytearray(data[:pos]) + offsets + data[pos:end] + strings + data[end:]
    pack_into('<I', result, 8, count+len(additions))
    pack_into('<II', result, 20, first+len(offsets), end+len(offsets)+len(strings) if style else 0)
    return sized(result), count


def main_package(data, string_index):
    types, _, keys, public, offset = unpack_from('<5I', data, 268)
    check(types == 288 and offset == 0)
    result = bytearray(data[:288])
    key_index = None
    entries = {17: LABEL & 0xffff, 21: SHORTCUT & 0xffff}
    defaults, specs = set(), set()
    for kind, header, pos, block in chunks(data, 288):
        if pos == keys:
            check(kind == 1 and header == 28)
            block, key_index = append_pool(block, ('tiktokf_settings','tiktokf_preferences'))
            check(key_index == public)
            pack_into('<I', result, 280, public+2)
        elif kind in (0x201, 0x202) and block[8] in entries:
            typ, flags, _, count = unpack_from('<BBHI', block, 8)
            check(key_index is not None and flags == 0 and count == entries[typ])
            if kind == 0x202:
                check(header == 16 and len(block) == 16 + 4*count and typ not in specs)
                specs.add(typ)
                block = bytearray(block) + bytes(4)
            else:
                start, config = unpack_from('<II', block, 16)
                check(typ in specs and start == header+4*count and header == 20+config)
                default = not any(block[24:header])
                new_offset = len(block)-start if default else 0xffffffff
                block = bytearray(block[:start]) + pack('<I', new_offset) + block[start:]
                pack_into('<I', block, 16, start+4)
                if default:
                    check(typ not in defaults)
                    defaults.add(typ)
                    index = int(typ == 21)
                    block.extend(pack('<HHIHBBI', 8,0,key_index+index,8,0,3,string_index+index))
            pack_into('<I', block, 12, count+1)
            sized(block)
        result.extend(block)
    check(specs == defaults == set(entries))
    return sized(result)


def with_shortcut(data, source):
    original = resource_names(data)
    label = ElementTree.parse(source / 'res/values/strings.xml').find("./string[@name='tiktokf_settings']")
    check(label is not None and label.text)
    result = bytearray(data[:12])
    base, updated = None, False
    for kind, header, pos, block in chunks(data, 12):
        if kind == 1:
            check(pos == 12 and base is None and header == 28)
            block, base = append_pool(block, (label.text, XML))
        elif kind == 0x200 and unpack_from('<I', block, 8)[0] == 0x7f:
            check(not updated and base is not None and header == 288)
            block = main_package(block, base)
            updated = True
        result.extend(block)
    check(updated and resource_names(sized(result)) == original)
    return bytes(result)
