"""Generate offline repair data for one local APK. Never commit generated assets."""
import hashlib
import gzip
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
    constants = Path(__file__).with_name('Delta.java').read_text(encoding='utf-8')
    expected = re.search(r'String OLD_HASH = "([0-9a-f]{64})"', constants).group(1)
    size = int(re.search(r'long OLD_SIZE = ([0-9]+)L', constants).group(1))
    digest = hashlib.sha256()
    patch = output/'delta.bin'
    with previous.open('rb') as old, apk.open('rb') as new, gzip.GzipFile(
            filename=patch, mode='wb', mtime=0) as out:
        out.write(b'TFD1')
        while data := new.read(4096):
            source = old.read(4096)
            digest.update(source)
            out.write(b'\x00' if data == source else b'\x01'+data)
        while tail := old.read(4096):
            digest.update(tail)
    if previous.stat().st_size != size or digest.hexdigest() != expected:
        patch.unlink()
        raise ValueError('Unexpected source APK for delta')
    print('Delta size in bytes', patch.stat().st_size)


if __name__ == '__main__':
    generate(Path(sys.argv[1]), Path(sys.argv[2]))
    if len(sys.argv) == 4:
        delta(Path(sys.argv[3]), Path(sys.argv[1]), Path(sys.argv[2]))
