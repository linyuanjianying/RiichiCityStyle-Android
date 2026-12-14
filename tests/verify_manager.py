"""Check the two signed manager APKs from the repo root. Emit sha256sum records on success."""
import argparse
import hashlib
import os
from pathlib import Path
import platform
import re
import subprocess
import sys
import zipfile


TOOLS = Path(os.environ.get('ANDROID_HOME') or '/workspace/android-sdk') / 'build-tools/35.0.0'
PACKAGE = {'name': 'dev.riichistyle.manager', 'versionCode': '25', 'versionName': '0.1.3-android.25'}
ABIS = ('arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64')
ASSETS = {
    'assets/catalog.tsv', 'assets/wardrobe.lua', 'assets/LUAJ-LICENSE.txt',
    'assets/akagi/akagi3p.safetensors', 'assets/akagi/akagi4p.safetensors',
    'assets/akagi/LICENSE.txt', 'assets/akagi/NOTICE',
    'assets/ort/LICENSE', 'assets/ort/ThirdPartyNotices.txt',
    'assets/mortal/Mortal-LICENSE.txt', 'assets/mortal/NOTICE-Mortal',
    'assets/mortal/LICENSE', 'assets/mortal/NOTICE', 'assets/mortal/PORT-NOTICE.txt',
}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def check_manifest(aapt, apk):
    # Inspect the packaged manifest with SDK 35, including component and filter boundaries.
    tree = subprocess.check_output([*aapt, 'dump', 'xmltree', '--file', 'AndroidManifest.xml', apk], text=True)
    nodes, stack = [], []
    for line in tree.splitlines():
        tag = re.match(r'^(\s*)E: ([\w-]+)', line)
        if tag:
            indent = len(tag[1])
            while stack and stack[-1][0] >= indent:
                stack.pop()
            node = (tag[2], {}, [])
            if stack:
                stack[-1][1][2].append(node)
            stack.append((indent, node))
            nodes.append(node)
        attr = re.match(r'^\s*A: .*android:(\w+)(?:\(0x[\da-fA-F]+\))?=(?:"([^"]*)"|(true|false))', line)
        if stack and attr:
            stack[-1][1][1][attr[1]] = attr[2] if attr[2] is not None else attr[3]
    permissions = {a.get('name') for tag, a, _ in nodes if tag.startswith('uses-permission')}
    expected = {'android.permission.' + name for name in ('INTERNET', 'REQUEST_INSTALL_PACKAGES',
                'SYSTEM_ALERT_WINDOW', 'POST_NOTIFICATIONS', 'FOREGROUND_SERVICE', 'FOREGROUND_SERVICE_SPECIAL_USE')}
    require(permissions == expected, f'{apk}: unexpected permissions: {permissions ^ expected}')
    components = {a.get('name'): (a, children) for tag, a, children in nodes
                  if tag in ('activity', 'activity-alias', 'provider', 'service', 'receiver')}
    public = {name for name, (a, _) in components.items() if a.get('exported') != 'false'}
    require(public == {'.HubActivity', '.ReplayShareActivity'} and '.StudyActivity' in components,
            f'{apk}: unexpected exposed components: {public}')
    filters = components['.ReplayShareActivity'][1]
    require(len(filters) == 2, f'{apk}: expected two replay filters')
    actions = set()
    for tag, _, children in filters:
        action = [a.get('name') for kind, a, _ in children if kind == 'action']
        categories = [a.get('name') for kind, a, _ in children if kind == 'category']
        require(tag == 'intent-filter' and len(action) == 1 and categories == ['android.intent.category.DEFAULT'],
                f'{apk}: malformed replay filter')
        actions.add(action[0])
        data = [a for kind, a, _ in children if kind == 'data']
        schemes = [a['scheme'] for a in data if 'scheme' in a]
        types = {a['mimeType'] for a in data if 'mimeType' in a}
        require(schemes == (['content'] if action[0] == 'android.intent.action.VIEW' else []) and
                types == {'application/json', 'application/jsonl', 'application/x-ndjson', 'application/jsonlines',
                          'text/json', 'text/plain', 'text/x-jsonl'}, f'{apk}: unexpected replay types or schemes')
    require(actions == {'android.intent.action.SEND', 'android.intent.action.VIEW'}, f'{apk}: wrong replay actions')


def check_upgrade(previous, previous_signer, signer):
    require(previous.get('name') == PACKAGE['name'], 'Previous APK package differs')
    code = previous.get('versionCode', '')
    require(re.fullmatch(r'[1-9][0-9]{0,9}', code) and int(code) < int(PACKAGE['versionCode']),
            'Previous APK must have a lower version code')
    require(previous_signer == signer, 'Previous APK signing certificate differs')


def check_identity(apk, previous=False):
    aapt = [TOOLS / 'aapt2']
    if platform.machine() == 'aarch64' and os.access(TOOLS / 'aapt2.real', os.X_OK):
        aapt = ['qemu-x86_64', TOOLS / 'aapt2.real']
    if not previous:
        check_manifest(aapt, apk)
    badging = subprocess.check_output([*aapt, 'dump', 'badging', apk], text=True)
    header = next((line for line in badging.splitlines() if line.startswith('package: ')), '')
    attrs = dict(re.findall(r"(\w+)='([^']*)'", header))
    if not previous:
        require(PACKAGE.items() <= attrs.items(), f'{apk}: unexpected package or version: {header}')

    result = subprocess.check_output([
        'java', '-jar', TOOLS / 'lib/apksigner.jar', 'verify', '--print-certs', apk,
    ], text=True)
    signers = re.findall(r'^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$', result, re.M)
    require(len(signers) == 1, f'{apk}: expected exactly one signing certificate')
    signer = signers[0].lower()
    return (attrs, signer) if previous else signer


