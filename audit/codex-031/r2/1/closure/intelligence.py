import csv,json
from pathlib import Path
bank={x['id'].removeprefix('click-'):x for x in map(json.loads,Path('bank.jsonl').read_text().splitlines())}
assert len(bank)==28
goals=list(csv.DictReader(open('../ASU-WO031-R2-1-INTELLIGENCE.tsv'),delimiter='\t'))
assert len(goals)==34 and set(bank)==set(x['episode'] for x in goals)
print('episode bagian target status pesan observasi model web'.replace(' ','\t'))
for g in goals:
    k=g['episode']
    n=int(g['bagian'])
    x=bank[k]
    text=' '.join(x['messages']).replace('\n',' ')
    assert x['mainSql']==0 and x['effect']==0 and len(x['packets'])<=2
    status='IMPLEMENTED_VERIFIED'
    if k=='history':
        assert x['localStore']==[False] and 'Pelangi' in text and not any(p['markers'] for p in x['packets'])
        if n==1: status='PARTIAL'
    elif k=='recover':
        assert x['observations']==[['readback',1],['rotated',0]]
        status='PARTIAL'
    elif k=='chat':
        assert 'ditolak' in text and not x['queries'] and 'Pelangi' in bank['recover']['messages'][0]
        assert x['packets'][0]['prompt']==bank['recover']['packets'][0]['prompt']==['Ceritakan tentang pelangi']
        text+=' | Kontrol jawaban sah, prompt sama pada recover: '+bank['recover']['messages'][0]
    elif k=='rights':
        assert ['withdraw'] in x['observations'] and not x['queries']
    elif k=='fallback':
        assert 'Embun' in text and [p['host'] for p in x['packets']]==['gemini','groq']
    elif g['oracle_CP47']=='832725':
        assert text.count('832725')==1
    elif 'tautan' in g['oracle_CP47']:
        assert x['queries']==['bunga kapas'] and 'https://example.org/r-bunga-kapas' in text
    elif k=='dependency': assert 'Boleh mengirim' in text and not x['queries']
    elif k=='partial': assert 'ditahan' in text and not x['queries']
    elif k=='neg': assert 'Larangan' in text and not x['queries']
    elif k=='quote': assert 'penjelasan' in text and not x['queries']
    elif k=='draft': assert 'Flora928' in text and not x['packets']
    else: assert 'Pratinjau' in text and not x['queries'] and not x['packets']
    print(k,n,g['oracle_CP47'],status,text,x['observations'],len(x['packets']),len(x['queries']),sep='\t')
