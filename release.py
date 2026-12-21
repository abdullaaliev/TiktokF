"""Sign only the matching, explicitly selected build. Never install on a device."""
import json
import os
import re
import secrets
from pathlib import Path
import subprocess as sp
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from manifest import ORIGINAL, SETTINGS_PROVIDER, VERSION_ACTIVITY, resource_names
from shortcut import LABEL, SHORTCUT, XML
from build import (APK, BT, CLI, INPUTS, JAVA, PUBLISHER, REPORT, RUNTIME, UNSIGNED,
                   check_tools, digest, plan, require, verify_signature)

OUT = Path('out/TiktokF-v1.3.2-47.9.3-arm64.apk')
KEYS = Path(os.environ.get('TIKTOKF_SIGNING_DIR', '.signing'))
KEY = KEYS/'tiktokf.p12'
PASSFILE = KEYS/'password'
SIGNER = KEYS/'cert.sha256'
ALIAS = 'tiktokf'

def ensure_key():
    KEYS.mkdir(mode=0o700,exist_ok=True)
    require(not KEYS.is_symlink() and KEYS.stat().st_mode & 0o077 == 0, 'Private directory needed')
    if KEY.exists():
        require(PASSFILE.exists() and SIGNER.exists(), 'Restore key backup before signing')
        return
    require(not OUT.exists() and not SIGNER.exists(), 'Restore existing key, do not rotate')
    with PASSFILE.open('x') as secret:
        secret.write(secrets.token_urlsafe(36)+'\n')
    sp.run([RUNTIME/'bin/keytool','-genkeypair','-alias',ALIAS,'-storetype','PKCS12',
            '-keystore',KEY,'-storepass:file',PASSFILE,'-keyalg','RSA','-keysize','3072',
            '-validity','12000','-dname','CN=TiktokF Local Build, O=Personal Android Builds',
            '-noprompt'],check=True)
    cert = sp.check_output([RUNTIME/'bin/keytool','-exportcert','-alias',ALIAS,'-keystore',KEY,
                            '-storepass:file',PASSFILE])
    import hashlib
    SIGNER.write_text(hashlib.sha256(cert).hexdigest()+'\n')

def aapt(*args):
    return sp.check_output([BT/'aapt2','dump',*args],text=True)

def check_login_surface(apk):
    with TemporaryDirectory(dir='work') as tmp:
        javac = os.environ.get('JAVAC', str(JAVA.parent/'javac'))
        sp.run([javac,'-encoding','UTF-8','-proc:none','-cp',CLI,'-d',tmp,
                'tests/AuthSurfaceTest.java','tests/ExtensionApiTest.java'],check=True)
        run=[JAVA,'-Xmx1500m','-XX:ActiveProcessorCount=4','-cp',os.pathsep.join([str(CLI),tmp])]
        sp.run([*run,'ExtensionApiTest',apk],check=True)
        sp.run([*run,'AuthSurfaceTest',APK,apk],check=True)

