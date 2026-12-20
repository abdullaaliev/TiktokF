"""Generate offline repair data for one local APK. Never commit generated assets."""
import hashlib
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
    constants = Path(__file__).with_name('Check.java').read_text(encoding='utf-8')
    expected = re.search(r'String HASH = "([0-9a-f]{64})"', constants).group(1)
    size = int(re.search(r'long FILE_SIZE = ([0-9]+)L', constants).group(1))
    if apk.stat().st_size != size or size > BLOCK * A * B:
        raise ValueError('Wrong APK size for this recovery profile')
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
    with (output/'blocks.bin').open('wb') as stream:
        stream.write(checks)
        for word in groups:
            stream.write(word.to_bytes(BLOCK, 'little'))
    print('Verified', index, 'blocks against the pinned release.')


def delta(previous, apk, output):
    """Reuse spans common to all supported APKs, allowing file offsets to move."""
    constants = Path(__file__).with_name('Delta.java').read_text(encoding='utf-8')
    origins = set(re.findall(r'new Base\("[0-9.]+",\s*(\d+)L,\s*"([0-9a-f]{64})"\)', constants))
    patch = output/'delta.bin'
    with ExitStack() as stack:
        def read(path):
            src = stack.enter_context(path.open('rb'))
            return stack.enter_context(closing(mmap(src.fileno(), 0, access=ACCESS_READ)))
        sources = [read(path) for path in previous]
        target = read(apk)
        if not origins or origins != {(str(len(buf)), hashlib.sha256(buf).hexdigest()) for buf in sources}:
            raise ValueError('Provide the exact signed base APKs listed in Delta.java')
        with ZipFile(previous[0]) as old, ZipFile(apk) as new:
            offsets = [(info.header_offset, old.getinfo(info.filename).header_offset-info.header_offset)
                       for info in new.infolist() if info.filename in old.NameToInfo]
            offsets += [(new.start_dir, old.start_dir-new.start_dir)]
            offsets.sort()
        indices = [offset for offset, _ in offsets]
        # Offsets only suggest matches. Compare raw bytes with every base, including ZIP headers.
        runs = []
        for pos in range(0, len(target), 4096):
            buf = target[pos:pos+4096]
            i = bisect_right(indices, pos)-1
            base = pos + (offsets[i][1] if i>=0 else 0)
            if base<0 or any(data[base:base+len(buf)]!=buf for data in sources):
                base = -1
            if runs and ((base==-1 and runs[-1][0]==-1) or
                         (runs[-1][0]>=0 and base==runs[-1][0]+runs[-1][2])):
                runs[-1][2] += len(buf)
            else:
                runs.append([base,pos,len(buf)])
        with gzip.GzipFile(filename=patch, mode='wb', mtime=0) as out:
            out.write(b'TFD2')
            for offset,position,length in runs:
                out.write(struct.pack('>ii',offset,length))
                if offset == -1:
                    out.write(target[position:position+length])
        print('Delta bytes', patch.stat().st_size, 'spans', len(runs))


if __name__ == '__main__':
    generate(Path(sys.argv[1]), Path(sys.argv[2]))
    if len(sys.argv)>3:
        delta([Path(x) for x in sys.argv[3:]], Path(sys.argv[1]), Path(sys.argv[2]))
