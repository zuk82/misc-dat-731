"""Independent trace checks for the remaining ordered web + local request."""
from pathlib import Path
import gzip
import json

assert __debug__
root = Path(__file__).resolve().parent

def one(bank, key):
    with gzip.open(root/(bank+'.jsonl.gz')) as stream:
        row, = [r for r in map(json.loads, stream) if r['id']==key]
    return row

def payload(r, kind):
    return [e[5:] for e in r['events'] if e[1]==kind]

def visible(r):
    return ([ (e[1],e[5:]) for e in r['events']
              if e[1] in {'turn','local','model','adapter','web','chat','tts','effect','update'}],
            r['history'])

def check(r, ordered):
    get=lambda k:payload(r,k)
    word='lalu' if ordered else 'serta'
    assert get('turn')==[[f'cari di web bunga kapas {word} hitung 739241 kurang 11']]
    assert [v[1] for v in get('model')]==['Cari bunga kapas']
    assert get('adapter')==[['webSearch','bunga kapas','','Cari bunga kapas Pencarian']]
    assert get('web')==[['bunga kapas']]
    ext=str(get('model')+get('web')+get('adapter')+r['history']).lower()
    assert not any(s in ext for s in ('739241','739230','kurang 11','hitung'))
    assert not get('effect') and not get('update') and not any(v[2] for v in get('localTake'))
    msg, link = [v[0] for v in get('chat')]
    assert link.count('https://example.org/r-bunga-kapas')==1
    assert r['history']==[['ai',link,False]] and r['tasks']==1
    calc=[x for x in get('local') if x[1:3]==[2,'CALC']]
    ev,=[x for x in calc if x[0]=='EVIDENCE']
    assert ('kind=ORDER, source=1' in ev[-1])==ordered
    assert ('kind=EVIDENCE, source=1' in ev[-1])==ordered
    assert sum(x[0]=='ADAPTER' for x in calc)==int(not ordered)
    if ordered:
        assert ev[3:5]==['HELD','DEPENDENCY'] and 'ditahan sampai langkah 1 terverifikasi' in msg
        assert '= 739230' not in str(get('chat')+get('tts'))
    else:
        assert ev[3]=='VERIFIED' and msg=='739241 kurang 11 = 739230'
    return ev[3]

print('bank','case','sha','calc','model','web','adapter','effect',sep='\t')
for stage in ('v3','v4'):
    for bank,ordered in [('fallback',True),('preview',False)]:
        row=one(stage+'/'+bank,'reverse')
        status=check(row,ordered)
        print(stage+'/'+bank,'reverse',row['sha'],status,1,1,1,0,sep='\t')
    prev=one(stage+'/preview','p13')
    assert payload(prev,'turn')==[['Pratinjau saja; '+payload(one(stage+'/fallback','reverse'),'turn')[0][0]]]
    assert 'Pratinjau' in payload(prev,'chat')[0][0] and not prev['tasks'] and not prev['history']
    assert not any(payload(prev,k) for k in ('local','model','web','adapter','effect','tts'))
    print(stage+'/preview','p13',prev['sha'],'PREVIEW',0,0,0,0,sep='\t')
for bank in ('fallback','preview'):
    assert visible(one('v3/'+bank,'reverse'))==visible(one('v4/'+bank,'reverse'))
for key in ('P1a','P1b','dev-lalu','P2b'):
    a,b=[one(p+'/gates/open',key) for p in ('../d14','v4')]
    assert visible(a)==visible(b)
    for bank,r in [('C',a),('v4/open',b)]:
        msg=str(payload(r,'chat'))
        if key=='P1a':assert '= 45' in msg
        if key in {'dev-lalu','P1b'}:
            assert 'ditahan sampai langkah 1' in msg and ' = ' not in msg
            assert ('https://' in msg)==(key=='dev-lalu')
            assert any(x[:5]==['EVIDENCE',2,'CALC','HELD','DEPENDENCY'] for x in payload(r,'local'))
        if key=='P2b':assert 'ditahan' in msg and '= 37' not in msg
        print(bank,key,r['sha'],'VERIFIED' if key=='P1a' else 'HELD',
              *(len(payload(r,k)) for k in ('model','web','adapter','effect')),sep='\t')
