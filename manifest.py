"""Keep the base Android identity and add one private launcher settings screen."""
from struct import pack, unpack_from

ORIGINAL = 'com.zhiliaoapp.musically'
SETTINGS_PROVIDER = 'com.ss.android.common.multiprocess.SHARE_PROVIDER_AUTHORITY1233'
VERSION_ACTIVITY = 'app.morphe.extension.tiktok.download.VersionActivity'


def resource_names(data):
    """Read the base and split package names without rewriting the table."""
    if len(data) < 12 or unpack_from('<HHII', data) != (2, 12, len(data), 13):
        raise ValueError('Unexpected resource table')
    packages, libraries = {}, []

    def chunks(pos, end):
        while pos < end:
            if end-pos < 8:
                raise ValueError('Truncated resource chunk')
            kind, header, size = unpack_from('<HHI', data, pos)
            if not 8 <= header <= size <= end-pos or size % 4:
                raise ValueError('Invalid resource chunk')
            yield kind, pos, header, pos+size
            pos += size

    def package_name(pos):
        name = data[pos:pos+256].decode('utf-16le').rstrip('\0')
        if '\0' in name or not (name == ORIGINAL or name.startswith(ORIGINAL+'.df_')):
            raise ValueError('Unexpected resource package name')
        return name

    for kind, pos, header, end in chunks(12, len(data)):
        if kind != 0x0200:
            continue
        if header != 288:
            raise ValueError('Unexpected resource package header')
        ident, = unpack_from('<I', data, pos+8)
        if ident in packages:
            raise ValueError('Duplicate resource package ID')
        packages[ident] = package_name(pos+12)
        for nested, start, size, limit in chunks(pos+header, end):
            if nested != 0x0203:
                continue
            if size != 12 or limit-start-size != unpack_from('<I', data, start+8)[0]*260:
                raise ValueError('Invalid library table')
            for entry in range(start+size, limit, 260):
                libraries.append((unpack_from('<I', data, entry)[0], package_name(entry+4)))
    if (len(set(packages.values())) != 13 or packages.get(0x7f) != ORIGINAL
            or len(libraries) != 90 or any(packages.get(i) != name for i, name in libraries)):
        raise ValueError('Inconsistent package or library table')
    return packages, libraries


