"""Use a separate Android application ID. Keep Java class names and package queries intact."""
from struct import pack, pack_into, unpack_from

ORIGINAL = 'com.zhiliaoapp.musically'
APP_ID = 'dev.tiktokf.android.fold'
SETTINGS_PROVIDER = APP_ID+'.settings1233'
VERSION_ACTIVITY = 'app.morphe.extension.tiktok.download.VersionActivity'
EXTERNAL_IDS = {
    'com.ss.android.common.multiprocess.SHARE_PROVIDER_AUTHORITY1233': SETTINGS_PROVIDER,
    'com.facebook.app.FacebookContentProvider597615686992125': APP_ID+'.facebookcontent',
}


def local_name(name):
    if name.startswith(ORIGINAL+'.'):
        return APP_ID+name[len(ORIGINAL):]
    return EXTERNAL_IDS.get(name, name)


def resource_namespace(data, source=ORIGINAL, target=APP_ID):
    """Relabel ResTable_package and ResTable_lib_entry names, never the string pools.

    The native login toolbar resolves IDs by name against Context.getPackageName().
    Preserve resource IDs, file paths, class names and inter-module references.
    The supported APK bundles one base package and twelve feature packages.
    """
    if len(data) < 12 or unpack_from('<HHII', data) != (2, 12, len(data), 13):
        raise ValueError('Unexpected resource table')
    output = bytearray(data)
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

    def rename(pos):
        name = data[pos:pos+256].decode('utf-16le').rstrip('\0')
        if '\0' in name or not (name == source or name.startswith(source+'.df_')):
            raise ValueError('Unexpected resource package name')
        new = (target+name[len(source):]).encode('utf-16le')
        if len(new) > 254:
            raise ValueError('Resource package name too long')
        output[pos:pos+256] = new.ljust(256, b'\0')
        return name

    for kind, pos, header, end in chunks(12, len(data)):
        if kind != 0x0200:
            continue
        if header != 288:
            raise ValueError('Unexpected resource package header')
        ident, = unpack_from('<I', data, pos+8)
        if ident in packages:
            raise ValueError('Duplicate resource package ID')
        packages[ident] = rename(pos+12)
        for nested, start, size, limit in chunks(pos+header, end):
            if nested != 0x0203:
                continue
            if size != 12 or limit-start-size != unpack_from('<I', data, start+8)[0]*260:
                raise ValueError('Invalid library table')
            for entry in range(start+size, limit, 260):
                libraries.append((unpack_from('<I', data, entry)[0], rename(entry+4)))
    if (len(set(packages.values())) != 13 or packages.get(0x7f) != source
            or len(libraries) != 90 or any(packages.get(i) != name for i, name in libraries)):
        raise ValueError('Inconsistent package or library table')
    return bytes(output)


def standalone(data):
    """Append strings to the pinned AXML pool, then update only selected attribute references."""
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

    def settings_screen():
        # A non-exported, explicit shortcut destination. It owns no URI
        # handlers and cannot receive TikTok's sign-in callbacks.
        mapped = unpack_from('<HHI', nodes)
        if mapped[0:2] != (0x0180, 8) or mapped[2] > len(nodes) or mapped[2] < 52:
            raise ValueError('Missing Android resource map')
        indices = {read(i): i for i in range(count)}
        android = indices['http://schemas.android.com/apk/res/android']
        activity = indices['activity']
        none = 0xffffffff
        def attr(key, resource, typ, value):
            idx = indices[key]
            if 12+4*idx > mapped[2] or unpack_from('<I', nodes, 8+4*idx)[0] != resource:
                raise ValueError('Unexpected Android attribute')
            raw = value if typ == 3 else none
            return pack('<IIIHBBI', android, idx, raw, 8, 0, typ, value)
        attributes = (
            attr('name', 0x01010003, 3, add(VERSION_ACTIVITY)) +
            attr('exported', 0x01010010, 0x12, 0)
        )
        return (pack('<HHIIIIIHHHHHH',0x102,16,36+len(attributes),0,none,none,activity,20,20,2,0,0,0)
                + attributes + pack('<HHIIIII',0x103,16,24,0,none,none,activity))

    insert_at = None
    stack, authorities, permissions = [], [], []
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
            for i in range(attrs):
                p = ext+first+i*stride
                key, raw, value_type, value = unpack_from('<II3xBI',nodes,p+4)
                if value_type != 3:  # TYPE_STRING
                    continue
                attr, old = read(key), read(value)
                new = old
                if element == 'manifest' and attr == 'package' and old == ORIGINAL:
                    new = APP_ID
                elif stack == ['manifest','application','provider'] and attr == 'authorities':
                    names = [local_name(part) for part in old.split(';')]
                    authorities.extend(names)
                    new = ';'.join(names)
                elif attr in ('readPermission','writePermission','permission','taskAffinity') or (
                        attr == 'name' and element in ('permission','uses-permission','category','action')):
                    new = APP_ID if old == ORIGINAL else local_name(old)
                    if element == 'permission':
                        permissions.append(new)
                if new != old:
                    if raw != 0xffffffff:
                        if read(raw) != old:
                            raise ValueError('Unexpected raw attribute')
                        pack_into('<I',nodes,p+8,add(new))
                    pack_into('<I',nodes,p+16,add(new))
        elif tag == 0x103:
            if stack == ['manifest', 'application']:
                if insert_at is not None:
                    raise ValueError('Duplicate application')
                insert_at = pos
            stack.pop()
        pos += length

    if (stack or APP_ID not in added or len(set(authorities)) != 22 or len(set(permissions)) != 6
            or any(not v.startswith(APP_ID+'.') for v in authorities+permissions)):
        raise ValueError('Unexpected provider or permission layout')
    if insert_at is None:
        raise ValueError('Missing application')
    nodes[insert_at:insert_at] = settings_screen()
    strings.extend(bytes(-len(strings)%4))
    start = ph+4*len(offsets)
    size = start+len(strings)
    return (pack('<HHIHHIIIIII',kind,hdr,hdr+size+len(nodes),pool,ph,size,len(offsets),0,0,start,0)
            + pack(f'<{len(offsets)}I',*offsets)+strings+nodes)
