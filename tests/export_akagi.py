"""Export the bundled fixed Akagi network for the optional ORT differential test.
No Python ML packages are needed. Only reads the checked-in F32 weights.
"""
import json
import struct
import sys
from pathlib import Path


def varint(n):
    b = bytearray()
    while n >= 128:
        b.append(128 | (n & 127))
        n >>= 7
    b.append(n)
    return bytes(b)


def field(tag, value):
    if isinstance(value, int):
        return varint(tag << 3) + varint(value)
    if isinstance(value, str):
        value = value.encode()
    return varint((tag << 3) | 2) + varint(len(value)) + value


def tensor(name, shape, data):
    return b''.join(field(1, n) for n in shape) + field(2, 1) + field(8, name) + field(9, data)


def value_info(name, shape):
    dims = b''.join(field(1, field(1, n)) for n in shape)
    return field(1, name) + field(2, field(1, field(1, 1) + field(2, dims)))


def export(n):
    weights = Path(f'app/src/main/assets/akagi/akagi{n}p.safetensors').read_bytes()
    start = 8 + struct.unpack_from('<Q', weights)[0]
    tables = json.loads(weights[8:start])
    tables.pop('__metadata__')
    params, nodes = [], []
    for key, t in tables.items():
        a, b = t['data_offsets']
        assert t['dtype'] == 'F32'
        params.append(field(5, tensor(key, t['shape'], weights[start+a:start+b])))

    def op(kind, *inputs, output=None, attr=b''):
        name = output or f'v{len(nodes)}'
        body = b''.join(field(1, i) for i in inputs) + field(2, name) + field(4, kind)
        if attr:
            body += field(5, attr)
        nodes.append(field(1, body))
        return name

    def conv(x, layer):
        pads = field(1, 'pads') + field(8, 1) + field(8, 1) + field(20, 7)
        return op('Conv', x, layer+'.weight', layer+'.bias', attr=pads)

    x = op('Relu', conv('obs', 'conv_in'))
    for i in range(3):
        first = op('Relu', conv(x, f'res.{i}.conv1'))
        x = op('Relu', op('Add', x, conv(first, f'res.{i}.conv2')))
    trans = field(1, 'transB') + field(3, 1) + field(20, 2)
    x = op('Relu', op('Gemm', op('Flatten', x), 'fc.weight', 'fc.bias', attr=trans))
    op('Gemm', x, 'head.weight', 'head.bias', output='logits', attr=trans)
    obs, count = ((1, 37, 27), 60) if n == 3 else ((1, 39, 34), 82)
    graph = b''.join(nodes) + field(2, 'Akagi') + b''.join(params)
    graph += field(11, value_info('obs', obs)) + field(12, value_info('logits', (1, count)))
    model = field(1, 8) + field(7, graph) + field(8, field(2, 17))
    for key, val in [('contract','akagi-policy-v1'), ('players',str(n)), ('obs_schema','1'),
                     ('action_codec','riichienv-core-0.4.8')]:
        model += field(14, field(1, 'majmax.'+key) + field(2, val))
    with (Path(sys.argv[1]) / f'akagi{n}p.onnx').open('xb') as f:
        f.write(model)


if __name__ == '__main__':
    for players in (3, 4):
        export(players)
