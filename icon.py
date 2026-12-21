"""Compile replacement launcher art for the pinned 47.9.3 resource table."""
from pathlib import Path
import subprocess as sp
from zipfile import ZipFile


def compile_icon(root: Path, tmp: Path, sdk: Path, tools: Path) -> list[str]:
    source = root / 'ui/icon'
    aapt = tools / 'aapt2'
    compiled = tmp / 'icon-flat.zip'
    linked = tmp / 'icon-res.apk'
    sp.run([aapt, 'compile', '--dir', source / 'res', '-o', compiled], check=True)
    sp.run([aapt, 'link', '--manifest', source / 'AndroidManifest.xml',
            '-I', sdk / 'platforms/android-36/android.jar', '--min-sdk-version', '23',
            '--stable-ids', source / 'stable-ids.txt', '-o', linked, compiled], check=True)

    # Keep the original adaptive wrapper and resource IDs. Both vectors are
    # self-contained, so no reference to the temporary resource table survives.
    replacements = {
        'res/a/apn.xml': 'res/drawable/fold_background.xml',
        'res/a/apo.xml': 'res/drawable/fold_foreground.xml',
        'res/ap/a.png': 'res/mipmap-mdpi-v4/fold.png',
        'res/am/b.png': 'res/mipmap-hdpi-v4/fold.png',
        'res/an/b.png': 'res/mipmap-xhdpi-v4/fold.png',
        'res/ao/b.png': 'res/mipmap-xxhdpi-v4/fold.png',
        'res/aq/a.png': 'res/mipmap-xxxhdpi-v4/fold.png',
        'res/xml/tiktokf_preferences.xml': 'res/xml/tiktokf_preferences.xml',
    }
    with ZipFile(linked) as archive:
        for name, resource in replacements.items():
            path = tmp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(archive.read(resource))
    return list(replacements)
