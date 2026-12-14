"""No network, bot, or GitHub credentials required."""
import asyncio
from contextlib import redirect_stdout, redirect_stderr
from hashlib import sha256
import io
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import github_release as gh
import publish_telegram_apks as pub


class Releases(unittest.TestCase):
    peer = -1001234567890
    old = 'v0.1.3-android.' + str(int(pub.verify.PACKAGE['versionCode']) - 1)
    names = (*pub.FILES, pub.SUMS)

    @staticmethod
    def release(tag, names):
        return dict(tag_name=tag, draft=False, prerelease=False, assets=[
            dict(name=name, size=3, id=i+1, state='uploaded', digest='sha256:' + sha256(b'apk').hexdigest())
            for i, name in enumerate(names)])

    def test_reject_incomplete_or_wrong_release(self):
        good = self.release(gh.TAG, self.names)
        self.assertEqual(tuple(gh.select_assets(good, gh.TAG, self.names)), self.names)
        for update in [dict(draft=True), dict(prerelease=True), dict(tag_name=self.old),
                       dict(assets=good['assets'][:-1]), dict(assets=good['assets']*2)]:
            with self.assertRaises(pub.DeliveryError):
                gh.select_assets(dict(good, **update), gh.TAG, self.names)
        for update in [dict(size=0), dict(size=pub.MAX_BYTES+1), dict(id=-1),
                       dict(state='starter'), dict(digest=None), dict(name='../other')]:
            bad = self.release(gh.TAG, self.names)
            bad['assets'][0].update(update)
            with self.assertRaises(pub.DeliveryError):
                gh.select_assets(bad, gh.TAG, self.names)

    def test_download_verifies_bytes(self):
        assets = gh.select_assets(self.release(gh.TAG, self.names), gh.TAG, self.names)
        def fake(command, stdout, check):
            self.assertTrue(check)
            stdout.write(b'bad')
        with tempfile.TemporaryDirectory() as tmp, patch.object(gh.subprocess, 'run', fake):
            with self.assertRaisesRegex(pub.DeliveryError, 'mismatch'):
                gh.download(Path(tmp), assets)

    def test_history(self):
        rows = []
        def api(path, **fields):
            if fields:
                rows.insert(0, fields)
                return fields
            if path.endswith('page=1'):
                return [{'context':'unrelated'}]*100
            return rows
        history = lambda: gh.Receipts('a'*40, api)
        calls = []
        async def send(path, digest, key):
            calls.append((path, key))
            return len(calls) != 2
        files = [(Path(name), c*64) for name, c in zip(pub.FILES, 'ab')]
        def attempt():
            with redirect_stdout(io.StringIO()):
                asyncio.run(pub.deliver(history(), self.peer, files, send))
        with self.assertRaisesRegex(pub.DeliveryError, 'not confirmed'):
            attempt()
        with self.assertRaisesRegex(pub.DeliveryError, 'pending'):
            attempt()
        self.assertEqual(len(calls), 2)
        history().resolve(self.peer, 'b'*64, False)
        attempt()
        attempt()
        self.assertEqual(len(calls), 3)
        self.assertEqual(calls[1], calls[2])
        with self.assertRaises(pub.DeliveryError):
            history().resolve(self.peer, 'a'*64, False)
        self.assertTrue(history().claim(self.peer-1, 'a'*64))
        history().resolve(self.peer-1, 'a'*64, True)
        self.assertFalse(history().claim(self.peer-1, 'a'*64))

    def test_restart_after_lost_receipt(self):
        # Exercise the same entry point as three separate runners and a manual review.
        rows, attempts = [], []
        old_apk = 'RiichiCityStyle-' + self.old[1:] + '.apk'
        records = {'': dict(full_name='example/manager', visibility='public'),
                   'commits/'+gh.TAG: {'sha':'b'*40},
                   'releases/tags/'+gh.TAG: self.release(gh.TAG, self.names),
                   'releases/tags/'+self.old: self.release(self.old, [old_apk])}
        def api(path, **fields):
            if fields:
                self.assertEqual(path, 'statuses/'+'b'*40)
                rows.insert(0, fields)
                return fields
            if '/statuses?' in path:
                return rows
            return records[path]
        files = [(Path(name), c*64) for name, c in zip(pub.FILES, 'ab')]
        async def online(args, attachments, history):
            async def send(path, digest, key):
                attempts.append((path.name, key))
                if len(attempts) == 2:
                    raise TimeoutError()
                return True
            await pub.deliver(history, self.peer, attachments, send)
        def run(mode='publish', receipt=None):
            gh.run(mode, gh.TAG, self.old, sha256(b'apk').hexdigest(), '@example', str(self.peer), receipt)
        with patch.dict(os.environ, TELEGRAM_RELEASE_ENABLED='true'), patch.object(gh, 'api', api), \
                patch.object(gh, 'download'), patch.object(pub, 'stage', return_value=files), \
                patch.object(pub, 'online', online), redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
            with self.assertRaises(TimeoutError):
                run()
            with self.assertRaisesRegex(pub.DeliveryError, 'pending'):
                run()
            with self.assertRaisesRegex(pub.DeliveryError, 'SHA-256'):
                run('confirmed-unsent', 'c'*64)
            run('confirmed-unsent', 'b'*64)
            self.assertEqual(len(attempts), 2)
            run()
            run()
        self.assertEqual([x[0] for x in attempts], [pub.FILES[0], pub.FILES[1], pub.FILES[1]])
        self.assertEqual(attempts[1], attempts[2])

    def test_fail_closed(self):
        with self.assertRaisesRegex(pub.DeliveryError, 'persist'):
            gh.Receipts('a'*40, lambda path, **kw: {} if kw else []).claim(self.peer, 'a'*64)
        with self.assertRaisesRegex(pub.DeliveryError, 'truncated'):
            gh.Receipts('a'*40, lambda path: [{'context':'other'}]*100).claim(self.peer, 'a'*64)

    def test_modes(self):
        old_apk = 'RiichiCityStyle-' + self.old[1:] + '.apk'
        repo = dict(full_name='example/manager', visibility='private')
        records = {'':repo, 'commits/'+gh.TAG:{'sha':'a'*40},
                   'releases/tags/'+gh.TAG:self.release(gh.TAG, self.names),
                   'releases/tags/'+self.old:self.release(self.old, [old_apk])}
        def run(mode, pinned=sha256(b'apk').hexdigest()):
            gh.run(mode, gh.TAG, self.old, pinned, '@example', str(self.peer), None)
        with patch.dict(os.environ, {}, clear=True), patch.object(gh, 'api', side_effect=records.__getitem__) as lookup, \
                patch.object(gh, 'download') as download, patch.object(pub, 'stage', return_value=[]), \
                patch.object(pub, 'online') as online, redirect_stdout(io.StringIO()):
            with self.assertRaisesRegex(pub.DeliveryError, 'disabled'):
                run('publish')
            lookup.assert_not_called()
            os.environ['TELEGRAM_RELEASE_ENABLED'] = 'true'
            with self.assertRaisesRegex(pub.DeliveryError, 'non-public'):
                run('publish')
            with self.assertRaisesRegex(pub.DeliveryError, 'baseline'):
                run('preview', '0'*64)
            download.assert_not_called()
            run('preview')
            self.assertEqual(download.call_count, 2)
            online.assert_not_called()
            repo['visibility']='public'
            run('publish')
            online.assert_awaited_once()
            self.assertTrue(online.await_args.args[0].source_url.endswith('/'+gh.TAG+'/'+pub.FILES[2]))


if __name__ == '__main__':
    unittest.main()
