"""Offline build for the single verified global Android package. No installation or logins."""
import hashlib
import json
import os
from pathlib import Path
import subprocess as sp
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
os.chdir(ROOT)
RUNTIME = Path(os.environ.get('JAVA_HOME') or ROOT/'tools/java')
JAVA = RUNTIME/'bin/java'
SDK = Path(os.environ.get('ANDROID_HOME') or ROOT/'tools/android-sdk')
BT = Path(os.environ.get('BUILD_TOOLS', str(SDK/'build-tools/36.0.0')))
APK = Path('input/TikTok-47.9.3.apk')
CLI = Path('tools/morphe.jar')
MPP = Path('input/patches-0.85.0.mpp')
INPUTS = {
    APK: '7321ae3537572004956e2308c7eb5b1d82e6eb536c2c2fac432f3d8a1801ff70',
    CLI: '75553a93e8fe8e12032a0e0ce1129191a8acd6e8198362e43dc2611214e5ead0',
    MPP: '937263384faeca7ebd97447ff8cbe3fde6298322843f63762f4f1318c9a57e83',
    Path('input/sources.zip'): '0eb0bb6ee7ab8fa9eab9ef6aab7c3440d0ee06ff7e2f6b625483629a7db6603a'
}
PUBLISHER = '9041803e91bcb814b4b4399fb5c85a91640b755e5e8ba76813814bf4cf2ab5ba'
UNSIGNED = Path('work/tiktokf-unsigned.apk')
REPORT = Path('checks/patch-report.json')
def check_tools():
    for path in (JAVA, RUNTIME/'bin/keytool', BT/'aapt2', BT/'apksigner', BT/'zipalign'):
        require(path.is_file(), f'Не найден {path}. Проверьте JAVA_HOME и ANDROID_HOME.')
    os.environ.update(JAVA_HOME=str(RUNTIME), ANDROID_HOME=str(SDK))


def require(good, detail):
    if not good:
        raise RuntimeError(detail)

def digest(path):
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1024*1024), b''):
            h.update(chunk)
    return h.hexdigest()

def verify_signature(path, report):
    info = sp.check_output([BT/'apksigner','verify','--verbose','--print-certs',path],text=True)
    Path(report).write_text(info)
    require('Verified using v2 scheme (APK Signature Scheme v2): true' in info and
            'Verified using v3 scheme (APK Signature Scheme v3): true' in info, 'Missing APK signatures')
    return next(s.split(': ')[1] for s in info.splitlines() if s.startswith('Signer #1 certificate SHA-256 digest:'))

def plan():
    profile = json.loads(Path('profile.json').read_text())
    with ZipFile('input/sources.zip') as archive:
        catalog = json.loads(archive.read('HushFeed-0.85.0/patches-list.json'))['patches']
    catalog = {patch['name']: patch for patch in catalog}
    args, overrides = [], {}
    for name, options in profile.items():
        spec = catalog[name]
        require('47.9.3' in spec['compatiblePackages']['com.zhiliaoapp.musically'], name)
        require(not (set(spec['dependencies']) & catalog.keys()) - profile.keys(), 'Missing dependencies for ' + name)
        schema = {option['key']:option['default'] for option in spec['options']}
        args += ['-e',name]
        for key,value in options.items():
            require(type(value) is type(schema[key]), key)
            if value == schema[key]:
                continue
            args += ['-O',key + '=' + (value if isinstance(value,str) else json.dumps(value))]
            if key != 'appName':
                overrides[key] = value
    streak = profile['Keep a streak going']
    require(streak['auto_streak'] is False and not streak['auto_streak_recipient'], 'Set recipients on device only')
    return profile,args,overrides

def main():
    check_tools()
    for path in ('work','checks','out','tools/home'):
        Path(path).mkdir(exist_ok=True)
    for path,sha in INPUTS.items():
        require(path.is_file(), f'Нет файла {path}. См. раздел «Сборка» в README.')
        require(digest(path)==sha, 'Unexpected file ' + str(path))
    profile,args,overrides = plan()
    print('Selected',len(profile),'patches. Checking original APK.',flush=True)
    require(verify_signature(APK,'checks/original.txt')==PUBLISHER,'Unexpected original signer')
    cmd = [JAVA,'-Xmx7g','-XX:ActiveProcessorCount=5','-Djava.awt.headless=true',
           '-Duser.home='+str(ROOT/'tools/home'),'-jar',CLI,'patch','--exclusive','--unsigned',
           '--striplibs=arm64-v8a','-p',MPP,'-o',UNSIGNED,'-r',REPORT,'-t',ROOT/'work/patcher',
           *args,APK]
    sp.run(cmd, check=True)
    from panel import integrate
    integrate(ROOT, UNSIGNED, SDK, BT, JAVA, CLI)
    with ZipFile(UNSIGNED) as apk:
        actual = json.loads(apk.read('assets/hushfeed-defaults-v1.json'))
        require(actual==overrides, 'Unexpected defaults: '+repr(actual))
    Path('checks/build.json').write_text(json.dumps({
        'artifact': digest(UNSIGNED),
        'profile': digest(Path('profile.json')),
        'report': digest(REPORT)
    }, indent=2)+'\n')
    print('Patch settings match the profile.')

if __name__ == '__main__':
    main()
