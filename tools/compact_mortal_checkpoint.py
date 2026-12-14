"""Compact a trusted Mortal v4 ZIP checkpoint for offline review. Requires CPU PyTorch.

Adapted from lsp-majsoul-unlock/tools/compact_mortal_checkpoint.py (eef9fbd).
SPDX-License-Identifier: GPL-3.0-only
"""
import argparse
import hashlib
import os
from pathlib import Path
import tempfile
import zipfile

MIB = 1024 * 1024
LIMIT = 300 * MIB
NETWORKS = ('mortal', 'current_dqn')


def require(condition, message):
    if not condition:
        raise ValueError(message)


def check_zip(stream):
    require(0 < stream.seek(0, os.SEEK_END) <= LIMIT, 'Expected 1 byte to 300 MiB')
    stream.seek(0)
    with zipfile.ZipFile(stream) as archive:
        entries = archive.infolist()
        require(len(entries) <= 5000, 'Too many ZIP entries')
        require(len(set(archive.namelist())) == len(entries), 'Duplicate ZIP entry')
        require(all(e.file_size <= LIMIT for e in entries), 'ZIP entry exceeds 300 MiB')
        require(sum(e.file_size for e in entries) <= 600 * MIB, 'Expanded data exceeds 600 MiB')
        meta = [e for e in entries if e.filename.split('/')[-1] == 'data.pkl']
        require(len(meta) == 1 and 0 < meta[0].file_size <= 4 * MIB, 'Expected one data.pkl of at most 4 MiB')
    stream.seek(0)


def layout(source):
    brain, head = (source[name] for name in NETWORKS)
    width, channels, kernel = brain['encoder.net.0.weight'].shape
    actions = {775: 44, 1012: 46}.get(channels)
    require(actions and kernel == 3 and 1 <= width <= 512, 'Expected Mortal v4 775/44 or 1012/46')
    require(tuple(head['net.weight'].shape) == (actions + 1, 1024)
            and tuple(head['net.bias'].shape) == (actions + 1,), 'Incompatible v4 dueling head')
    require(source.get('config', {}).get('control', {}).get('version', 4) == 4, 'Expected version 4')
    blocks = 0
    while f'encoder.net.{blocks+1}.res_unit.2.weight' in brain:
        blocks += 1
    require(1 <= blocks <= 128, 'Unsupported residual block count')
    return (3 if channels == 775 else 4), width, blocks, actions


def compact(source_path, output_path):
    require(source_path.resolve() != output_path.resolve() and not os.path.lexists(output_path),
            'Choose a new output path')
    with source_path.open('rb') as stream:
        check_zip(stream)
        import torch
        source = torch.load(stream, map_location='cpu', weights_only=True)
    players, width, blocks, actions = layout(source)
    result = {'config': {'control': {'version': 4}, 'resnet': {'conv_channels': width, 'num_blocks': blocks}}}
    total = 0
    for name in NETWORKS:
        result[name] = {}
        for key, value in source[name].items():
            require(isinstance(key, str) and isinstance(value, torch.Tensor) and value.layout == torch.strided,
                    'Expected named dense tensors')
            total += value.numel() * value.element_size()
            require(total <= LIMIT, 'Inference tensors exceed 300 MiB')
            if value.is_floating_point() or value.is_complex():
                require(torch.isfinite(value).all().item(), 'Non-finite inference weight')
            # A view can otherwise cause torch.save to include a larger training storage.
            result[name][key] = value.detach().cpu().clone(memory_format=torch.contiguous_format)
    del source
    def write_checked(staged):
        torch.save(result, staged, pickle_protocol=2)
        staged.flush()
        check_zip(staged)
        saved = torch.load(staged, map_location='cpu', weights_only=True)
        require(saved.keys() == result.keys() and saved['config'] == result['config'], 'Config mismatch')
        for name in NETWORKS:
            require(result[name].keys() == saved[name].keys(), 'Tensor key mismatch')
            for key, value in result[name].items():
                loaded = saved[name][key]
                require(value.dtype == loaded.dtype and torch.equal(value, loaded), 'Weight changed on reload')

    return players, blocks, actions, export_checked(output_path, write_checked)


def export_checked(output_path, write_checked):
    """Publish a complete, closed file without replacing an existing name."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output_path.parent, prefix='.mortal-') as tmp:
        path = Path(tmp) / 'model.pt'
        with path.open('x+b') as staged:
            write_checked(staged)
            staged.flush()
            os.fsync(staged.fileno())
        with path.open('rb') as checked:
            digest = hashlib.file_digest(checked, 'sha256').hexdigest()
        # The link is atomic and fails if another writer has already published.
        os.link(path, output_path)
        return digest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('input', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    try:
        players, blocks, actions, digest = compact(args.input, args.output)
    except (OSError, ValueError, TypeError, KeyError, AttributeError, ImportError, RuntimeError, zipfile.BadZipFile) as error:
        parser.error(str(error))
    print(f'{players}-player Mortal v4, {blocks} blocks, {actions} actions')
    print(f'{args.input.stat().st_size} -> {args.output.stat().st_size} bytes')
    print(f'{digest}  {args.output.name}')


if __name__ == '__main__':
    main()
