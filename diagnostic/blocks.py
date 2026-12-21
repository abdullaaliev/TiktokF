"""Generate offline repair data for one local APK. Never commit generated assets."""
import hashlib
import os
import shutil
import zlib
import subprocess as sp
from tempfile import TemporaryDirectory
import gzip
import struct
from zipfile import ZipFile
from contextlib import ExitStack, closing
from mmap import mmap, ACCESS_READ
from bisect import bisect_right
from pathlib import Path
import re
import sys

BLOCK = 16 * 1024
A, B = 127, 193  # Every block in this release has a different pair of positions.


def generate(apk, output):
    constants = Path(__file__).with_name('InstallProfile.java').read_text(encoding='utf-8')
    profiles = re.findall(r'(\d+)L,\s*"([0-9a-f]{64})",\s*"(blocks(?:\d*|You|Fix)\.bin)"',constants)
    size = apk.stat().st_size
    if len(profiles)!=4 or size > BLOCK * A * B:
        raise ValueError('Wrong APK size for this recovery profile')
    (expected,asset), = [(sha,name) for n,sha,name in profiles if int(n)==size]
    digest = hashlib.sha256()
    groups = [0] * (A+B)
    checks = bytearray()
    with apk.open('rb') as stream:
        index = 0
        while chunk := stream.read(BLOCK):
            digest.update(chunk)
            checks.extend(hashlib.sha256(chunk).digest())
            word = int.from_bytes(chunk, 'little')
            groups[index % A] ^= word
            groups[A + index % B] ^= word
            index += 1
    if digest.hexdigest() != expected:
        raise ValueError('Unexpected APK. Use the verified build only.')
    output.mkdir(parents=True, exist_ok=True)
    with (output/asset).open('wb') as stream:
        stream.write(checks)
        for word in groups:
            stream.write(word.to_bytes(BLOCK, 'little'))
    print('Verified', index, 'blocks against the pinned release.')


def payload_offset(apk, entry):
    pos = entry.header_offset
    if apk[pos:pos+4] != b'PK\x03\x04':
        raise ValueError('Missing ZIP entry')
    first, second = struct.unpack_from('<HH',apk,pos+26)
    return pos+30+first+second


def compact_files(old,new,target,previous,apk,folder):
    '''Only use raw deflate level 1 when it reproduces the signed entry exactly.'''
    items = {}
    for entry in new.infolist():
        name = entry.filename
        match = re.fullmatch(r'classes([0-9]*)\.dex', name)
        if not match or name not in old.NameToInfo or entry.compress_type != 8:
            continue
        base = old.getinfo(name)
        if (entry.CRC == base.CRC or not 256 <= base.file_size <= 24*1024*1024
                or not 256 <= entry.file_size <= 24*1024*1024 or entry.compress_size < 262144):
            continue
        start = payload_offset(target,entry)
        pack = zlib.compressobj(1,zlib.DEFLATED,-15)
        if pack.compress(new.read(entry))+pack.flush() != target[start:start+entry.compress_size]:
            continue
        items[start] = (name,entry.compress_size,int(match[1] or 1),base.file_size,entry.file_size)
    if items:
        home = Path(os.environ['JAVA_HOME'])
        javac = os.environ.get('JAVAC', str(home/'bin/javac'))
        sp.run([javac,'-encoding','UTF-8','-proc:none','-d',folder,
                Path(__file__).with_name('SpanGenerator.java')],check=True)
        sp.run([home/'bin/java','-Xmx420m','-cp',folder,'dev.tiktokf.check.SpanGenerator',
                previous,apk,folder,*[info[0] for info in items.values()]],check=True)
    return items


def delta(previous, apk, output):
    '''Mix verified APK spans, literals and differences of unpacked DEX files.'''
    constants = Path(__file__).with_name('Delta.java').read_text(encoding='utf-8')
    origins = set(re.findall(r'new Base\("[0-9.]+",\s*(\d+)L,\s*"([0-9a-f]{64})"\)', constants))
    patch = output/'delta.bin'
    with ExitStack() as stack:
        def read(path):
            src = stack.enter_context(path.open('rb'))
            return stack.enter_context(closing(mmap(src.fileno(), 0, access=ACCESS_READ)))
        sources = [read(path) for path in previous]
        target = read(apk)
        if len(sources)!=1 or origins != {(str(len(buf)),hashlib.sha256(buf).hexdigest()) for buf in sources}:
            raise ValueError('Provide the exact signed base APK listed in Delta.java')
        data = sources[0]
        temp = Path(stack.enter_context(TemporaryDirectory(dir=output.parent)))
        with ZipFile(previous[0]) as old, ZipFile(apk) as new:
            offsets = [(info.header_offset, old.getinfo(info.filename).header_offset-info.header_offset)
                       for info in new.infolist() if info.filename in old.NameToInfo]
            offsets += [(new.start_dir, old.start_dir-new.start_dir)]
            offsets.sort()
            files = compact_files(old,new,target,previous[0],apk,temp)
        indices = [offset for offset, _ in offsets]
        # Offsets only suggest matches. Compare raw bytes including ZIP headers.
        runs = []
        pos = 0
        for stop in sorted(files)+[len(target)]:
            if stop < pos: raise ValueError('Overlapping entries')
            while pos<stop:
                buf = target[pos:min(stop,pos+4096)]
                i = bisect_right(indices,pos)-1
                base = pos + (offsets[i][1] if i>=0 else 0)
                if base<0 or data[base:base+len(buf)]!=buf:
                    # A small insertion (e.g. a new launcher string) shifts an
                    # otherwise identical uncompressed table. Reuse a nearby
                    # range only if the entire block is byte-for-byte equal.
                    continuation = runs[-1][0]+runs[-1][2] if runs and runs[-1][0]>=0 else -1
                    if continuation>=0 and data[continuation:continuation+len(buf)]==buf:
                        base = continuation
                    else:
                        base = data.find(buf,max(0,base-4096),max(0,base+4096+len(buf)))
                if runs and ((base==-1 and runs[-1][0]==-1) or
                             (runs[-1][0]>=0 and base==runs[-1][0]+runs[-1][2])):
                    runs[-1][2] += len(buf)
                else:
                    runs.append([base,pos,len(buf)])
                pos+=len(buf)
            if pos<len(target):
                length = files[pos][1]
                runs.append([-2,pos,length])
                pos+=length
        with gzip.GzipFile(filename=patch,mode='wb',mtime=0,compresslevel=6) as out:
            out.write(b'TFD3')
            for offset,position,length in runs:
                out.write(struct.pack('>ii',offset,length))
                if offset == -1:
                    out.write(target[position:position+length])
                elif offset == -2:
                    name,_,index,base_size,target_size = files[position]
                    out.write(struct.pack('>iii',index,base_size,target_size))
                    with (temp/(name+'.diff')).open('rb') as raw:
                        shutil.copyfileobj(raw,out)
        print('Delta bytes', patch.stat().st_size, 'spans', len(runs),'recompressed entries',len(files))


if __name__ == '__main__':
    generate(Path(sys.argv[1]), Path(sys.argv[2]))
    if len(sys.argv)>3:
        delta([Path(x) for x in sys.argv[3:]], Path(sys.argv[1]), Path(sys.argv[2]))
