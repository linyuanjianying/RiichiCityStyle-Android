"""Local release preview and opt-in Telegram delivery for RiichiCityStyle.

Adapted from lsp-majsoul-unlock/tools/publish_telegram_apks.py (eef9fbd, GPLv3).
Only the two verified APKs are delivered. The source ZIP stays local.
"""
import argparse
import asyncio
from contextlib import closing
from hashlib import sha256
import os
from pathlib import Path
import re
import shutil
import sqlite3
import subprocess
import sys
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tests'))
import verify_manager as verify

VERSION = verify.PACKAGE['versionName']
BASE = 'RiichiCityStyle-' + VERSION
FILES = (BASE + '.apk', BASE + '-universal.apk', BASE + '-manager-source.zip')
SUMS = BASE + '-SHA256SUMS.txt'
MAX_BYTES = 256 * 1024 * 1024


class DeliveryError(ValueError):
    """Only locally constructed, non-sensitive messages may be shown to the operator."""


def stage(directory, target, previous=None):
    """Freeze inputs before checking. Never interpret manifest entries as paths."""
    for name in (*FILES, SUMS):
        src = directory / name
        limit = 16384 if name == SUMS else MAX_BYTES
        if src.is_symlink() or not src.is_file() or not 0 < src.stat().st_size <= limit:
            raise DeliveryError('Missing or invalid release attachment: ' + name)
        with src.open('rb') as reader, (target / name).open('xb') as writer:
            shutil.copyfileobj(reader, writer)
    files = [target / name for name in FILES]
    command = [sys.executable, '-B', 'tests/verify_manager.py', *files[:2], '--source', files[2]]
    if previous is not None:
        command.extend(['--previous', previous.resolve(strict=True)])
    expected = subprocess.check_output(command, cwd=ROOT)
    if expected != (target / SUMS).read_bytes():
        raise DeliveryError('Checksum list does not match verified release')
    return [(path, sha256(path.read_bytes()).hexdigest()) for path in files[:2]]


def destination(name, peer):
    if not re.fullmatch(r'@[A-Za-z][A-Za-z0-9_]{4,31}', name or '') or not re.fullmatch(r'-100[1-9][0-9]{4,12}', peer or ''):
        raise DeliveryError('Set both channel username and numeric ID')
    return name.lower(), int(peer)


def check_target(channel, peer_id, expected):
    rights = getattr(channel, 'admin_rights', None)
    if peer_id != expected or not getattr(channel, 'broadcast', False) or not getattr(rights, 'post_messages', False):
        raise DeliveryError('Channel ID, type or posting permission mismatch')


def ledger(path):
    path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    db = sqlite3.connect(path, isolation_level=None)
    db.execute('PRAGMA synchronous=FULL')
    db.execute('CREATE TABLE IF NOT EXISTS sent (peer INTEGER, digest TEXT, status TEXT NOT NULL, PRIMARY KEY(peer,digest))')
    return db


def status(db, peer, digest):
    row = db.execute('SELECT status FROM sent WHERE peer=? AND digest=?', (peer, digest)).fetchone()
    return row[0] if row else 'ready'


def reconcile(db, peer, digest, delivered):
    sql = ("UPDATE sent SET status='sent'" if delivered else 'DELETE FROM sent')
    changed = db.execute(sql + " WHERE peer=? AND digest=? AND status='pending'", (peer, digest))
    if changed.rowcount != 1:
        raise DeliveryError('No matching pending delivery')


class LocalReceipts:
    def __init__(self, db):
        self.db = db

    def claim(self, peer, digest):
        if status(self.db, peer, digest) == 'sent':
            return False
        claimed = self.db.execute("INSERT OR IGNORE INTO sent VALUES (?,?,'pending')", (peer, digest))
        if claimed.rowcount != 1:
            raise DeliveryError('Check the channel before resolving pending delivery ' + digest)
        return True

    def confirm(self, peer, digest):
        reconcile(self.db, peer, digest, True)


async def deliver(db, peer, attachments, send):
    receipts = LocalReceipts(db) if isinstance(db, sqlite3.Connection) else db
    for path, digest in attachments:
        if not receipts.claim(peer, digest):
            print('Already confirmed:', path.name)
            continue
        # A crash, network timeout or missing acknowledgement leaves a durable pending row.
        key = sha256(f'{peer}:{digest}'.encode()).digest()
        random_id = int.from_bytes(key[:8], 'big', signed=True) or 1
        try:
            acknowledged = await send(path, digest, random_id)
        except Exception:
            print(f'Pending verification: {path.name} {digest}', file=sys.stderr, flush=True)
            raise
        if not acknowledged:
            raise DeliveryError(f'Delivery not confirmed: {path.name} {digest}')
        receipts.confirm(peer, digest)
        print('Confirmed:', path.name)