def with_settings_screen(data, launcher_resource=None):
    """Insert an internal screen and optionally a static shortcut on the launcher alias."""
    kind, hdr, total, pool, ph, size, count, styles, flags, start, style_pos = unpack_from('<HHIHHIIIIII', data)
    if (kind,hdr,total,pool,ph,styles,flags,start,style_pos) != (3,8,len(data),1,28,0,0,28+4*count,0):
        raise ValueError('Expected an unstyled UTF-16 Android XML string pool')
    offsets = list(unpack_from(f'<{count}I',data,hdr+ph))
    strings = bytearray(data[hdr+start:hdr+size])
    nodes = bytearray(data[hdr+size:])

    def read(index):
        pos = offsets[index]
        n, = unpack_from('<H',strings,pos)
        if n >= 32768:
            raise ValueError('Unexpected long string in manifest')
        return strings[pos+2:pos+2+2*n].decode('utf-16le')

    added = {}
    def add(text):
        if text not in added:
            added[text] = len(offsets)
            offsets.append(len(strings))
            encoded = text.encode('utf-16le')
            strings.extend(pack('<H',len(encoded)//2)+encoded+b'\0\0')
        return added[text]

    def make_element(name, attributes):
        mapped = unpack_from('<HHI', nodes)
        if mapped[0:2] != (0x0180, 8) or mapped[2] > len(nodes) or mapped[2] < 52:
            raise ValueError('Missing Android resource map')
        indices = {read(i): i for i in range(count)}
        android = indices['http://schemas.android.com/apk/res/android']
        element_idx = indices[name]
        none = 0xffffffff
        def attr(key, resource, typ, value):
            idx = indices[key]
            if 12+4*idx > mapped[2] or unpack_from('<I', nodes, 8+4*idx)[0] != resource:
                raise ValueError('Unexpected Android attribute')
            raw = value if typ == 3 else none
            return pack('<IIIHBBI', android, idx, raw, 8, 0, typ, value)
        body = b''.join(attr(*args) for args in attributes)
        return (pack('<HHIIIIIHHHHHH',0x102,16,36+len(body),0,none,none,element_idx,
                     20,20,len(attributes),0,0,0)
                + body + pack('<HHIIIII',0x103,16,24,0,none,none,element_idx))

    insert_at = None
    launcher_at = None
    launcher = False
    stack = []
    package = None
    if VERSION_ACTIVITY.encode("utf-16le") in strings:
        raise ValueError("Settings screen already declared")
    pos = 0
    while pos < len(nodes):
        tag, header, length = unpack_from('<HHI',nodes,pos)
        if length < header or header < 8 or pos+length > len(nodes):
            raise ValueError('Invalid XML chunk')
        if tag == 0x102:  # RES_XML_START_ELEMENT_TYPE
            ext = pos+header
            ei, first, stride, attrs = unpack_from('<IHHH',nodes,ext+4)
            element = read(ei)
            stack.append(element)
            if stack in (['manifest'], ['manifest','application','activity-alias','intent-filter','category']):
                if stride < 20 or ext+first+attrs*stride > pos+length:
                    raise ValueError('Invalid manifest attributes')
                for i in range(attrs):
                    p = ext+first+i*stride
                    key, raw, value_type, value = unpack_from('<II3xBI',nodes,p+4)
                    if (element == 'category' and read(key) == 'name' and value_type == 3
                            and read(value) == 'android.intent.category.LAUNCHER'):
                        launcher = True
                    if element == 'manifest' and read(key) == 'package':
                        if package is not None or value_type != 3:
                            raise ValueError('Invalid package name')
                        package = read(value)
                        if raw != 0xffffffff and read(raw) != package:
                            raise ValueError('Mismatched package name')
        elif tag == 0x103:
            if not stack or stack[-1] != read(unpack_from('<I',nodes,pos+header+4)[0]):
                raise ValueError('Unbalanced XML element')
            if stack == ['manifest', 'application']:
                if insert_at is not None:
                    raise ValueError('Duplicate application')
                insert_at = pos
            if stack == ['manifest','application','activity-alias'] and launcher:
                if launcher_at is not None:
                    raise ValueError('Duplicate launcher alias')
                launcher_at, launcher = pos, False
            stack.pop()
        pos += length

    if stack or package != ORIGINAL or pos != len(nodes):
        raise ValueError('Expected the original global Android manifest')
    if insert_at is None:
        raise ValueError('Missing application')
    # No URI handlers. Keep the destination private and separate from the feed
    # task so Android's static shortcut flags cannot clear a form or draft.
    attrs = [('name',0x01010003,3,add(VERSION_ACTIVITY)), ('exported',0x01010010,0x12,0)]
    if launcher_resource is not None:
        if launcher_at is None or 'android.app.shortcuts'.encode('utf-16le') in strings:
            raise ValueError('Expected a single launcher alias without shortcuts')
        attrs.extend([('taskAffinity',0x01010012,3,add('')),
                      ('excludeFromRecents',0x01010017,0x12,0xffffffff)])
    nodes[insert_at:insert_at] = make_element('activity', attrs)
    if launcher_resource is not None:
        nodes[launcher_at:launcher_at] = make_element('meta-data', [
            ('name',0x01010003,3,add('android.app.shortcuts')),
            ('resource',0x01010025,1,launcher_resource)])
    strings.extend(bytes(-len(strings)%4))
    start = ph+4*len(offsets)
    size = start+len(strings)
    return (pack('<HHIHHIIIIII',kind,hdr,hdr+size+len(nodes),pool,ph,size,len(offsets),0,0,start,0)
            + pack(f'<{len(offsets)}I',*offsets)+strings+nodes)
