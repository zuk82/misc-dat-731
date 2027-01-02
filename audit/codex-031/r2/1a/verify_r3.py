"""Additional causal invariants for the immutable Continuity30 fixture."""
import hashlib
import re
import sys
from collections import Counter
from pathlib import Path

here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parent / "1/closure"))
import r3 as old

if not __debug__:
    raise RuntimeError("enable assertions")
fixture = here.parents[3] / "app/src/test/kotlin/com/example/asu/chat/Continuity30Test.kt"
title, url, snippet = re.search(r'WebSearchHit\("([^"]+)","([^"]+)","([^"]+)"\)', fixture.read_text()).groups()

def raw_hash(hits):
    # Rebuild WebSearchClient.format from the fixture input, never the chat reply.
    def format_one(q):
        return f'Hasil pencarian "{q}":\n1. {title}\n   {snippet}\n   {url.replace("$q", q)}\n'
    return hashlib.sha256(', '.join(map(format_one, hits)).encode()).hexdigest()

def score(d):
    result = old.score(d)
    key = d['id']
    ref = old.fixtures[key]
    t = d['trace']
    def events(k):
        return [e for e in t if e['k']==k]
    def values(k):
        return [e['v'] for e in events(k)]
    def pos(k, i=0):
        return events(k)[i]['n']
    for name in d:
        assert type(d[name]) is type(ref[name])
    for e in t:
        assert e.keys()==t[0].keys()=={'n','us','k','v','main'}
        assert type(e['us']) is int and e['us']>=0 and type(e['main']) is bool
        assert type(e['n']) is int and type(e['v']) is str
    assert t[-1]['us']-t[0]['us'] < (d['ms']+1)*1000
    def source(trace):
        return [(e['k'], e['v']) for e in trace if e['k'] in {'event','model','web','success'}]
    # Root (D) retains success even when the competing receiver changes.
    assert source(t)==source(ref['trace'])
    assert values('web')==d['calls'] and len(events('model'))==d['model']
    assert max(e['n'] for e in t if e['k'] in {'web','event','model','success'}) < pos('attribution')
    if events('authorized'):
        assert pos('snapshot') < pos('authorized') < pos('priority') < pos('offerChat')
        assert pos('late',-1) < pos('authorized',1) < pos('history')
    assert values('reopened')==[str(len(events('history')))]
    assert d['writes']==len(events('write'))
    # Refresh concurrency can change counts. Account for all transaction outcomes.
    tx=Counter(v.split('/')[0] for v in values('tx'))
    assert set(tx)<=set('begin refresh end success'.split())
    assert tx['begin']+tx['refresh']==tx['end']==tx['success']+len(events('rolledBack'))
    assert all(re.fullmatch(r'(?:begin|refresh|end)/\d+|success',v) for v in values('tx'))
    assert d['journal']==ref['journal']
    seen=set()
    for row in d['journal']:
        identity, action, state, seal = row.split('/')
        assert action==('UPDATE' if identity in seen else 'INSERT')
        seen.add(identity)
    assert d['closed']==sum(j.endswith('/closed') for j in d['journal'])
    expected = []
    partial = len(d['hits']) < len(d['calls'])
    status = 'FAILED' if partial else 'SUCCEEDED'
    root = int(not d['model'])
    unique = len(d['calls'])
    assert d['maxRead']==root
    offers = [e for e in t if e['k'] in ('offerChat','offerSpeech')]
    assert d['rounds']==len(offers)+2
    digest=raw_hash(d['hits'])
    for i in range(1,d['rounds']+1):
        final = i==d['rounds']
        invalid = final and bool(events('committed'))
        size = 'null' if invalid else str(len(d['hits']))
        attr,global_count = values('attribution')[i-1].split('/globalRoot=')
        assert attr==f'{i}/unique={unique}/reads={unique}/root={root}'
        assert global_count.isdecimal() and int(global_count)>=root
        assert values('snapshot')[i-1]==f'{i}/{status}/partial={str(partial).lower()}/reads={root}/size={size}'
        expected.extend(['attribution','snapshot'])
        if not invalid:
            expected.append('raw')
        if not final or invalid:
            expected.append('drain')
        if 1<i<d['rounds']:
            expected.extend([offers[i-2]['k'],'returned'])
    assert all(v==digest for v in values('raw'))
    assert all(v=='0' for v in values('drain'))
    expected += ['late']*len(offers)+['history']*len(events('history'))+['reopened']
    kinds=set(expected)|{'raw','drain','attribution'}
    assert [e['k'] for e in t if e['k'] in kinds]==expected
    # Necessary bound on witnessed conflict-to-take. These relative event times
    # do not substitute for the injected elapsed-realtime sleep test.
    conflict = None
    for e in events('take'):
        if conflict is not None:
            assert e['us']-conflict < 1_500_000
        if e['v']=='empty' and conflict is None:
            conflict=e['us']
    return result

def verify(rows):
    assert sorted(d['id'] for d in rows)==sorted(old.fixtures)
    for d in rows:
        score(d)
    old.verify(rows)

if __name__=='__main__':
    rows=old.prior.read(Path(sys.argv[1]))
    if sorted(d.get('id','') for d in rows)!=sorted(old.fixtures):
        sys.exit('R3 missing or repeated case, count='+str(len(rows)))
    failed=False
    for d in sorted(rows,key=lambda x:x['id']):
        try:
            print(d['id'],*score(d))
        except Exception as error:
            failed=True
            tb=error.__traceback__
            while tb.tb_next:
                tb=tb.tb_next
            counts=Counter(e.get('k') for e in d.get('trace',[]) if isinstance(e,dict))
            print('R3 FAIL',d['id'],Path(tb.tb_frame.f_code.co_filename).name,tb.tb_lineno,
                  *(k+'='+str(counts[k]) for k in ('web','success','snapshot','offerChat','take','returned','late','history','reopened')),
                  file=sys.stderr)
    if failed:
        sys.exit(1)
    verify(rows)
