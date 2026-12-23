#!/usr/bin/env python3
"""Builds the app from this folder and the two design-kit ZIPs.

    python3 build.py kit1.zip kit2.zip [-o cyberdrop.apk] [--key key.p12]

Needs Java 17 or newer and aapt2, zipalign and apksigner on the PATH (Ubuntu: apt install aapt zipalign apksigner).
Everything else is downloaded once into build/lib and checked. Keep the key: Android only accepts an update signed with
the same one, otherwise the app has to be removed first and set up again."""
import argparse, hashlib, os, pathlib, shutil, subprocess, sys, urllib.request, zipfile

HERE = pathlib.Path(__file__).resolve().parent
MAVEN = ['https://repo1.maven.org/maven2/', 'https://maven-central.storage-download.googleapis.com/maven2/']
RIKKA = 'dev/rikka/shizuku/'
LIBS = {
    'android-17.jar': (MAVEN, 'org/robolectric/android-all/17-robolectric-16653203/android-all-17-robolectric-16653203.jar', '60f983b8bf180fa0790596c22a130c79ecf18b6d991b719de23100d4d6ff61a1'),
    'android-14.jar': (MAVEN, 'org/robolectric/android-all/14-robolectric-10818077/android-all-14-robolectric-10818077.jar', '6be2218c6a53fe3c57bc22ebdc723edcb7270a8a6f187545708aa5c0ed813977'),
    'api.aar': (MAVEN, RIKKA + 'api/13.1.5/api-13.1.5.aar', '4def9bde498ef8626614c2fc5db9af4749c86f16f6c33e3f5658d35e70bab59b'),
    'aidl.aar': (MAVEN, RIKKA + 'aidl/13.1.5/aidl-13.1.5.aar', '33fe7191cdd69fcb66d649264f3b0c47acb2f3d6343afc05b98dbbff6f221963'),
    'provider.aar': (MAVEN, RIKKA + 'provider/13.1.5/provider-13.1.5.aar', 'b0f18cd9812464ec171c53cac93a819fe411718a3965c311f01eb4de265381b3'),
    'shared.aar': (MAVEN, RIKKA + 'shared/13.1.5/shared-13.1.5.aar', '4659642c9339be0a26e9c65bb8648f7ad6d8f4a465f557993ccbc78802381635'),
    'r8.jar': (['https://storage.googleapis.com/r8-releases/raw/'], '8.13.17/r8lib.jar', 'd31fd0dc751d48740009cdd9a485126acb1d0d14c59b9f05579479940f4adf74'),
}


def digest(p):
    with open(p, 'rb') as f: return hashlib.file_digest(f, 'sha256').hexdigest()


def fetch(folder):
    folder.mkdir(parents=True, exist_ok=True)
    for name, (hosts, path, want) in LIBS.items():
        f = folder / name
        if f.exists() and digest(f) == want: continue
        for host in hosts:
            print('downloading', name)
            try:
                with urllib.request.urlopen(host + path, timeout=120) as r, open(f, 'wb') as o: shutil.copyfileobj(r, o, 1 << 20)
            except OSError as e:
                print('  ', host, e); continue
            if digest(f) == want: break
            f.unlink()
        else:
            sys.exit(f'{name} could not be downloaded')
        if name.endswith('.aar'):
            with zipfile.ZipFile(f) as z: f.with_suffix('.classes.jar').write_bytes(z.read('classes.jar'))


def run(*a, **k):
    env = {x: v for x, v in os.environ.items() if x not in ('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS')}
    r = subprocess.run([str(x) for x in a], env=env, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, **k)
    if r.returncode: sys.exit(f'{a[0]} failed:\n{r.stdout[-6000:]}')
    return r.stdout


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('kits', nargs='+')
    p.add_argument('-o', '--out', default=str(HERE / 'build' / 'cyberdrop.apk'))
    p.add_argument('--key', default=str(HERE / 'build' / 'key.p12'), help='made on first use')
    p.add_argument('--work', default=str(HERE / 'build'))
    p.add_argument('--lib', help='where the downloads are kept')
    a = p.parse_args()
    missing = [t for t in ('java', 'javac', 'keytool', 'aapt2', 'zipalign', 'apksigner') if not shutil.which(t)]
    if missing: sys.exit('not found: ' + ', '.join(missing))
    work, app = pathlib.Path(a.work), HERE / 'app'
    lib = pathlib.Path(a.lib) if a.lib else work / 'lib'
    fetch(lib)
    new = work / 'new'
    if new.exists(): shutil.rmtree(new)
    for d in ('gen', 'cls', 'dex'): (new / d).mkdir(parents=True)

    print(run(sys.executable, '-I', HERE / 'import_kit.py', new / 'kit', *a.kits).strip())
    run('aapt2', 'compile', '--dir', app / 'res', '-o', new / 'own.zip')
    run('aapt2', 'compile', '--dir', new / 'kit', '-o', new / 'kit.zip')
    run('aapt2', 'link', '-o', new / 'app.apk', '-I', lib / 'android-14.jar', '--manifest', app / 'AndroidManifest.xml', '--java', new / 'gen', '--auto-add-overlay', new / 'own.zip', new / 'kit.zip')
    jars = [lib / f'{n}.classes.jar' for n in ('api', 'aidl', 'provider', 'shared')]
    run('javac', '--release', '17', '-nowarn', '-proc:none', '-cp', os.pathsep.join(map(str, [lib / 'android-17.jar', *jars])), '-d', new / 'cls', *(app / 'src').rglob('*.java'), *(new / 'gen').rglob('*.java'))
    java_home = pathlib.Path(shutil.which('javac')).resolve().parents[1]
    run('java', '-cp', lib / 'r8.jar', 'com.android.tools.r8.D8', '--release', '--min-api', '34', '--lib', lib / 'android-17.jar', '--lib', java_home, '--output', new / 'dex', *(new / 'cls').rglob('*.class'), *jars)
    with zipfile.ZipFile(new / 'app.apk', 'a', zipfile.ZIP_STORED) as z:
        z.write(new / 'dex' / 'classes.dex', 'classes.dex')
        for f in sorted((HERE / 'licences').iterdir()): z.write(f, 'licences/' + f.name)       # whoever gets the app gets them too
    run('zipalign', '-f', '-p', '4', new / 'app.apk', new / 'aligned.apk')

    word = os.environ.get('KEY_PASSWORD', 'cyberdrop')
    if not os.path.exists(a.key):
        run('keytool', '-genkeypair', '-keystore', a.key, '-storetype', 'PKCS12', '-storepass', word, '-alias', 'k', '-keyalg', 'EC', '-groupname', 'secp256r1', '-sigalg', 'SHA256withECDSA', '-validity', '10000', '-dname', 'CN=CyberDropdown')
        print('new signing key:', a.key)
    run('apksigner', 'sign', '--ks', a.key, '--ks-pass', 'pass:' + word, '--min-sdk-version', '34', '--out', a.out, new / 'aligned.apk')
    run('apksigner', 'verify', '--min-sdk-version', '34', a.out)
    print(a.out, os.path.getsize(a.out) // 1024, 'KB')


if __name__ == '__main__':
    main()
