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
require("package: name='dev.riichistyle.inject' versionCode='36' versionName='0.1.3-lsp.36'" in badging, 'wrong APK metadata')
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
    require(sorted(libs) == sorted(['lib/arm64-v8a/libriichiinject.so',
                                   'lib/arm64-v8a/libcityreview.so',
                                   'lib/arm64-v8a/libonnxruntime.so',
                                   'lib/arm64-v8a/libonnxruntime4j_jni.so']), 'ABI list')
    so = z.read('lib/arm64-v8a/libriichiinject.so')
    require(so[:6] == b'\x7fELF\x02\x01' and struct.unpack_from('<H', so, 18)[0] == 183, 'ARM64 ELF')
    require(b'Java_dev_riichistyle_inject_StatusActivity_nativeSelfCheck\0' in so, 'launcher JNI self-test')
    require(b'dev/riichistyle/inject/LiveSocket' in so and b'onSocketData' in so, 'WebSocket observer JNI callback')
    require(b'BestHTTP.WebSocket.Send' in so and b'<OnInternalRequestUpgraded>b__' in so, 'WebSocket observer hooks')
    dex = z.read('classes.dex')
    all_dex = b''.join(z.read(name) for name in names if re.fullmatch(r'classes\d*\.dex', name))
    require(len(all_dex) >= len(dex), 'dex present')
    for fixture in (b'Ldev/riichistyle/inject/WindowTest;', b'Lcom/happywoods/riichicity/GameMainActivity;', b'simulated missing content'):
        require(fixture not in all_dex, 'test fixture in APK')
    require(b'dev.riichistyle.manager' not in all_dex and '打开装扮管理'.encode() not in all_dex, 'retired manager shortcut')
    require(dex.startswith(b'dex\n') and b'0.1.3-lsp.36' in all_dex, 'DEX/version')
    for obsolete in ('单步','连续练习','开始连续','练习切牌','校准','双标记','录入牌面','rc-table-','quickDraft','读取手牌','只看建议','启动无人值守','确认开始','Ldev/riichistyle/inject/ActionPlan;',
                     'Ldev/riichistyle/inject/TableVision$Marker;', 'Ldev/riichistyle/inject/TableWindow$Calibration;', '定时停止'):
        require(obsolete.encode() not in all_dex, 'obsolete control: ' + obsolete)
    for current in ('控制','状态','设置','出牌提示','无人值守','自动识别','详细日志','复制日志','当前可操作状态','当前结构化牌局','无人值守状态','操作延迟','训练随机性','实时协议数据','西风','红中','自动下一局','段位场次','新星','霞月','炎阳','银河','东风战','半庄战','推荐番点','持续显示','轮到我时','隐藏把手','对手昵称','自己的昵称','定时退出'):
        require(current.encode() in all_dex, 'panel control: ' + current)
    print('Panel controls and absence of legacy editor PASS')
    for name in ('inject/ModuleEntry', 'inject/RunLog', 'inject/ExitHistory', 'inject/ExitSummary', 'inject/TablePanel', 'inject/TableWindow', 'inject/TurnGate',
                 'inject/TableVision', 'inject/VisibleRack', 'inject/RackReader', 'inject/FaceFeatures', 'manager/RackDocument', 'manager/Replay$RackState', 'inject/StatusActivity$FileRack', 'manager/HandTrial', 'manager/TablePolicy', 'manager/Akagi', 'manager/Hand'):
        require(('Ldev/riichistyle/' + name + ';').encode() in all_dex, name)
    for name in ('akagi3p.safetensors', 'akagi4p.safetensors', 'NOTICE', 'LICENSE.txt'):
        asset = 'assets/akagi/' + name
        data = z.read(asset)
        require(data and data == (Path('lsp') / asset).read_bytes(), asset)
        print(asset, hashlib.sha256(data).hexdigest())
print('APK metadata, DEX, ARM64, Xposed entry and scope, model assets PASS')
if baseline.is_file():
    require(cert(apk) == cert(baseline), 'old/new signing certificate mismatch')
    print('Baseline signature compatibility PASS')
else:
    require(not os.getenv('LSP_BASELINE_APK'), 'explicitly requested baseline missing')
    print('No baseline found, upgrade comparison SKIPPED')
