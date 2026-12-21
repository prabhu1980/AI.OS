"""Compile AIOS from pinned sources and verified engine objects, using the Android SDK."""
from pathlib import Path
import hashlib, os, platform, shutil, subprocess, sys, tarfile, time, urllib.request, zipfile
from guest import build_guest, build_location
from overlay import overlay
from verify import verify

ROOT = Path(__file__).resolve().parents[1]
os.chdir(ROOT)
REV = '5513f0fb126205b2e983ee9810548dd8be78907d'
TREE = 'c29061148aae1bda9a23ed0a09552f8de0bf8a46'
RELEASE = 'f4846666616cb02c66ad9726ec48fa128c6869a0c5bf2a6d42f516f5e121ad13'
WIN = os.name == 'nt'
sdk = Path(os.environ.get('ANDROID_HOME') or Path.home()/'AppData/Local/Android/Sdk')
bt = sdk/'build-tools/36.0.0'
jar = sdk/'platforms/android-36/android.jar'
jdk = Path(os.environ.get('JAVA_HOME') or 'C:/Program Files/Android/Android Studio/jbr')
os.environ['JAVA_HOME'] = str(jdk)
os.environ['PATH'] = str(jdk/'bin')+os.pathsep+os.environ['PATH']
host = {'Windows':'windows','Linux':'linux','Darwin':'darwin'}[platform.system()]+'-x86_64'
bin_dir = Path(os.environ.get('ANDROID_NDK') or sdk/'ndk/28.2.13676358')/'toolchains/llvm/prebuilt'/host/'bin'
cache = ROOT/'build/cache'
cache.mkdir(exist_ok=True,parents=True)
work = ROOT/'build/compiled'
preview = '--preview' in sys.argv
def run(*args):
    subprocess.run(list(map(str,args)),check=True)

def sources():
    repo = cache/'upstream'
    if not (repo/'.git').exists():
        run('git','init','-q',repo)
    if subprocess.run(['git','-C',repo,'cat-file','-e',REV],stderr=subprocess.DEVNULL).returncode:
        run('git','-C',repo,'fetch','--depth=1','https://github.com/tiann/iDroid.git',REV)
    tree = subprocess.check_output(['git','-C',repo,'rev-parse',REV+':app']).decode().strip()
    if tree != TREE: raise ValueError('Unexpected runtime source tree')
    header = 'kernel/display_link.h'
    run('git','-C',repo,'archive','--format=tar','--output='+str(cache/'source.tar'),REV,'app',header)
    with tarfile.open(cache/'source.tar') as src:
        for entry in src:
            if entry.isfile() and (entry.name.startswith('app/') or entry.name == header) and '..' not in Path(entry.name).parts:
                dest = work/entry.name
                dest.parent.mkdir(exist_ok=True,parents=True)
                dest.write_bytes(src.extractfile(entry).read())
    overlay(work/'app')

def engine():
    apk = cache/'engine.apk'
    if not apk.is_file():
        start = time.monotonic()
        with urllib.request.urlopen('https://github.com/tiann/iDroid/releases/download/v0.8/iDroid-v0.8.apk',timeout=40) as r:
            tmp = apk.with_suffix('.partial')
            with tmp.open('wb') as out:
                while data := r.read(1024*1024):
                    out.write(data)
                    n = out.tell()
                    if n>28072446: raise ValueError('Unexpected size')
                    eta = (28072446-n)*(time.monotonic()-start)/n
                    print(f'\rEngine {n/28072446:.0%}, ~{eta:.0f}s left',end='',flush=True)
        print()
        if hashlib.sha256(tmp.read_bytes()).hexdigest()!=RELEASE: raise ValueError('Engine checksum failed')
        tmp.replace(apk)
    if hashlib.sha256(apk.read_bytes()).hexdigest()!=RELEASE: raise ValueError('Invalid cached engine')
    return apk

def test():
    out = work/'tests'
    out.mkdir(exist_ok=True)
    tests = sorted(Path('tests').glob('*Test.java'))
    classes = ['SmartActions','GuestMailbox','ResourcePolicy','GuestFolder','FolderSyncPlan','FaceTimeInvite',
               'MessagePreviewText','QmiVoice','QmiSms','QmiNas','QmiDms','QmiUim','QmiSession','SideButtonState','JobReport',
               'hal/HalModule','hal/HalReport','hal/HalConfig','hal/HostFacts','hal/HalModules','hal/HalRegistry',
               'hal/LabOverride','LocationFix','LabWalk','LabWalkSession','LabFeed','LabScenario',
               'HardwarePages','ConsoleTabs']
    run('javac','--release','8','-Xlint:-options','-encoding','UTF-8','-d',out,*[f'src/{s}.java' for s in classes],*tests)
    for test in tests:
        run('java','-ea','-cp',out,'dev.aios.mobile.'+test.stem)

