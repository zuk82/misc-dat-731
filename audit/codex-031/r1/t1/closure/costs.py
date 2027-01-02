"""Aggregate comparable work, excluding exactly the scheduled warmups."""
from pathlib import Path
import csv, gzip, json, collections
d=Path(__file__).resolve().parent.parent/'d14'
r=d.parents[1]
def read(f):
    return list(csv.DictReader(f.open(),delimiter='\t'))
fields='N entry fileOps mainFiles mainValid mainPrefs mainSql reads writes model adapter web modelBytes tts effect strict'.split()
print('series','source','work',*fields,sep='\t')
for label,p,n in [('context',r/'proof/cost86.tsv',720),('official',d/'official/cost.tsv',720),('held',d/'blocked/cost.tsv',120)]:
    rows=[x for x in read(p) if x['cache']!='warmup']
    for sha in dict.fromkeys(x['sha'] for x in rows):
        data=[x for x in rows if x['sha']==sha]
        assert len(data)*30==n and all(int(x['N'])==30 for x in data)
        assert len({(x['class'],x['lane'],x['cache']) for x in data})==len(data)
        for c in ['ALL']+sorted({x['class'] for x in data}):
            sel=[x for x in data if c=='ALL' or x['class']==c]
            print(label,sha,c,*(sum(int(x[k]) for x in sel) for k in fields),sep='\t')
for side in ('base','t1'):
    cases=[x for x in map(json.loads,gzip.open(d/'official'/(side+'.jsonl.gz')))
           if '-hold-' in x['id'] and not x['id'].startswith('warmup')]
    assert len(cases)==120
    for x in cases:
        def values(k):return [e[5:] for e in x['events'] if e[1]==k and e[2]=='send']
        text='Pratinjau hitung 64 tambah 6 dan cari di web batu'
        assert values('turn')==[[text]]
        model,=values('model')
        assert model[:2]==['gemini',text]
        assert values('web')==[[text.split(' ',1)[1]]]
        assert not values('adapter') and not values('effect')
        assert len(x['history'])==2 and all(h[2] for h in x['history'])
        update,=values('update')
        assert 'https://' in update[0] and values('tts')==[update]
        assert ['user',text,True] in x['history'] and ['ai',update[0],True] in x['history']
