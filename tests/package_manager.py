"""Create a reproducible, manifest-only manager source ZIP from a checkout or source release."""
import argparse
import hashlib
from pathlib import Path, PurePosixPath
import re
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PREFIX = 'RiichiCityStyle-Android/'
MANIFEST = 'tests/manager-source.list'
SINGLES = {'LICENSE', 'NOTICE', 'README.md', 'PORT.md', 'build.sh', 'offline.lua', '.gitignore',
           '.github/workflows/manager.yml', 'libs/android-json-test.jar', 'libs/luaj-jse-3.0.1.jar',
           'libs/onnxruntime-android-1.30.0.aar', 'examples/riichi-city-sanma.jsonl',
           'examples/riichi-city-calls.jsonl', MANIFEST, 'tools/COPYING', 'tools/TELEGRAM.md',
           'tools/publish_telegram_apks.py', 'tools/test_publish_telegram_apks.py',
           'tools/compact_mortal_checkpoint.py', 'tools/test_compact_mortal_checkpoint.py',
           '.github/workflows/telegram-release.yml', 'tools/github_release.py', 'tools/test_github_release.py'}
SUFFIXES = {'.java', '.rs', '.onnx', '.txt', '.json', '.safetensors', '.gz', '.py', '.xml',
            '.lock', '.toml', '.sh', '.lua', '.c', '.tsv'}


def inputs():
    names = (ROOT / MANIFEST).read_text(encoding='utf-8').splitlines()
    required = SINGLES | {'app/src/main/AndroidManifest.xml', 'tests/package_manager.py',
                          'offline-engine/Akagi/native_bot/Cargo.lock', 'tests/verify_manager.py'}
    if names != sorted(set(names)) or not required.issubset(names):
        raise ValueError('Incomplete, duplicate or unsorted source list')
    for name in names:
        path = PurePosixPath(name)
        if (not name or path.is_absolute() or '..' in path.parts or str(path) != name
                or '\\' in name or ':' in name or any(ord(c)<32 for c in name)):
            raise ValueError('Invalid source path: ' + name)
        if name not in SINGLES:
            if not name.startswith(('app/src/main/', 'offline-engine/', 'tests/')) or (
                    path.suffix not in SUFFIXES and path.name not in {'LICENSE','NOTICE','NOTICE-Mortal','COPYING'}):
                raise ValueError('Unexpected source type: ' + name)
        file = ROOT / name
        if file.resolve(strict=True) != file or not file.is_file():
            raise ValueError('Expected regular file without symlinks: ' + name)
    return names


def package(out):
    names = inputs()
    version = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().get(
        '{http://schemas.android.com/apk/res/android}versionName', '')
    if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+-android\.[1-9][0-9]*', version):
        raise ValueError('Unsupported version')
    out.mkdir(parents=True, exist_ok=True)
    dest = out / ('RiichiCityStyle-' + version + '-manager-source.zip')
    with zipfile.ZipFile(dest, 'x') as archive:
        for name in names:
            entry = zipfile.ZipInfo(PREFIX + name, date_time=(2000,1,1,0,0,0))
            entry.create_system = 3
            entry.external_attr = (0o100755 if name.endswith('.sh') else 0o100644) << 16
            archive.writestr(entry, (ROOT/name).read_bytes(), compress_type=zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(dest) as archive:
        if archive.namelist() != [PREFIX + name for name in names]:
            raise ValueError('Archive entries differ from manifest')
        for name in names:
            if archive.read(PREFIX + name) != (ROOT/name).read_bytes():
                raise ValueError('Source changed while packing: ' + name)
    print(hashlib.sha256(dest.read_bytes()).hexdigest() + '  ' + dest.name)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('out', type=Path)
    package(parser.parse_args().out)
