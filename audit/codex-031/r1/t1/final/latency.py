"""Preserve timing failures, separate mismatched semantic workloads from the equivalent control."""
from pathlib import Path
import csv,sys,json,gzip,collections
assert __debug__
home=Path(__file__).resolve().parent
sys.path.insert(0,str(home.parents[1]))
import pair,score
def table(path):
    return list(csv.DictReader(path.open(),delimiter='\t'))
def verify_series(f):
    d=f/'official'
    first=score.load(d/'base.jsonl.gz',score.cost)
    second=score.load(d/'t1.jsonl.gz',score.cost)
    for side,seq in zip(['base','t1'],[first,second]):
        src=(d/(side+'.source')).read_text().splitlines()
        assert len(src)==5 and {r['sha'] for r in seq}=={src[0]}
        assert src[-1]==(home.parent/'d14/official/t1.source').read_text().splitlines()[-1]
    for a,b in zip(first,second):
        hold='-hold-' in a['id']
        assert (pair.shape(a)!=pair.shape(b))==hold,a['id']
        assert (a['history']!=b['history'])==hold
    for label,name in [('official','hold'),('equivalent','blocked')]:
        rows=table(f/label/'pair.tsv')
        for warm in (False,True):
            selected=[r for r in rows if r['series'].startswith('warmup')==warm]
            assert len(selected)==((12 if warm else 24) if label=='official' else (2 if warm else 4))
            assert all(int(r['N'])==(3 if warm else 30) and int(r['main'])==0 for r in selected)
            for metric in ('local','final'):
                stat=collections.Counter()
                for r in selected:
                    unequal=label=='official' and r['series'].endswith('-hold')
                    assert int(r['diff'])==(int(r['N']) if unequal else 0)
                    a,b=[None if r[metric+side+'_us']=='None' else int(r[metric+side+'_us']) for side in ('A','B')]
                    expected='unequal' if unequal else pair.threshold(a,b)
                    assert r[metric]==expected
                    stat[expected]+=1
                    if expected=='FAIL':print('FAIL',f.name,r['series'],metric,a,b,a+max(10000,a*.2))
                print(f.name,label,'warmup' if warm else 'measured',metric,dict(stat))
    for side in ('A','B'):
        rows=list(map(json.loads,gzip.open(f/'equivalent'/(side+'.jsonl.gz'))))
        expected=[r for r in score.cost if '-hold-' in r['id']]
        assert len(rows)==len(expected)==126
        for row,item in zip(rows,expected):
            assert row['id']==item['id'].replace('-hold-','-blocked-')
            assert score.col(row['events'],'turn')==['Pratinjau saja. Hitung 64 tambah 6 dan cari di web batu']
            assert not row['history'] and not any(e[1] in ('effect','web','model','adapter') for e in row['events'])
            assert score.col(row['events'],'chat')==['Pratinjau saja. Bagian 1 ditahan. Bagian 2 ditahan.']
for series in [home,home/'v2',home/'v3',home/'v4']:verify_series(series)
