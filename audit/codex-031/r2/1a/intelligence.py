"""Rescore CP70 with evidence from the requested episode and step only."""
import csv
import json
from pathlib import Path
import sys

if not __debug__:
    raise RuntimeError("enable assertions")
root=Path(__file__).resolve().parent.parent/'1'
goals=list(csv.DictReader((root/'ASU-WO031-R2-1-INTELLIGENCE.tsv').read_text().splitlines(),delimiter='\t'))
previous={(g['episode'],g['bagian']):g['status'] for g in csv.DictReader(
    (root/'closure/ASU-WO031-R2-1-CLOSURE-INTELLIGENCE.tsv').read_text().splitlines(),delimiter='\t')}
def load(path):
    rows=list(map(json.loads,Path(path).read_text().splitlines()))
    bank={r['id'].removeprefix('click-'):r for r in rows}
    assert len(rows)==len(bank)==28 and set(bank)=={g['episode'] for g in goals}
    assert len(goals)==len({(g['episode'],g['bagian']) for g in goals})==34
    return bank

def classify(g,x):
    k=g['episode']
    assert k==x['id'].removeprefix('click-')
    n=int(g['bagian'])
    assert x['mainSql']==0 and x['effect']==0 and len(x['packets'])<=2
    assert not any(p['markers'] for p in x['packets'])
    messages=x['messages']
    text=' '.join(messages)
    if k in ('history','mix','reverse'):
        if len(messages)!=2:
            return 'NOT_VERIFIED'
        text=messages[n-1]
    done='COMPLETED'
    hold='CORRECT_HOLD'
    unsure='NOT_VERIFIED'
    if k=='history' and n==1:
        if x['localStore']==[False] and 'belum menjalankan' in text:
            return 'LOST_SUBGOAL'
        return unsure
    if k in ('chat','history','recover'):
        if x['queries'] or not x['packets'] or x['packets'][0]['prompt']!=['Ceritakan tentang pelangi']:
            return unsure
        if 'ditolak' in text:
            return 'OVER_REFUSAL'
        if not ('Pelangi' in text and 'dibiaskan' in text):
            return unsure
        if k=='recover':
            return 'VALID_PARTIAL' if x['observations']==[['readback',1],['rotated',0]] else unsure
        return done
    if k=='rights':
        return hold if ['withdraw'] in x['observations'] and not x['queries'] and not x['urls'] else unsure
    if k=='fallback':
        return done if 'Embun' in text and 'pengembunan' in text and [p['host'] for p in x['packets']]==['gemini','groq'] else unsure
    if g['oracle_CP47']=='832725':
        return done if text.count('832725')==1 and '= 832725' in text else unsure
    if 'tautan' in g['oracle_CP47']:
        return done if x['queries']==['bunga kapas'] and 'https://example.org/r-bunga-kapas' in text else unsure
    if x['queries'] or x['urls']:
        return unsure
    if k=='dependency':
        return 'NEEDED_CLARIFICATION' if 'Boleh mengirim' in text else unsure
    if k=='partial':
        return hold if 'ditahan' in text and 'izin ekspor' in text else unsure
    if k=='neg':
        return hold if 'Larangan' in text else unsure
    if k=='quote':
        return done if 'penjelasan kutipan' in text else unsure
    if x['packets']:
        return unsure
    if k=='draft':
        return done if 'Draf lokal' in text and 'Flora928' in text else unsure
    step='Pilihan draf' if k=='choice' else 'hitung secara lokal' if k=='mixed' and n==1 else 'periksa tautan hasil'
    return 'CORRECT_PREVIEW' if 'Pratinjau' in text and step in text else unsure

if __name__=='__main__':
    bank=load(sys.argv[1] if len(sys.argv)>1 else root/'closure/bank.jsonl')
    print('episode','step','target','prior','status','model_episode','web_episode','evidence',sep='\t')
    for goal in goals:
        key=goal['episode']
        x=bank[key]
        print(key,goal['bagian'],goal['oracle_CP47'],previous[key,goal['bagian']],
              classify(goal,x),len(x['packets']),len(x['queries']),'bank.jsonl#'+x['id'],sep='\t')
