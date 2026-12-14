"""GitHub Actions adapter for verified RiichiCityStyle releases. GPL-3.0."""
import argparse
import asyncio
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory

import publish_telegram_apks as pub

TAG = 'v' + pub.VERSION
ERROR = pub.DeliveryError


def api(path, **fields):
    command = ['gh', 'api', 'repos/{owner}/{repo}' + ('/' + path if path else '')]
    for key, value in fields.items():
        command.extend(['-f', key + '=' + value])
    return json.loads(subprocess.check_output(command, stderr=subprocess.DEVNULL))


class Receipts:
    """One serialized workflow per repository. GitHub returns newest statuses first."""
    def __init__(self, commit, request=api):
        self.commit, self.request = commit, request

    @staticmethod
    def context(peer, digest):
        return 'riichistyle/telegram/' + sha256(f'{peer}:{digest}'.encode()).hexdigest()

    def latest(self, peer, digest):
        context = self.context(peer, digest)
        for page in range(1, 101):
            rows = self.request(f'commits/{self.commit}/statuses?per_page=100&page={page}')
            if not isinstance(rows, list):
                raise ERROR('Cannot read release status history')
            for row in rows:
                if row['context'] == context:
                    return row['state']
            if len(rows) < 100:
                return None
        raise ERROR('Status history truncated')

    def write(self, peer, digest, state):
        key = self.context(peer, digest)
        row = self.request('statuses/' + self.commit, context=key, state=state,
                           description='RiichiCityStyle APK delivery')
        if row.get('state') != state or row.get('context') != key:
            raise ERROR('Could not persist delivery status')

    def claim(self, peer, digest):
        last = self.latest(peer, digest)
        if last == 'success':
            return False
        if last not in (None, 'failure'):
            raise ERROR('Resolve pending receipt before retrying ' + digest)
        self.write(peer, digest, 'pending')
        return True

    def confirm(self, peer, digest):
        self.write(peer, digest, 'success')

    def resolve(self, peer, digest, delivered):
        if self.latest(peer, digest) != 'pending':
            raise ERROR('No matching pending receipt')
        self.write(peer, digest, 'success' if delivered else 'failure')


def select_assets(release, tag, names):
    if release.get('tag_name') != tag or release.get('draft') is not False or release.get('prerelease') is not False:
        raise ERROR('Expected a published stable release matching ' + tag)
    selected = {}
    for item in release['assets']:
        name = item['name']
        if name not in names:
            continue
        limit = 16384 if name == pub.SUMS else pub.MAX_BYTES
        if (name in selected or item.get('state') != 'uploaded' or not 0 < item['size'] <= limit
                or not re.fullmatch('sha256:[a-f0-9]{64}', item.get('digest') or '')
                or type(item['id']) is not int or item['id'] <= 0):
            raise ERROR('Invalid release asset ' + name)
        selected[name] = item
    if set(selected) != set(names):
        raise ERROR('Missing release attachments for ' + tag)
    return selected


def download(folder, assets):
    for name, item in assets.items():
        path = folder / name
        with path.open('xb') as out:
            subprocess.run(['gh', 'api', 'repos/{owner}/{repo}/releases/assets/' + str(item['id']),
                            '-H', 'Accept: application/octet-stream'], stdout=out, check=True)
        with path.open('rb') as stream:
            from hashlib import file_digest
            actual = file_digest(stream, 'sha256').hexdigest()
        if path.stat().st_size != item['size'] or item['digest'] != 'sha256:' + actual:
            raise ERROR('Downloaded asset mismatch ' + name)


def run(mode, tag, baseline, pinned, channel, channel_id, receipt):
    if mode != 'preview':
        if os.environ.get('TELEGRAM_RELEASE_ENABLED') != 'true':
            raise ERROR('Delivery disabled')
        _, peer = pub.destination(channel, channel_id)
    if mode == 'check-bot':
        return pub.main(['--check-bot', '--channel', channel, '--channel-id', channel_id])
    if tag != TAG or not re.fullmatch(r'v\d+\.\d+\.\d+-android\.[1-9]\d*', baseline):
        raise ERROR('Check current and previous release tags')
    if not re.fullmatch('[a-f0-9]{64}', pinned):
        raise ERROR('Pin the trusted previous ARM64 APK SHA-256')
    repo = api('')
    if mode != 'preview' and repo.get('visibility') != 'public':
        raise ERROR('Only preview is allowed for non-public releases')
    current = select_assets(api('releases/tags/' + tag), tag, (*pub.FILES, pub.SUMS))
    old_name = 'RiichiCityStyle-' + baseline[1:] + '.apk'
    previous = select_assets(api('releases/tags/' + baseline), baseline, (old_name,))
    if previous[old_name]['digest'] != 'sha256:' + pinned:
        raise ERROR('Previous APK digest differs from the trusted baseline')
    commit = api('commits/' + tag)['sha']
    if not re.fullmatch('[0-9a-f]{40}', commit):
        raise ERROR('Unresolved release commit')
    with TemporaryDirectory() as tmp, TemporaryDirectory() as checked:
        folder = Path(tmp)
        download(folder, current)
        download(folder, previous)
        files = pub.stage(folder, Path(checked), folder / old_name)
        for path, digest in files:
            print(path.name, digest)
        if mode == 'preview':
            print('Release verified. No delivery requested.')
            return
        history = Receipts(commit, api)
        if mode in ('confirmed-sent', 'confirmed-unsent'):
            if receipt not in {digest for _, digest in files}:
                raise ERROR('Expected the SHA-256 of an APK in this release')
            history.resolve(peer, receipt, mode == 'confirmed-sent')
            return
        if mode != 'publish':
            raise ERROR('Unknown delivery mode')
        url = f"https://github.com/{repo['full_name']}/releases/download/{tag}/{pub.FILES[2]}"
        args = argparse.Namespace(channel=channel, channel_id=channel_id, check_bot=False, source_url=url)
        asyncio.run(pub.online(args, files, history))


if __name__ == '__main__':
    os.umask(0o077)
    env = os.environ
    try:
        run(env.get('MODE', 'preview'), env.get('RELEASE_TAG') or TAG, env.get('PREVIOUS_TAG', ''),
            env.get('PREVIOUS_SHA256', ''), env.get('CHANNEL'), env.get('CHANNEL_ID'), env.get('RECEIPT'))
    except ERROR as exc:
        sys.exit(str(exc))
    except Exception as exc:
        sys.exit(f'Operation stopped ({type(exc).__name__}). Check release assets and pending receipts.')
