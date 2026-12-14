"""Release checks that must fail before a checksum list can be emitted."""
import contextlib
import io
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

import tempfile
import release_manager as release
import verify_manager as verify


class ReleaseTests(unittest.TestCase):
    def test_missing_cache(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            paths = ['rust/cargo/bin/cargo', 'rust/rustup', 'check/onnx-jvm.jar', 'score-reference/mahjong']
            for name in paths:
                with self.assertRaisesRegex(SystemExit, 'Missing offline build dependency'):
                    release.offline_environment(root)
                target = root / 'build' / name
                target.parent.mkdir(parents=True, exist_ok=True)
                if name.endswith(('/cargo', '.jar')):
                    target.touch()
                else:
                    target.mkdir()
            env = release.offline_environment(root)
            self.assertEqual(env['CARGO_NET_OFFLINE'], 'true')
            self.assertEqual(env['ORT_JVM_JAR'], str(root / 'build/check/onnx-jvm.jar'))
            self.assertEqual(env['PYTHONPATH'], str(root / 'build/score-reference'))

    def test_wrong_baseline_before_packaging(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            previous = root / 'previous.apk'
            previous.write_bytes(b'wrong release')
            argv = ['release_manager', '--previous', str(previous), '--previous-sha256', '0'*64,
                    '--out', str(root / 'out'), '--offline-cache']
            with patch.object(sys, 'argv', argv), patch.object(release.package, 'ROOT', root), \
                    patch.object(release.package, 'package') as pack, \
                    self.assertRaisesRegex(SystemExit, 'Previous APK digest mismatch'):
                release.main()
            pack.assert_not_called()
            self.assertFalse((root / 'out').exists())

    def test_upgrade(self):
        current = verify.PACKAGE
        code = int(current['versionCode'])
        old = dict(current, versionCode=str(code - 1))
        verify.check_upgrade(old, 'a', 'a')
        for attrs, signer in [(old, 'b'), (current, 'a'), (dict(old, name='other'), 'a'),
                              (dict(old, versionCode=str(code+1)), 'a'), (dict(old, versionCode=''), 'a')]:
            with self.subTest(attrs=attrs, signer=signer), self.assertRaises(SystemExit):
                verify.check_upgrade(attrs, signer, 'a')

    def test_missing_artifact(self):
        args = ['verify_manager', 'arm', 'universal', '--previous', 'old', '--source', 'source']
        for missing in ['arm', 'universal', 'old', 'source', None]:
            out = io.StringIO()
            argv = args if missing else args[:-2]
            reason = 'Missing artifact' if missing else 'corresponding source'
            with self.subTest(missing=missing), patch.object(sys, 'argv', argv), \
                    patch.object(Path, 'is_file', lambda p: str(p) != missing), \
                    contextlib.redirect_stdout(out), self.assertRaisesRegex(SystemExit, reason):
                verify.main()
            self.assertEqual(out.getvalue(), '')


if __name__ == '__main__':
    unittest.main()
