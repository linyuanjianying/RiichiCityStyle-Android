"""Check the final signed file, not the staging directory."""
import hashlib
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import zipfile

apk, info, signer, baseline = map(Path, sys.argv[1:])


def require(value, message):
    if not value:
        raise ValueError(message)


def cert(path):
    result = subprocess.check_output(['java', '-jar', str(signer), 'verify', '--print-certs', str(path)], text=True)
    hashes = re.findall(r'certificate SHA-256 digest: ([0-9a-fA-F]{64})', result)
    require(len(hashes) == 1, 'expected one verified signer')
    return hashes[0]


badging = info.read_text()
require("package: name='dev.riichistyle.inject' versionCode='6' versionName='0.1.3-lsp.6'" in badging, 'wrong APK metadata')
require("launchable-activity: name='dev.riichistyle.inject.StatusActivity'" in badging, 'status activity')
with zipfile.ZipFile(apk) as z:
    names = z.namelist()
    require(len(set(names)) == len(names) and z.testzip() is None, 'duplicate entries or bad CRC')
    require(z.read('assets/xposed_init').strip() == b'dev.riichistyle.inject.ModuleEntry', 'Xposed entry')
    require('assets/native_init' not in names, 'diagnostic must omit native entry')
    for name in ['META-INF/xposed/scope.list', 'assets/META-INF/xposed/scope.list']:
        require(z.read(name).strip() == b'com.riichicity.happywoods', 'scope: ' + name)
    require(z.read('assets/local_cosmetics.lua') == Path('lsp/assets/local_cosmetics.lua').read_bytes(), 'payload')
    libs = [name for name in names if name.startswith('lib/') and name.endswith('.so')]
    require(libs == ['lib/arm64-v8a/libriichiinject.so'], 'ABI list')
    so = z.read(libs[0])
    require(so[:6] == b'\x7fELF\x02\x01' and struct.unpack_from('<H', so, 18)[0] == 183, 'ARM64 ELF')
    require(b'Java_dev_riichistyle_inject_StatusActivity_nativeSelfCheck\0' in so, 'launcher JNI self-test')
    dex = z.read('classes.dex')
    for fixture in (b'Ldev/riichistyle/inject/WindowTest;', b'Lcom/happywoods/riichicity/GameMainActivity;', b'simulated missing content'):
        require(fixture not in dex, 'test fixture in APK')
    require(dex.startswith(b'dex\n') and b'0.1.3-lsp.6' in dex, 'DEX/version')
    for name in ('inject/ModuleEntry', 'inject/ExitHistory', 'inject/ExitSummary', 'inject/TablePanel', 'inject/TableWindow', 'inject/TurnGate',
                 'inject/TableVision', 'inject/ActionPlan', 'manager/HandTrial', 'manager/TablePolicy', 'manager/Akagi', 'manager/Hand'):
        require(('Ldev/riichistyle/' + name + ';').encode() in dex, name)
    for name in ('akagi3p.safetensors', 'akagi4p.safetensors', 'NOTICE', 'LICENSE.txt'):
        asset = 'assets/akagi/' + name
        data = z.read(asset)
        require(data and data == (Path('app/src/main') / asset).read_bytes(), asset)
        print(asset, hashlib.sha256(data).hexdigest())
print('APK metadata, DEX, ARM64, Xposed entry and scope, model assets PASS')
if baseline.is_file():
    require(cert(apk) == cert(baseline), 'old/new signing certificate mismatch')
    print('Baseline signature compatibility PASS')
else:
    require(not os.getenv('LSP_BASELINE_APK'), 'explicitly requested baseline missing')
    print('No baseline found, upgrade comparison SKIPPED')
