"""Build the Android download panel against compile-only APIs and link to Metra."""
import os
from pathlib import Path
import shutil
import subprocess as sp
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from icon import compile_icon
from standalone import resource_namespace, standalone


def integrate(root: Path, apk: Path, sdk: Path, tools: Path, java: Path, cli: Path):
    # The patcher and app run in different VMs. The compile-only declarations must
    # never go into the Android DEX or shadow Metra's implementation.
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
                '-d',app,source/'DownloadPanel.java',source/'TiktokFBridge.java'],check=True)
        sp.run([java,'-cp',tools/'lib/d8.jar','com.android.tools.r8.D8','--min-api','23',
                '--lib',android,'--classpath',api,'--output',tmp/'ui.zip',
                *sorted(app.rglob('*.class'))],check=True)
        with ZipFile(tmp/'ui.zip') as ui:
            (tmp/'classes67.dex').write_bytes(ui.read('classes.dex'))
        with ZipFile(apk) as z:
            if 'classes67.dex' in z.namelist():
                raise RuntimeError('Unexpected DEX layout. Check the pinned version and patch list.')
            (tmp/'metra.dex').write_bytes(z.read('classes66.dex'))
            (tmp/'AndroidManifest.xml').write_bytes(standalone(z.read('AndroidManifest.xml')))
            (tmp/'resources.arsc').write_bytes(resource_namespace(z.read('resources.arsc')))
        sp.run([java,'-cp',os.pathsep.join(map(str,[cli, host])),'Connect',
                tmp/'metra.dex',tmp/'classes66.dex'],check=True)
        archive=tmp/'merged.apk'
        shutil.copyfile(apk,archive)
        changed = ['classes66.dex','classes67.dex','AndroidManifest.xml',
                   *compile_icon(root,tmp,sdk,tools)]
        sp.run(['zip','-q',archive,*changed],cwd=tmp,check=True)
        sp.run(['zip','-0q',archive,'resources.arsc'],cwd=tmp,check=True)
        changed.append('resources.arsc')
        aligned=tmp/'aligned.apk'
        sp.run([tools/'zipalign','-P','16','4',archive,aligned],check=True)
        with ZipFile(apk) as old, ZipFile(aligned) as new:
            if new.getinfo('resources.arsc').compress_type != 0:
                raise RuntimeError('The resource table must be uncompressed')
            if len(new.infolist()) != len(old.infolist())+1:
                raise RuntimeError('Unexpected entries in final APK')
            for info in old.infolist():
                if info.filename not in changed and new.getinfo(info.filename).CRC!=info.CRC:
                    raise RuntimeError('Unexpected change in '+info.filename)
            for name in changed:
                if new.read(name)!=(tmp/name).read_bytes():
                    raise RuntimeError('Could not link '+name)
        aligned.replace(apk)
