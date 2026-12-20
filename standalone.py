"""Use a separate Android application ID. Keep Java class names and package queries intact."""
from struct import pack, pack_into, unpack_from

ORIGINAL = 'com.zhiliaoapp.musically'
APP_ID = 'dev.tiktokf.android.fold'
EXTERNAL_IDS = {
    'com.ss.android.common.multiprocess.SHARE_PROVIDER_AUTHORITY1233': APP_ID+'.settings1233',
    'com.facebook.app.FacebookContentProvider597615686992125': APP_ID+'.facebookcontent',
}


def local_name(name):
    if name.startswith(ORIGINAL+'.'):
        return APP_ID+name[len(ORIGINAL):]
    return EXTERNAL_IDS.get(name, name)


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
            stack.pop()
        pos += length

    if (stack or APP_ID not in added or len(set(authorities)) != 22 or len(set(permissions)) != 6
            or any(not v.startswith(APP_ID+'.') for v in authorities+permissions)):
        raise ValueError('Unexpected provider or permission layout')
    strings.extend(bytes(-len(strings)%4))
    start = ph+4*len(offsets)
    size = start+len(strings)
    return (pack('<HHIHHIIIIII',kind,hdr,hdr+size+len(nodes),pool,ph,size,len(offsets),0,0,start,0)
            + pack(f'<{len(offsets)}I',*offsets)+strings+nodes)