def signing_keystore():
    chosen = None
    if '--keystore' in sys.argv:
        at = sys.argv.index('--keystore')
        if at + 1 >= len(sys.argv) or sys.argv[at + 1].startswith('-'):
            raise ValueError('Missing --keystore path')
        chosen = sys.argv[at + 1]
    elif os.environ.get('AIOS_KEYSTORE'):
        chosen = os.environ['AIOS_KEYSTORE']
    key = Path(chosen).expanduser() if chosen else cache/'development.keystore'
    if key.exists() and key.is_dir():
        raise ValueError('Keystore path is a directory')
    return key

def package():
    apk = engine()
    if not preview:
        from kernel import build_kernel
        from firmware import build_firmware
        from services import apply as service_overlay
        kernel = build_kernel()
        prep = build_firmware(service_overlay)
    app = work/'app'
    so = work/'libidroidpanel.so'
    run(bin_dir/'clang','--target=aarch64-linux-android29','-O2','-shared','-fPIC',
        '-Wl,-z,max-page-size=16384',app/'jni/display.c','-o',so,'-landroid','-lnativewindow','-llog','-ldl')
    build_guest(bin_dir,work)
    location_daemon = build_location(bin_dir, work)
    # Ship the same single IPA we verify. Store it as-is inside the signed APK.
    client = work/'assets/link'
    ipa = ROOT/'build/AIOS-Link.ipa'
    with zipfile.ZipFile(ipa,'w') as package:
        for file in sorted(client.rglob('*')):
            if file.is_file():
                entry = zipfile.ZipInfo(file.relative_to(client).as_posix())
                entry.create_system = 3
                entry.external_attr = (0o100755 if file.name == 'AIOSLink' else 0o100644) << 16
                package.writestr(entry,file.read_bytes(),zipfile.ZIP_DEFLATED)
    classes = work/'classes'
    dex = work/'dex'
    dex.mkdir()
    classes.mkdir()
    aapt = bt/'aapt2'
    base = work/'base.apk'
    run(aapt,'compile','--dir',app/'res','-o',work/'res.zip')
    run(aapt,'link','-o',base,'-I',jar,'--manifest',app/'AndroidManifest.xml','--java',work/'gen',
        '--version-code','10','--version-name','0.9.0-alpha',work/'res.zip')
    sources_file = work/'sources.txt'
    sources_file.write_text('\n'.join('"'+s.as_posix()+'"' for s in sorted(work.rglob('*.java'))),encoding='utf-8')
    run('javac','--release','8','-encoding','UTF-8','-Xlint:-options','-cp',jar,'-d',classes,'@'+str(sources_file))
    run('jar','cf',work/'classes.jar','-C',classes,'.')
    run('java','-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--lib',jar,'--min-api','26','--output',dex,work/'classes.jar')
    with zipfile.ZipFile(base,'a',zipfile.ZIP_DEFLATED) as out, zipfile.ZipFile(apk) as src:
        out.write(dex/'classes.dex','classes.dex')
        out.write(ipa,'assets/AIOS-Link.ipa',zipfile.ZIP_STORED)
        out.write(location_daemon,'assets/daemons/idroid-location',zipfile.ZIP_STORED)
        for name in src.namelist():
            if name.startswith(('assets/share/','assets/gpu-watch/','assets/gpu-mac/','assets/audio-mac/','assets/daemons-mac/')): continue
            if name.startswith('assets/') or (not preview and name.startswith('lib/arm64-v8a/')):
                if name == 'lib/arm64-v8a/libikernel.so':
                    out.writestr(name,kernel.read_bytes())
                elif name == 'lib/arm64-v8a/libfwprep.so':
                    out.writestr(name,prep.read_bytes())
                else:
                    out.writestr(name,so.read_bytes() if name.endswith('/libidroidpanel.so') else src.read(name))
        out.write('CREDITS.md','assets/AIOS-CREDITS.md')
    run(bt/'zipalign','-f','4',base,work/'aligned.apk')
    key = signing_keystore()
    if not key.exists():
        key.parent.mkdir(parents=True, exist_ok=True)
        run('keytool','-genkeypair','-keystore',key,'-storepass','android','-alias','debug','-keyalg','RSA',
            '-keysize','2048','-validity','3650','-dname','CN=AIOS Local Development')
    output = ROOT/'build'/('AIOS-preview.apk' if preview else 'AIOS-arm64.apk')
    sign = ['java','-jar',bt/'lib/apksigner.jar']
    run(*sign,'sign','--ks',key,'--ks-pass','pass:android','--out',output,work/'aligned.apk')
    run(*sign,'verify',output)
    verify(output, preview)
    print(output,hashlib.sha256(output.read_bytes()).hexdigest())

if __name__ == '__main__':
    if work.is_symlink() or work.resolve().parent != ROOT/'build': raise ValueError('Invalid build directory')
    if work.exists(): shutil.rmtree(work)
    work.mkdir()
    test()
    if '--test' not in sys.argv:
        sources()
        if '--prepare' not in sys.argv: package()
