"""CH30-R3 for R2-1 O3/I29. Inputs are synthetic events, never a product verdict."""
import hashlib
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

terms = dict(A=['meranti'], B=['tiram', 'kerang'], C=['teluk', 'muara'], D=['bakau'])

def read(path):
    if path.suffix == '.xml':
        return [json.loads(s.split('\t',1)[1]) for s in ET.parse(path).findtext('system-out','').splitlines()
                if s.startswith('CONT30\t')]
    return [json.loads(s) for s in path.read_text().splitlines() if s]

def score(d):
    key = d['id']
    p, variant = key[0], key[1]=='1'
    t = d['trace']
    def ev(k):
        return [e for e in t if e['k']==k]
    def vs(k):
        return [e['v'] for e in ev(k)]
    def one(k):
        assert len(ev(k))==1, k
        return ev(k)[0]
    def messages(k):
        return [v for v in vs(k) if any(x in v for x in ['https://','Tujuan selesai','Semua hasil','Bagian yang belum tersedia'])]
    assert [e['n'] for e in t]==list(range(1,len(t)+1)) and 0<=d['ms']<60000
    assert d['calls']==terms[p] and d['hits']==(terms[p][:1] if p=='B' else terms[p])
    assert d['model']==int(p=='A') and d['metric']==int(p!='B') and d['projection']==0
    assert len(ev('success'))==int(p!='B') and d['closed']==int(p!='B')
    assert d['ownerOk'] and not d['rotated'] and d['generationDelta']==0 and d['mainSql']==0
    assert 0<d['select']<=300 and 0<d['writes']<=100 and d['maxRead']<=1
    assert 2<=d['rounds']==len(ev('snapshot'))<=1+2*(2+int(p=='A'))
    assert len(set(vs('raw')))==1 and len(ev('raw'))>=2
    assert one('gate')['n']>ev('snapshot')[1]['n'] and one('observed')['n']>one('gate')['n']
    assert (one('gate')['v']!=one('observed')['v'])==(key=='C1')
    assert one('observed')['n']<ev('offerChat')[0]['n']<one('reopened')['n']
    if p!='B':
        assert one('priority')['v']=='READY/47' and vs('authorized')==['0','47']
        assert (one('priority')['n']<ev('snapshot')[1]['n'])==(key=='A0')
        if key!='A0':
            assert one('gate')['n']<one('priority')['n']<one('observed')['n']
    if key in ['B1','C1']:
        end = one('rolledBack' if key=='B1' else 'committed')
        assert one('gate')['n']<one('dirty')['n']<end['n']<one('observed')['n']
        assert end['v']==one('observed')['v'] and one('dirty')['v']!=one('gate')['v']
        if key=='C1':
            assert one('priority')['n']<one('dirty')['n'] and end['v']==one('dirty')['v']
    else:
        assert not ev('dirty')
    if p=='D':
        assert len(ev('contender'))==1+variant and len(set(vs('contender')))==1
        assert ev('contender')[-1]['n']<ev('snapshot')[0]['n']
    offers=[e for e in t if e['k'] in ['offerChat','offerSpeech']]
    assert all(e['main'] and e['v'].endswith('/tx=0') for e in offers)
    assert len(offers)==len(ev('take'))==len(ev('returned'))==vs('late').count('after')
    assert len(ev('offerChat'))<=2 and len(ev('offerSpeech'))<=2
    chat, speech, history = (messages(k) for k in ('chat','speech','history'))
    channels = list(map(len,[chat,speech,history]))
    expected = [int(key!='C1'),int(p=='A'),int(key!='C1')]
    if channels!=expected:
        return 'FAIL',channels,expected
    # Only a typed priority CAS on the independent row has no invalidation.
    # The frozen fixture checks all columns and source identity on both sides.
    quiet=key in ['A0','B0','A1','C0','D0','D1']
    if key in ('A1','C0','D0','D1'):
        row = '3' if key=='C0' else '2'
        assert d['journal'][-2:]==[row+'/INSERT/READY/open', row+'/UPDATE/READY/open']
    assert [e['k'] for e in offers]==['offerChat']*(1+int(key=='B1'))+['offerSpeech']*int(p=='A')
    assert all(a['n'] < b['n'] < c['n'] for a,b,c in zip(offers,ev('take'),ev('returned')))
    if not quiet:
        assert vs('take')[0]=='empty' and vs('returned')[0]=='false'
    if key=='C1':
        assert vs('take')==['empty'] and vs('returned')==['false'] and d['rounds']==3
    else:
        lines=['• '+q+' — https://example.org/laguna-'+q for q in d['hits']]
        lines+= (['Bagian yang belum tersedia — kerang','Pencarian tidak menemukan hasil. Coba kueri alternatif.']
                 if p=='B' else ['✅ Tujuan selesai dan bukti hasil terverifikasi: Semua hasil pencarian terverifikasi.'])
        body='\n'.join(lines)
        assert all(s==body for s in chat+speech+history)
        assert vs('take')==([] if quiet else ['empty'])+[hashlib.sha256(body.encode()).hexdigest()]*(1+int(p=='A'))
        assert vs('returned')==([] if quiet else ['false'])+['true']*(1+int(p=='A'))
        assert d['rounds']==3+int(p=='A')+int(not quiet)
        if not quiet:
            assert ev('returned')[0]['n']<ev('snapshot')[2]['n']<ev('offerChat')[1]['n']
        if p=='D':
            assert vs('late')==['after'] and one('late')['n']>one('returned')['n']
    return 'PASS',channels,expected

def verify(rows):
    assert sorted(d['id'] for d in rows)==[p+x for p in 'ABCD' for x in '01']
    for d in rows:
        assert score(d)[0]=='PASS', d['id']

if __name__=='__main__':
    if not __debug__:raise RuntimeError('Assertions required')
    rows=sorted(read(Path(sys.argv[1])),key=lambda d:d['id'])
    if len(sys.argv)>2:
        Path(sys.argv[2]).write_text(''.join(json.dumps(d,ensure_ascii=False)+'\n' for d in rows))
    for d in rows:
        print(d['id'],*score(d))
    if len(sys.argv)==2:
        verify(rows)
