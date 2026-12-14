"""Rebuild the manager from its source ZIP, check upgrade compatibility and export locally."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

import package_manager as package
import verify_manager as verify


def digest(path):
    with path.open('rb') as stream:
        result = hashlib.sha256()
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            result.update(chunk)
        return result.hexdigest()


def export(files, destination):
    destination.mkdir(parents=True, exist_ok=True)
    for source in files:
        target = destination / source.name
        if target.is_symlink() or (target.exists() and digest(source) != digest(target)):
            raise SystemExit(f'Refusing to replace {target}')
    for source in files:
        target = destination / source.name
        if not target.exists():
            with source.open('rb') as src, target.open('xb') as dst:
                shutil.copyfileobj(src, dst)
        verify.require(digest(source) == digest(target), f'Copy mismatch: {target}')
        print(target, target.stat().st_size, flush=True)


def offline_environment(root):
    build = root / 'build'
    rust = build / 'rust'
    cargo = rust / 'cargo'
    ort = build / 'check/onnx-jvm.jar'
    reference = build / 'score-reference'
    for path in (cargo / 'bin/cargo', rust / 'rustup', ort, reference / 'mahjong'):
        verify.require(path.exists(), f'Missing offline build dependency: {path}')
    return dict(PATH=str(cargo / 'bin') + os.pathsep + os.environ.get('PATH', ''),
                CARGO_HOME=str(cargo), RUSTUP_HOME=str(rust / 'rustup'), CARGO_NET_OFFLINE='true',
                CARGO_TARGET_DIR=str(rust / 'android'), HOST_TARGET_DIR=str(rust / 'test-target'),
                ORT_JVM_JAR=str(ort), PYTHONPATH=str(reference))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--previous', type=Path, required=True, help='Trusted previous manager APK')
    parser.add_argument('--previous-sha256', help='Check the trusted APK digest before building')
    parser.add_argument('--offline-cache', action='store_true', help='Use the prepared Rust, scoring and ONNX caches under build/')
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    root = package.ROOT
    previous = args.previous.resolve(strict=True)
    if args.previous_sha256 is not None:
        verify.require(digest(previous) == args.previous_sha256.lower(), 'Previous APK digest mismatch')
    if args.offline_cache:
        os.environ.update(offline_environment(root))
    key = (root / 'build/local.p12').resolve(strict=True)
    verify.require(key.is_file() and previous.is_file(), 'Expected regular signing and baseline files')
    os.umask(0o077)
    name = 'RiichiCityStyle-' + verify.PACKAGE['versionName']
    stage = Path(tempfile.mkdtemp(prefix='release-', dir=root / 'build'))
    print(stage, flush=True)
    package.package(stage)
    archive = stage / (name + '-manager-source.zip')
    verify.check_source(archive)
    with zipfile.ZipFile(archive) as z:
        z.extractall(stage)
    work = stage / package.PREFIX
    python = [sys.executable, '-B']
    subprocess.run([*python, 'tests/package_manager.py', stage / 'repacked'], cwd=work, check=True)
    verify.require(digest(archive) == digest(stage / 'repacked' / archive.name), 'Source repack mismatch')
    subprocess.run([*python, 'tests/test_verify_manager.py'], cwd=work, check=True)
    subprocess.run([*python, 'tools/test_publish_telegram_apks.py'], cwd=work, check=True)
    subprocess.run([*python, 'tools/test_github_release.py'], cwd=work, check=True)
    (work / 'build').mkdir()
    env = dict(os.environ, MANAGER_ONLY='1', MANAGER_SIGNING_STORE=str(key))
    if env.get('ORT_JVM_JAR'):
        env['ORT_JVM_JAR'] = str(Path(env['ORT_JVM_JAR']).resolve(strict=True))
    apks = []
    for abis, suffix in [(verify.ABIS[0], ''), (','.join(verify.ABIS), '-universal')]:
        env['MANAGER_ABIS'] = abis
        subprocess.run(['bash', 'build.sh'], cwd=work, env=env, check=True)
        apk, = (work / 'build').glob('run-*/' + name + suffix + '.apk')
        apks.append(apk)
        if not suffix:
            cases = subprocess.check_output([*python, 'tests/score_reference.py'], cwd=work)
            verify.require(len(cases.splitlines()) == 8000, 'Score reference incomplete')
            subprocess.run(['java', '-cp', str(apk.parent / 'tests') + ':libs/android-json-test.jar',
                            'dev.riichistyle.manager.ScoreTest', 'reference'], cwd=work, input=cases, check=True)
            env.pop('ORT_JVM_JAR', None)
    sums = subprocess.check_output([*python, 'tests/verify_manager.py', *apks, '--previous', previous,
                                    '--source', archive], cwd=work, text=True)
    files = [*apks, archive]
    verify.require(sums == ''.join(f'{digest(p)}  {p.name}\n' for p in files), 'Unexpected checksum records')
    verify.check_source(archive)
    manifest = stage / (name + '-SHA256SUMS.txt')
    with manifest.open('x', encoding='ascii') as out:
        out.write(sums)
    print(sums, end='')
    destination = args.out.resolve()
    export([*files, manifest], destination)
    # Read back the exported bundle using the uploader from the verified archive.
    # Preview neither loads Telegram credentials nor contacts a remote service.
    subprocess.run([*python, 'tools/publish_telegram_apks.py', destination,
                    '--preview', '--previous', previous], cwd=work, check=True)


if __name__ == '__main__':
    main()
