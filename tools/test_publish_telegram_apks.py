"""Offline delivery regressions. No Telegram client or credentials required."""
import asyncio
from contextlib import closing, redirect_stdout, redirect_stderr
import io
import os
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import publish_telegram_apks as pub


class Delivery(unittest.TestCase):
    peer = -1001234567890
    files = [(Path(pub.FILES[0]), 'a'*64), (Path(pub.FILES[1]), 'b'*64)]

    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        self.db = self.folder / 'delivery.db'

    def run_send(self, send, peer=None):
        with closing(pub.ledger(self.db)) as db, redirect_stdout(io.StringIO()):
            asyncio.run(pub.deliver(db, peer or self.peer, self.files, send))

    def test_crash_and_manual_recovery(self):
        calls = []
        async def send(path, digest, key):
            calls.append((path.name, key))
            if len(calls) == 2:
                raise TimeoutError('remote error text')
            return True
        errors = io.StringIO()
        with redirect_stderr(errors), self.assertRaises(TimeoutError):
            self.run_send(send)
        self.assertIn(pub.FILES[1], errors.getvalue())
        self.assertIn('b'*64, errors.getvalue())
        self.assertNotIn('remote error text', errors.getvalue())
        with self.assertRaisesRegex(ValueError, 'pending'):
            self.run_send(send)
        self.assertEqual(len(calls), 2)
        with closing(pub.ledger(self.db)) as db:
            self.assertEqual(pub.status(db, self.peer, 'a'*64), 'sent')
            self.assertEqual(pub.status(db, self.peer, 'b'*64), 'pending')
            with self.assertRaises(ValueError):
                pub.reconcile(db, self.peer, 'a'*64, False)
        pub.main(['--ledger', str(self.db), '--channel', '@testchannel', '--channel-id', str(self.peer),
                  '--confirmed-unsent', 'b'*64])
        self.run_send(send)
        self.run_send(send)
        self.assertEqual([item[0] for item in calls], [pub.FILES[0], pub.FILES[1], pub.FILES[1]])
        self.assertEqual(calls[1], calls[2])
        self.run_send(send, self.peer-1)
        self.assertEqual(len(calls), 5)
        self.assertNotEqual(calls[0][1], calls[3][1])

    def test_missing_ack_and_duplicate_claim(self):
        calls = []
        async def send(path, digest, key):
            with closing(pub.ledger(self.db)) as guard:
                with self.assertRaisesRegex(ValueError, 'pending'):
                    await pub.deliver(guard, self.peer, [(path, digest)], send)
            calls.append(digest)
            return False
        with self.assertRaisesRegex(ValueError, 'not confirmed'):
            self.run_send(send)
        pub.main(['--ledger', str(self.db), '--channel', '@testchannel', '--channel-id', str(self.peer),
                  '--confirmed-sent', 'a'*64])
        with self.assertRaisesRegex(ValueError, 'not confirmed'):
            self.run_send(send)
        self.assertEqual(calls, ['a'*64, 'b'*64])

    def test_target(self):
        self.assertEqual(pub.destination('@TestChannel', str(self.peer)), ('@testchannel', self.peer))
        for pair in [('', str(self.peer)), ('@testchannel', '1234'), ('@testchannel', None)]:
            with self.assertRaises(ValueError):
                pub.destination(*pair)
        target = SimpleNamespace(broadcast=True, admin_rights=SimpleNamespace(post_messages=True))
        pub.check_target(target, self.peer, self.peer)
        with self.assertRaises(ValueError):
            pub.check_target(target, self.peer, self.peer-1)
        target.admin_rights.post_messages = False
        with self.assertRaises(ValueError):
            pub.check_target(target, self.peer, self.peer)
        target.admin_rights = None
        with self.assertRaises(ValueError):
            pub.check_target(target, self.peer, self.peer)

    def test_opt_in(self):
        channel = ['--channel', '@testchannel', '--channel-id', str(self.peer)]
        with patch.object(pub, 'online') as online, patch.dict(os.environ, {}, clear=True), redirect_stderr(io.StringIO()):
            for mode in ['--publish', '--check-bot']:
                with self.assertRaises(SystemExit):
                    pub.main([mode, *channel])
            os.environ['TELEGRAM_RELEASE_ENABLED'] = 'true'
            with self.assertRaises(SystemExit):
                pub.main(['--publish', *channel])
            with patch.object(pub, 'stage', return_value=[]), redirect_stdout(io.StringIO()):
                pub.main([str(self.folder)])
            online.assert_not_called()

    def test_stage(self):
        for name in pub.FILES:
            (self.folder/name).write_bytes(b'test')
        sums = self.folder/pub.SUMS
        def stage():
            with TemporaryDirectory() as tmp:
                return pub.stage(self.folder, Path(tmp), None)
        with patch.object(pub.subprocess, 'check_output', return_value=b'verified\n') as verify:
            with self.assertRaises(ValueError):
                stage()
            verify.assert_not_called()
            sums.write_bytes(b'wrong\n')
            with self.assertRaises(ValueError):
                stage()
            sums.write_bytes(b'verified\n')
            self.assertEqual([p.name for p, _ in stage()], list(pub.FILES[:2]))
            with patch.object(pub, 'MAX_BYTES', 3), self.assertRaises(ValueError):
                stage()


if __name__ == '__main__':
    unittest.main()
