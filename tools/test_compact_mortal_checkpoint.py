"""Offline checks for the manager's optional Mortal v4 converter."""
import io
import tempfile
import unittest
import zipfile
from importlib.util import find_spec
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import compact_mortal_checkpoint as converter


def fixture(channels, actions, tensor):
    return {'mortal': {'encoder.net.0.weight': tensor(8, channels, 3),
                       'encoder.net.1.res_unit.2.weight': tensor(8, 8, 3)},
            'current_dqn': {'net.weight': tensor(actions + 1, 1024), 'net.bias': tensor(actions + 1)},
            'optimizer': {'state': tensor(4096)}, 'config': {'control': {'version': 4}}}


def archive(entries):
    data = io.BytesIO()
    with zipfile.ZipFile(data, 'w', zipfile.ZIP_DEFLATED) as out:
        for name, size in entries:
            out.writestr(name, bytes(size))
    return data


class CompactTests(unittest.TestCase):
    def test_shapes(self):
        def tensor(*dims):
            return SimpleNamespace(shape=dims)
        for n, channels, actions in [(3, 775, 44), (4, 1012, 46)]:
            state = fixture(channels, actions, tensor)
            self.assertEqual(converter.layout(state), (n, 8, 1, actions))
            state['config']['control']['version'] = 3
            with self.assertRaises(ValueError):
                converter.layout(state)
            state['config']['control']['version'] = 4
            del state['mortal']['encoder.net.1.res_unit.2.weight']
            with self.assertRaises(ValueError):
                converter.layout(state)
        for channels, actions in [(934, 46), (775, 46), (1012, 44), (622, 36)]:
            with self.assertRaises(ValueError):
                converter.layout(fixture(channels, actions, tensor))

    def test_archive(self):
        data = archive([('model/data.pkl', 5), ('model/data/0', 32)])
        converter.check_zip(data)
        self.assertEqual(data.tell(), 0)
        with patch.object(converter, 'LIMIT', data.getbuffer().nbytes - 1), self.assertRaises(ValueError):
            converter.check_zip(data)
        for entries in [[('data/0', 3)], [('data.pkl', 0)], [('data.pkl', 4194305)],
                        [('a/data.pkl', 2), ('b/data.pkl', 2)]]:
            with self.assertRaises(ValueError):
                converter.check_zip(archive(entries))

    def test_export(self):
        import hashlib
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / 'model.pt'
            def write(stream):
                stream.write(b'checked')
                self.assertFalse(dest.exists())
            digest = converter.export_checked(dest, write)
            self.assertEqual(digest, hashlib.sha256(b'checked').hexdigest())
            self.assertEqual(dest.read_bytes(), b'checked')
            self.assertEqual(list(Path(tmp).iterdir()), [dest])

    def test_interrupted_export(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / 'model.pt'
            def fail(stream):
                stream.write(b'partial')
                raise InterruptedError()
            with self.assertRaises(InterruptedError):
                converter.export_checked(dest, fail)
            self.assertEqual(list(Path(tmp).iterdir()), [])

    def test_destination_created_during_export(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / 'model.pt'
            def race(stream):
                stream.write(b'new')
                dest.write_bytes(b'keep')
            with self.assertRaises(FileExistsError):
                converter.export_checked(dest, race)
            self.assertEqual(dest.read_bytes(), b'keep')
            self.assertEqual(list(Path(tmp).iterdir()), [dest])

    def test_existing_destination(self):
        with tempfile.TemporaryDirectory() as tmp:
            src, dst = Path(tmp) / 'in.pt', Path(tmp) / 'out.pt'
            src.write_bytes(b'original')
            dst.write_bytes(b'keep')
            for path in (src, dst):
                with self.assertRaisesRegex(ValueError, 'new output'):
                    converter.compact(src, path)
            self.assertEqual(src.read_bytes(), b'original')
            self.assertEqual(dst.read_bytes(), b'keep')

    @unittest.skipUnless(find_spec('torch'), 'optional CPU PyTorch unavailable')
    def test_tensor_round_trip(self):
        import torch
        for channels, actions in [(775, 44), (1012, 46)]:
            with tempfile.TemporaryDirectory() as tmp:
                src, dst = Path(tmp) / 'in.pt', Path(tmp) / 'out.pt'
                state = fixture(channels, actions, torch.randn)
                torch.save(state, src)
                converter.compact(src, dst)
                actual = torch.load(dst, map_location='cpu', weights_only=True)
                self.assertEqual(set(actual), {'mortal', 'current_dqn', 'config'})
                for group in converter.NETWORKS:
                    self.assertEqual(actual[group].keys(), state[group].keys())
                    for name, weight in state[group].items():
                        self.assertTrue(torch.equal(weight, actual[group][name]))
                state['current_dqn']['net.bias'][0] = float('nan')
                torch.save(state, src)
                bad = Path(tmp) / 'invalid.pt'
                with self.assertRaisesRegex(ValueError, 'Non-finite'):
                    converter.compact(src, bad)
                self.assertFalse(bad.exists())


if __name__ == '__main__':
    unittest.main()
