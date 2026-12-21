"""Build the Android download panel against compile-only APIs and link to HushFeed."""
import os
import re
from pathlib import Path
import shutil
import subprocess as sp
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from icon import compile_icon
from manifest import with_settings_screen
from shortcut import SHORTCUT, XML, with_shortcut

# These precompiled ART hints refer to the unmodified DEX checksums and method tables.
# The device can compile the final APK using its own runtime profile.
OLD_PROFILES = ('assets/art-profile/baseline.prof','assets/dexopt/baseline.prof',
                'assets/dexopt/baseline.profm')


def integrate(root: Path, apk: Path, sdk: Path, tools: Path, java: Path, cli: Path):
    # The patcher and app run in different VMs. The compile-only declarations must
    # never go into the Android DEX or shadow HushFeed's implementation.
    javac = os.environ.get('JAVAC', str(java.parent / 'javac'))
    android = sdk / 'platforms/android-36/android.jar'
    source = root / 'ui'
    with TemporaryDirectory(dir=root / 'work') as temp:
        tmp = Path(temp)
        host, api, app = tmp/'host', tmp/'api', tmp/'app'
        for directory in (host, api, app):
            directory.mkdir()
        compiler = [javac, '-encoding', 'UTF-8', '-proc:none']
        sp.run([*compiler, '-cp', cli, '-d', host, source/'Connect.java'], check=True)
        sp.run([*compiler, '--release','8','-cp',android,'-d',api,*sorted((source/'api').glob('*.java'))],check=True)
        sp.run([*compiler, '--release','8','-cp',os.pathsep.join(map(str,[android,api])),
                '-d',app,source/'DownloadPanel.java',source/'TiktokFBridge.java',
                source/'Updates.java',source/'UpdateRow.java',source/'ReleaseInfo.java',
                source/'WindowGate.java',source/'PauseMode.java',source/'ExtensionMode.java',
                source/'VersionActivity.java'],check=True)
        sp.run([java,'-cp',tools/'lib/d8.jar','com.android.tools.r8.D8','--min-api','23',
                '--lib',android,'--classpath',api,'--output',tmp/'ui.zip',
                *sorted(app.rglob('*.class'))],check=True)
        with ZipFile(apk) as z:
            # Removing menu features changes Morphe's DEX partitioning. Verify
            # that the final file is the extension before adding our own file.
            files = [p for p in z.namelist() if re.fullmatch(r'classes[0-9]*\.dex', p)]
            expected = {'classes.dex'} | {f'classes{i}.dex' for i in range(2, len(files)+1)}
            if len(files) < 2 or set(files) != expected:
                raise RuntimeError('Non-contiguous or duplicate DEX files')
            extension = f'classes{len(files)}.dex'
            extra = f'classes{len(files)+1}.dex'
            data = z.read(extension)
            if b'Lapp/morphe/extension/tiktok/inbox/AutoStreakReceiver;\0' not in data:
                raise RuntimeError('Missing HushFeed extension in the final DEX')
            (tmp/'hushfeed.dex').write_bytes(data)
            if XML in z.NameToInfo:
                raise ValueError('Unexpected pre-existing shortcut XML')
            (tmp/'AndroidManifest.xml').write_bytes(with_settings_screen(z.read('AndroidManifest.xml'),SHORTCUT))
            merged = z.read('resources.arsc')
            (tmp/'resources.arsc').write_bytes(with_shortcut(merged,source/'icon'))
            # Keep only the pre-shortcut table for the optional local regression test.
            (root/'checks/merged-47.9.3.arsc').write_bytes(merged)
        with ZipFile(tmp/'ui.zip') as ui:
            (tmp/extra).write_bytes(ui.read('classes.dex'))
        sp.run([java,'-cp',os.pathsep.join(map(str,[cli, host])),'Connect',
                tmp/'hushfeed.dex',tmp/extension],check=True)
        archive=tmp/'merged.apk'
        shutil.copyfile(apk,archive)
        sp.run(['zip','-dq',archive,*OLD_PROFILES],cwd=tmp,check=True)
        changed = [extension,extra,'AndroidManifest.xml',
                   *compile_icon(root,tmp,sdk,tools)]
        sp.run(['zip','-q',archive,*changed],cwd=tmp,check=True)
        aligned=tmp/'aligned.apk'
        # Android needs the table uncompressed. Keep all original identifiers.
        sp.run(['zip','-0q',archive,'resources.arsc'],cwd=tmp,check=True)
        changed.append('resources.arsc')
        sp.run([tools/'zipalign','-P','16','4',archive,aligned],check=True)
        with ZipFile(apk) as old, ZipFile(aligned) as new:
            if new.getinfo('resources.arsc').compress_type != 0:
                raise RuntimeError('The resource table must be uncompressed')
            if len(new.infolist()) != len(old.infolist())+2-len(OLD_PROFILES):
                raise RuntimeError('Unexpected entries in final APK')
            for info in old.infolist():
                if info.filename in OLD_PROFILES:
                    if info.filename in new.NameToInfo:
                        raise RuntimeError('Stale ART profile')
                    continue
                if info.filename not in changed and new.getinfo(info.filename).CRC!=info.CRC:
                    raise RuntimeError('Unexpected change in '+info.filename)
            for name in changed:
                if new.read(name)!=(tmp/name).read_bytes():
                    raise RuntimeError('Could not link '+name)
        aligned.replace(apk)