async def online(args, attachments, receipts=None):
    from telethon import TelegramClient, functions, types, utils
    from telethon.sessions import MemorySession
    name, peer = destination(args.channel, args.channel_id)
    client = TelegramClient(MemorySession(), int(os.environ['TELEGRAM_RELEASE_API_ID']),
                            os.environ['TELEGRAM_RELEASE_API_HASH'])
    try:
        await client.start(bot_token=os.environ['TELEGRAM_RELEASE_BOT_TOKEN'])
        channel = await client.get_entity(name)
        check_target(channel, utils.get_peer_id(channel), peer)
        print('Channel verified:', name, peer)
        if args.check_bot:
            return
        target = await client.get_input_entity(channel)

        async def send(path, digest, random_id):
            uploaded = await client.upload_file(str(path))
            media = types.InputMediaUploadedDocument(file=uploaded,
                mime_type='application/vnd.android.package-archive', force_file=True,
                attributes=[types.DocumentAttributeFilename(path.name)])
            response = await client(functions.messages.SendMediaRequest(peer=target, media=media,
                message=f'{path.name}\nSHA-256 {digest}\nSource: {args.source_url}', random_id=random_id))
            return any(isinstance(item, types.UpdateMessageID) and item.random_id == random_id
                       and item.id > 0 for item in getattr(response, 'updates', []))

        if receipts is not None:
            await deliver(receipts, peer, attachments, send)
        else:
            with closing(ledger(args.ledger)) as db:
                await deliver(db, peer, attachments, send)
    finally:
        await client.disconnect()


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path, nargs='?')
    parser.add_argument('--previous', type=Path, help='Trusted previous manager APK')
    parser.add_argument('--channel', help='Explicit public channel @username')
    parser.add_argument('--channel-id', help='Matching numeric Telegram channel ID')
    parser.add_argument('--source-url', help='Public HTTPS location for the corresponding source ZIP')
    parser.add_argument('--ledger', type=Path, default=Path.home()/'.local/state/riichistyle/telegram.sqlite3')
    group = parser.add_mutually_exclusive_group()
    group.add_argument('--preview', action='store_true', help='Offline only (default)')
    group.add_argument('--check-bot', action='store_true')
    group.add_argument('--publish', action='store_true')
    group.add_argument('--confirmed-sent', metavar='SHA256')
    group.add_argument('--confirmed-unsent', metavar='SHA256')
    args = parser.parse_args(argv)
    if args.publish or args.check_bot or args.confirmed_sent is not None or args.confirmed_unsent is not None:
        _, peer = destination(args.channel, args.channel_id)
        if args.confirmed_sent is not None or args.confirmed_unsent is not None:
            digest = args.confirmed_sent if args.confirmed_sent is not None else args.confirmed_unsent
            if not re.fullmatch('[0-9a-f]{64}', digest):
                parser.error('Expected a lowercase SHA-256')
            with closing(ledger(args.ledger)) as db:
                reconcile(db, peer, digest, args.confirmed_sent is not None)
            return
        if os.environ.get('TELEGRAM_RELEASE_ENABLED') != 'true':
            parser.error('Online operations are disabled')
        if args.check_bot:
            asyncio.run(online(args, []))
            return
        if not args.previous or not re.fullmatch(r'https://[A-Za-z0-9.-]+/(?:[A-Za-z0-9._~-]+/)*' + re.escape(FILES[2]), args.source_url or ''):
            parser.error('Publishing requires --previous and a public --source-url ending in the source filename')
    if not args.directory:
        parser.error('Choose a release directory')
    with TemporaryDirectory(prefix='riichistyle-release-') as tmp:
        attachments = stage(args.directory, Path(tmp), args.previous)
        for path, digest in attachments:
            print(path.name, path.stat().st_size, digest)
        if args.publish:
            asyncio.run(online(args, attachments))
        else:
            print('Offline preview complete. No files sent.')


if __name__ == '__main__':
    os.umask(0o077)
    try:
        main()
    except DeliveryError as error:
        raise SystemExit(str(error)) from None
    except Exception as error:
        # Do not print external exception text, which may include credentials.
        raise SystemExit(f'Operation stopped ({type(error).__name__}). Check release files, configuration and pending deliveries.') from None
