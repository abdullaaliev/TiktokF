# SPDX-License-Identifier: GPL-3.0-only
"""Build a forward-only update for two complete, signed TiktokF You releases."""
import gzip
import hashlib
import re
import struct
import sys
from mmap import mmap, ACCESS_READ
from pathlib import Path


def write_changes(a, b, target):
    step = 8192
    pos = prev = 0
    spans = []
    while pos < len(b):
        sample = b[pos:pos + step]
        start = prev
        if a[start:start+len(sample)] != sample:
            start = a.find(sample, max(prev, pos-8192), pos+step+8192)
        if start == -1:
            if spans and spans[-1][0] == 0:
                spans[-1][2] += len(sample)
            else:
                spans.append([0, pos, len(sample)])
        else:
            if start > prev:
                spans.append([1, prev, start-prev])
            if spans and spans[-1][0] == 2:
                spans[-1][2] += len(sample)
            else:
                spans.append([2, start, len(sample)])
            prev = start+len(sample)
        pos += len(sample)
    if prev < len(a):
        spans.append([1, prev, len(a)-prev])
    target.parent.mkdir(parents=True, exist_ok=True)
    with gzip.GzipFile(filename=str(target),mode='wb',mtime=0,compresslevel=6) as out:
        out.write(b'TFY1')
        for mode, position, length in spans:
            out.write(struct.pack('>BI',mode,length))
            if mode == 0:
                out.write(b[position:position+length])
        out.write(b'\xff')
    if target.stat().st_size > 6*1024*1024:
        raise ValueError('Unexpected delta size')
    print('You patch',len(spans),'spans,',target.stat().st_size,'bytes')


def main(old,new,target):
    profiles=Path(__file__).with_name('InstallProfile.java').read_text(encoding='utf-8')
    with old.open('rb') as x,new.open('rb') as y, mmap(x.fileno(),0,access=ACCESS_READ) as a, mmap(y.fileno(),0,access=ACCESS_READ) as b:
        for data,key in [(a,'You'),(b,'Fix')]:
            size, sha = re.findall(r'(\d+)L,\s*"([0-9a-f]{64})",\s*"blocks'+key+r'\.bin"',profiles)[0]
            if len(data)!=int(size) or hashlib.sha256(data).hexdigest()!=sha:
                raise ValueError('Expected the signed '+key+' release')
        write_changes(a,b,target)


if __name__ == '__main__':
    main(*(Path(arg) for arg in sys.argv[1:]))
