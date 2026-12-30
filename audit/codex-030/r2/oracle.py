"""External CH30-R2 oracle. Only synthesized stimuli and public messages are inputs."""
import json
import sys
from pathlib import Path
import xml.etree.ElementTree as ET

terms = {1: ['sagu', 'aren'], 2: ['kenari', 'kemiri'], 3: ['randu', 'kapuk'],
         4: ['cendana'], 5: ['kesturi'], 6: ['teratai', 'seroja']}

def score(d):
    key = d['id']
    p, changed = int(key[1]), key[-1] == 'B'
    def events(k):
        return [e for e in d['trace'] if e['k'] == k]
    def messages(k):
        return [e['v'] for e in events(k) if 'https://' in e['v'] or 'Tujuan selesai' in e['v']]
    def before(first, second):
        return events(first)[-1]['n'] < events(second)[0]['n']
    order = [e['n'] for e in d['trace']]
    assert order == list(range(1, len(order)+1)) and 0 <= d['ms'] < 60000
    assert d['calls'] == terms[p] and d['hits'] == (terms[p][:1] if p == 2 else terms[p])
    assert d['model'] == int(p == 4) and d['projection'] == 0
    assert d['metric'] == int(p != 2) and len(events('success')) == int(p != 2)
    assert d['mainSql'] == 0 and d['maxRead'] <= 1 and d['rounds'] >= 2
    if p == 5:
        assert len(events('contender')) == 1 + changed and d['closed'] == 1
        assert len(set(e['v'] for e in events('contender'))) == 1
        assert events('reopen')[-1]['v'] == 'SUCCEEDED/closed'
    else:
        assert len(events('gate')) == len(events('observed')) == 1
        assert before('gate','observed') and before('readOK','gate')
        assert events('gate')[0]['v'] == ('beforeReturn' if p == 6 else 'main')
        assert d['prior'] == int(p != 4)
        assert d['before'] and d['after']
        assert (d['before'] != d['after']) == (changed and p != 3)
        if p != 4:
            assert d['sameChild']
        else:
            assert before('result','gate')
        assert d['rotated'] == (changed and p == 3)
        assert p == 2 or before('success','gate')
        if events('result') and p != 4:
            assert before('observed','result')
    chat, speech, history = (messages(k) for k in ('chat','speech','history'))
    deliver = not changed or p in (4,5)
    channels = [len(chat), len(speech), len(history)]
    expected = [int(deliver), int(p == 4 and not changed), int(deliver and not (p == 4 and changed))]
    if channels != expected:
        return 'FAIL', channels, expected
    if deliver:
        body = chat[0]
        assert all(s == body for s in speech + history)
        assert 'PRIVATE_SNIPPET' not in body and d['ownerOk']
        lines = ['• '+q+' — https://example.org/atlas-'+q for q in d['hits']]
        assert body.splitlines()[:len(lines)] == lines and body.count('https://') == len(lines)
        if p == 2:
            assert 'Bagian yang belum tersedia — kemiri' in body and 'tidak menemukan hasil' in body
            assert 'Tujuan selesai' not in body and 'Semua hasil' not in body
        else:
            assert body.count('Tujuan selesai') == 1 and body.index('Tujuan selesai') > body.index(lines[-1])
    return 'PASS', channels, expected

def read(path):
    if path.suffix == '.xml':
        return [json.loads(s.split('\t',1)[1]) for s in ET.parse(path).findtext('system-out','').splitlines()
                if s.startswith('PUB30\t')]
    return [json.loads(s) for s in path.read_text().splitlines() if s]

if __name__ == '__main__':
    data = sorted(read(Path(sys.argv[1])), key=lambda d:d['id'])
    if len(sys.argv)>2:
        Path(sys.argv[2]).write_text(''.join(json.dumps(d, ensure_ascii=False)+'\n' for d in data))
    for d in data:
        print(d['id'], *score(d))
    assert [d['id'] for d in data] in [[f'P{p}{x}' for p in group for x in 'AB']
                                        for group in (range(1,6), [6], range(1,7))]
