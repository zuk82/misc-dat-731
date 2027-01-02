"""Continuity30Test synchronous delivery contract. Preserve CP59 checks."""
import sys
from pathlib import Path
from collections import Counter
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import r3_candidate as prior

if not __debug__:
    raise RuntimeError('Assertions required')
fixtures={d['id']:d for d in prior.read(Path(prior.__file__).with_name('r3.jsonl'))}

def score(d):
    outcome=prior.score(d)
    assert outcome[0]=='PASS'
    key=d['id']
    ref=fixtures[key]
    t=d['trace']
    assert d.keys()==ref.keys()
    assert all(a['us']<=b['us'] for a,b in zip(t,t[1:]))
    def selected(events,kinds):
        return [e for e in events if e['k'] in kinds]
    def effects(events):
        return Counter((e['k'],e['v']) for e in selected(events,{'chat','speech','history','web','result','late','offerChat','offerSpeech'}))
    # Continuity30Test launches f0 and f1 concurrently in D1 only.
    # One winner may bind both events. A split recipient must never pass.
    expected_effects=effects(ref['trace'])
    if key=='D1':
        winner,=selected(t,{'offerChat'})
        who=winner['v'].split('/')[0]
        assert who in ('f0','f1')
        for kind,suffix in [('offerChat','/tx=0'),('result','/A')]:
            del expected_effects[kind,'f1'+suffix]
            expected_effects[kind,who+suffix]=1
    actual=effects(t)
    # Only expose counts, channel and indices in the fixed public fixture.
    # Unrecognised payloads must never be copied into public build logs.
    def diagnostic(delta):
        known=list(effects(ref['trace']))
        return [(kind if kind in sync_names else '?',
                 known.index(pair) if pair in known else 'unknown',count)
                for pair,count in delta.items() for kind in [pair[0]]]
    sync_names={'chat','speech','history','web','result','late','offerChat','offerSpeech'}
    assert actual==expected_effects, (key,'missing',diagnostic(expected_effects-actual),
                                     'extra',diagnostic(actual-expected_effects))
    assert {e['k'] for e in t}=={e['k'] for e in ref['trace']}
    sync={'offerChat','offerSpeech','result','take','returned','late'}
    stream=[e for e in t if e['k'] in sync or
            (e['k'] in {'chat','speech','history'} and e['v'].startswith('•'))]
    expected=[]
    if key in ('B1','C1'):
        expected+=['offerChat','take','returned']
    if key!='C1':
        expected+=['offerChat','take','result','chat','returned']
    if key.startswith('A'):
        expected+=['offerSpeech','take','speech','returned']
    expected+=['late']*expected.count('take')
    if key!='C1':
        expected.append('history')
    assert [e['k'] for e in stream]==expected
    assert all(e['main'] for e in stream if e['k']!='history')
    assert max(e['n'] for e in selected(t,{'web'}))<stream[0]['n']
    assert stream[-1]['n']<selected(t,{'reopened'})[0]['n']
    return outcome

def verify(rows):
    prior.verify(rows)
    for d in rows:
        score(d)

if __name__=='__main__':
    rows=prior.read(Path(sys.argv[1]))
    verify(rows)
    for d in sorted(rows,key=lambda x:x['id']):
        print(d['id'],*score(d))
