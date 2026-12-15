"""Archive the standalone module, including its model files and notices."""
import hashlib
from pathlib import Path
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PREFIX = 'RiichiCityStyle-Android/'


def inputs():
    names = ['examples/riichi-city-sanma.jsonl', 'examples/riichi-city-calls.jsonl', 'LICENSE', 'NOTICE', 'build.sh', 'tools/verify_lsp.py', 'tools/package_lsp.py',
             'README.md', 'HANDOFF.md', 'tools/COPYING', 'tools/compact_mortal_checkpoint.py',
             'tools/test_compact_mortal_checkpoint.py']
    names.extend('libs/' + lib + '.jar' for lib in ('api-82', 'luaj-jse-3.0.1', 'android-json-test', 'lspatch-1.2'))
    names.append('libs/onnxruntime-android-1.30.0.aar')
    for path in (ROOT / 'libs' / 'lspatch-assets').rglob('*'):
        if path.is_file(): names.append(path.relative_to(ROOT).as_posix())
    for path in (ROOT / 'offline-engine').rglob('*'):
        if path.is_file(): names.append(path.relative_to(ROOT).as_posix())
    resources = {
        'lsp/assets/akagi/' + name for name in
        ('LICENSE.txt', 'NOTICE', 'akagi3p.safetensors', 'akagi4p.safetensors')
    }
    resources.update({'lsp/tests/akagi/parity_3p.json', 'lsp/tests/akagi/parity_4p.json',
                      'lsp/licenses/LUAJ-LICENSE.txt', 'lsp/licenses/ort/LICENSE',
                      'lsp/licenses/ort/ThirdPartyNotices.txt'})
    resources.update('lsp/licenses/mortal/' + name for name in
                     ('LICENSE','NOTICE','NOTICE-Mortal','Mortal-LICENSE.txt','PORT-NOTICE.txt'))
    names.extend(resources)
    for path in (ROOT / 'lsp').rglob('*'):
        if path.is_symlink():
            raise ValueError('symlink in module tree')
        if not path.is_file():
            continue
        if path.relative_to(ROOT).as_posix() in resources:
            continue
        if path.suffix not in ('.java', '.cpp', '.h', '.lua', '.xml', '.md', '.list') and path.name not in ('xposed_init', 'native_init'):
            raise ValueError('review unexpected file before packaging: ' + str(path))
        names.append(path.relative_to(ROOT).as_posix())
    return sorted(names)


def package(dest):
    names = inputs()
    expected = {}
    for name in names:
        path = ROOT / name
        if path.resolve() != path or not path.is_file():
            raise ValueError(name)
        data = path.read_bytes()
        if any(line.startswith(b'-----BEGIN ') and line.endswith(b'PRIVATE KEY-----') for line in data.splitlines()) or not data:
            raise ValueError('invalid source input: ' + name)
        expected[PREFIX + name] = hashlib.sha256(data).digest()
    with zipfile.ZipFile(dest, 'x', zipfile.ZIP_DEFLATED) as archive:
        for name in names:
            archive.write(ROOT / name, PREFIX + name)
    with zipfile.ZipFile(dest) as archive:
        actual = {name: hashlib.sha256(archive.read(name)).digest() for name in archive.namelist()}
        if actual != expected or len(archive.namelist()) != len(expected):
            raise ValueError('archive does not match input snapshot')
    print('Source snapshot verified:', len(names), 'files')


if __name__ == '__main__':
    package(Path(sys.argv[1]))
