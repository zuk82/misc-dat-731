"""Compare ordered DEX strings and classify D8 checksum map differences."""
import json
import struct
import sys
from zipfile import ZipFile


def strings(data):
    count, offset = struct.unpack_from('<II', data, 56)
    for i in range(count):
        start = struct.unpack_from('<I', data, offset + i * 4)[0]
        while data[start] & 128:
            start += 1
        yield data[start + 1:data.index(b'\0', start + 1)]


print('dex', 'changed_strings', 'changed_maps', 'different_keys', 'different_values',
      'synthetic_values', sep='\t')
with ZipFile(sys.argv[1]) as left, ZipFile(sys.argv[2]) as right:
    for name in sorted(left.namelist()):
        if not name.endswith('.dex') or left.read(name) == right.read(name):
            continue
        a, b = list(strings(left.read(name))), list(strings(right.read(name)))
        assert len(a) == len(b)
        changes = [(x, y) for x, y in zip(a, b) if x != y]
        maps, keys, values, synthetic = 0, 0, 0, 0
        for x, y in changes:
            if x.startswith(b'~~~{') and y.startswith(b'~~~{'):
                one, two = json.loads(x[3:]), json.loads(y[3:])
                maps += 1
                keys += len(one.keys() ^ two.keys())
                changed = [k for k in one.keys() & two.keys() if one[k] != two[k]]
                values += len(changed)
                synthetic += sum('$$ExternalSynthetic' in k for k in changed)
        print(name, len(changes), maps, keys, values, synthetic, sep='\t')