def check_contents(apk, abis):
    libraries = {f'lib/{abi}/{name}' for abi in abis
                 for name in ('libonnxruntime.so', 'libonnxruntime4j_jni.so', 'libcityreview.so')}
    with zipfile.ZipFile(apk) as archive, zipfile.ZipFile('libs/onnxruntime-android-1.30.0.aar') as ort:
        entries = set(archive.namelist())
        require(len(entries) == len(archive.infolist()), f'{apk}: duplicate ZIP entries')
        private_files = ('.p12', '.pfx', '.jks', '.keystore', '.key', '.pk8', '.pem')
        require(not any(p.lower().endswith(private_files) for p in entries), f'{apk}: unexpected key file')
        require('classes.dex' in entries and archive.getinfo('classes.dex').file_size, f'{apk}: missing dex')
        assets = {p for p in entries if p.startswith('assets/') and not p.endswith('/')}
        native = {p for p in entries if (p.startswith('lib/') or p.endswith('.so')) and not p.endswith('/')}
        require(assets == ASSETS, f'{apk}: unexpected or missing assets: {assets ^ ASSETS}')
        require(native == libraries, f'{apk}: unexpected or missing libraries: {native ^ libraries}')
        for name in assets:
            data = (Path('app/src/main') / name).read_bytes()
            require(data and archive.read(name) == data, f'{apk}: asset mismatch: {name}')
        for name in native:
            if name.endswith('/libcityreview.so'):
                data = archive.read(name)
                abi = name.split('/')[1]
                require(data[:4] == b'\x7fELF' and int.from_bytes(data[18:20], 'little') == (183, 40, 3, 62)[ABIS.index(abi)], f'Wrong ELF architecture: {name}')
                for method in (b'evaluate', b'clear'):
                    require(b'Java_dev_riichistyle_manager_MortalReview_' + method + b'\x00' in data, f'JNI export missing: {name}')
            else:
                require(archive.read(name) == ort.read('jni/' + name[4:]), f'{apk}: library mismatch: {name}')


def check_source(source):
    import package_manager as pkg
    expected = f"RiichiCityStyle-{PACKAGE['versionName']}-manager-source.zip"
    require(source.name == expected, f'Expected source filename {expected}')
    paths = pkg.inputs()
    with zipfile.ZipFile(source) as archive:
        require(archive.namelist() == [pkg.PREFIX + p for p in paths], 'Source entries differ from manifest')
        for path, entry in zip(paths, archive.infolist()):
            local = pkg.ROOT / path
            require(entry.file_size == local.stat().st_size and entry.external_attr >> 16 ==
                    (0o100755 if path.endswith('.sh') else 0o100644) and archive.read(entry) == local.read_bytes(),
                    f'Source entry differs from checkout: {path}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('arm64', type=Path)
    parser.add_argument('universal', type=Path)
    parser.add_argument('--previous', type=Path, help='Trusted previous manager APK for upgrade verification')
    parser.add_argument('--source', type=Path, help='Source archive to verify against this checkout')
    args = parser.parse_args()
    for path in (args.arm64, args.universal, args.previous, args.source):
        if path is not None:
            require(path.is_file(), f'Missing artifact: {path}')
    if args.previous:
        require(args.source, 'Upgrade verification needs the corresponding source ZIP')
    records = []
    signers = set()
    for apk, suffix, abis in [(args.arm64, '', ABIS[:1]), (args.universal, '-universal', ABIS)]:
        expected = f"RiichiCityStyle-{PACKAGE['versionName']}{suffix}.apk"
        require(apk.name == expected, f'{apk}: expected filename {expected}')
        signers.add(check_identity(apk))
        check_contents(apk, abis)
        records.append(f'{hashlib.sha256(apk.read_bytes()).hexdigest()}  {apk.name}')
    require(len(signers) == 1, 'Manager APKs have different signing certificates')
    signer = signers.pop()
    if args.previous:
        attrs, previous_signer = check_identity(args.previous, previous=True)
        check_upgrade(attrs, previous_signer, signer)
        print(f"Upgrade verified: {attrs['versionCode']} -> {PACKAGE['versionCode']}", file=sys.stderr)
    with zipfile.ZipFile(args.arm64) as arm, zipfile.ZipFile(args.universal) as universal:
        require(arm.read('classes.dex') == universal.read('classes.dex'), 'Manager DEX files differ')
    if args.source:
        check_source(args.source)
        records.append(f'{hashlib.sha256(args.source.read_bytes()).hexdigest()}  {args.source.name}')
    print(f"Verified {PACKAGE['name']} {PACKAGE['versionName']} signer SHA-256 {signer}", file=sys.stderr)
    print(*records, sep='\n')


if __name__ == '__main__':
    main()