def validate(apk,overrides):
    sp.run([BT/'zipalign','-c','-P','16','4',apk],check=True)
    metadata = aapt('badging',apk)
    for required in (f"package: name='{ORIGINAL}'", "versionCode='2024709030'", "versionName='47.9.3'",
                     "application-label-ru:'TiktokF'", "native-code: 'arm64-v8a'"):
        require(required in metadata, required)
    perms = aapt('permissions',apk)
    require(perms.count('permission: '+ORIGINAL+'.') == 6, 'Permission namespace')
    normalized = set(perms.splitlines())
    baseline = set(aapt('permissions',APK).splitlines())
    require(baseline <= normalized, 'Missing original permissions')
    extra = normalized - baseline
    require(extra == {"uses-permission: name='android.permission.RECEIVE_BOOT_COMPLETED'",
                      "uses-permission: name='android.permission.SCHEDULE_EXACT_ALARM' maxSdkVersion='32'",
                      "uses-permission: name='android.permission.USE_EXACT_ALARM'"}, extra)
    manifest = aapt('xmltree',apk,'--file','AndroidManifest.xml')
    app = manifest.split('E: application (',1)[1]
    ids = [name for group in re.findall(r'android:authorities\(0x[0-9a-f]+\)="([^"]+)"',app)
           for name in group.split(';')]
    base = aapt('xmltree',APK,'--file','AndroidManifest.xml').split('E: application (',1)[1]
    expected_ids = [name for group in re.findall(r'android:authorities\(0x[0-9a-f]+\)="([^"]+)"',base)
                    for name in group.split(';')]
    require(len(ids)==len(set(ids))==22 and sorted(ids)==sorted(expected_ids),'Provider namespace')
    require('dev.tiktokf.android.fold' not in manifest, 'Unexpected separate-install ID')
    require(SETTINGS_PROVIDER in ids, 'Missing settings provider')
    require(ORIGINAL+'.openauthorize.AwemeAuthorizedActivity' in app, 'Original activity class')
    screen = app.split('"' + VERSION_ACTIVITY + '" (Raw: ',1)
    require(len(screen)==2 and re.search(r'android:exported\(0x[0-9a-f]+\)=false',
            screen[1].split('E: ',1)[0]),'Version shortcut must stay private')
    private = screen[1].split('E: ',1)[0]
    require('android:taskAffinity(0x01010012)=""' in private and
            'android:excludeFromRecents(0x01010017)=true' in private, 'Settings must use a separate task')
    alias = app.split('E: activity-alias (')
    launchers = [a for a in alias[1:] if 'android.intent.category.LAUNCHER' in a.split('\n            E: ',1)[0]]
    require(len(launchers)==1 and 'android.app.shortcuts' in launchers[0].split('\n            E: ',1)[0]
            and f'android:resource(0x01010025)=@0x{SHORTCUT:x}' in launchers[0].split('\n            E: ',1)[0],
            'Missing static launcher entry')
    shortcut = aapt('xmltree',apk,'--file',XML)
    require(shortcut.count('E: intent (') == 1 and 'tiktokf.preferences' in shortcut
            and f'android:shortcutShortLabel(0x01010529)=@0x{LABEL:x}' in shortcut
            and f'android:targetClass(0x0101002f)="{VERSION_ACTIVITY}"' in shortcut
            and f'android:targetPackage(0x01010021)="{ORIGINAL}"' in shortcut,
            'Wrong shortcut destination')
    receiver = manifest.split('"app.morphe.extension.tiktok.inbox.AutoStreakReceiver"',1)[1].split('E: intent-filter',1)[0]
    for attr in ['enabled','exported']:
        require(re.search(r'android:'+attr+r'\(0x[0-9a-f]+\)=false',receiver),attr)
    with ZipFile(apk) as archive:
        from panel import OLD_PROFILES
        require(not set(OLD_PROFILES).intersection(archive.namelist()),'Stale baseline profile')
        require(archive.testzip() is None,'Corrupted APK')
        require(archive.getinfo('resources.arsc').compress_type == 0,'Compressed resource table')
        table = archive.read('resources.arsc')
        names = resource_names(table)
        settings = archive.read('classes2.dex')
        prefix = SETTINGS_PROVIDER.removesuffix('1233').encode('ascii')
        require(prefix+b'${APP_ID}\0' in settings and prefix+b'\0' in settings, 'Wrong settings authority')
        require(b'dev.tiktokf.android.fold.settings' not in settings, 'Unexpected settings redirection')
        last_dex = max((n for n in archive.namelist() if re.fullmatch(r'classes[0-9]+[.]dex',n)),
                       key=lambda n:int(n[7:-4]))
        ui = archive.read(last_dex)
        require(SETTINGS_PROVIDER.encode('ascii') in ui and b'main/update-replacement.json' in ui,
                'Settings screen must address the replacement build')
        require(json.loads(archive.read('assets/hushfeed-defaults-v1.json')) == overrides,'Unexpected defaults')
        require(all(not name.startswith('lib/') or name.startswith('lib/arm64-v8a/') for name in archive.namelist()),'ABI')
        # TikTok already packages two Google libraries' certificate stores.
        # Keep the original entries unchanged and reject any new ones.
        def stores(z):
            return sorted((entry.filename,z.read(entry)) for entry in z.infolist()
                          if entry.filename.lower().endswith(('.p12','.jks','.keystore')))
        with ZipFile(APK) as original:
            require(names==resource_names(original.read('resources.arsc')), 'Changed resource package names')
            require(stores(archive)==stores(original),'Added or changed a key store')
    check_login_surface(apk)
    return sorted(extra)

def main():
    check_tools()
    os.umask(0o077)
    expected = json.loads(Path('checks/build.json').read_text())
    for name, file in [('artifact', UNSIGNED), ('profile', Path('profile.json')), ('report', REPORT)]:
        require(digest(file)==expected[name], f'{name} changed. Build again before signing.')
    for name,value in INPUTS.items():
        require(digest(name)==value,name)
    profile,_,overrides = plan()
    version = re.search(r'String VERSION = "([0-9.]+)"', Path('ui/ReleaseInfo.java').read_text()).group(1)
    require(OUT.name == f'TiktokF-v{version}-47.9.3-arm64.apk', 'Update checker version differs from output')
    report = json.loads(REPORT.read_text())
    require(report['packageName']=='com.zhiliaoapp.musically' and report['packageVersion']=='47.9.3','Wrong base')
    require(Path(report['outputPath']).resolve()==UNSIGNED.resolve(), 'Report mismatch')
    require(report['success'] and not report['failedPatches'] and
            sorted(report['appliedPatches'])==sorted(profile),'Patches differ')
    require(report['stepResults'] and all(s['success'] for s in report['stepResults']), 'Patch error')
    sp.run([BT/'zipalign','-c','-P','16','4',UNSIGNED],check=True)
    if os.environ.get("TIKTOKF_SIGNING_DIR"):
        require(KEY.is_file() and SIGNER.is_file() and PASSFILE.is_file(), "Restore the existing signing files")
    ensure_key()
    temp = Path('work/candidate.apk')
    sp.run([BT/'apksigner','sign','--ks',KEY,'--ks-key-alias',ALIAS,'--ks-pass','file:'+str(PASSFILE),
            '--v4-signing-enabled','false','--out',temp,UNSIGNED],check=True)
    cert = verify_signature(temp,'checks/signed.txt')
    require(cert == SIGNER.read_text().strip() and cert!=PUBLISHER,'Wrong signer')
    new_perms = validate(temp,overrides)
    details = {'file':OUT.name,'package':ORIGINAL,'version':version,'bytes':temp.stat().st_size,'sha256':digest(temp),
               'signer_sha256':cert,'original_signer_sha256':PUBLISHER,
               'base_sha256':INPUTS[APK],'patches':report['appliedPatches'],'defaults_changed':overrides,
               'new_permissions':new_perms,'alignment_16kb':True,'messages_on_install':False}
    temp.replace(OUT)
    (OUT.parent/'verification.json').write_text(json.dumps(details,indent=2,ensure_ascii=False)+'\n')
    (OUT.parent/(OUT.name+'.sha256')).write_text(details['sha256']+'  '+OUT.name+'\n')
    print(OUT,details['bytes'],details['sha256'])
if __name__=='__main__':
    main()
