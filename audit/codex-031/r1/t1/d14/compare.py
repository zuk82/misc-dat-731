"""Report separate series. The official denominator excludes only the frozen warmups."""
import csv,collections,pathlib,sys
d=pathlib.Path(__file__).resolve().parent
k=d.parent/'kirim'
series={'first':k/'d14','previous':k/'993f517','profile':d/'profile','trial':d/'trial','official':d/'official'}
def rows(p):
    return list(csv.DictReader(p.open(),delimiter='\t'))
if sys.argv[1]=='cost':
    fields='N localMissing finalMissing mainFiles mainValid mainPrefs mainSql strict fileOps reads writes entry modelBytes model adapter web tts effect'.split()
    print('run','side','class','sha',*fields,sep='\t')
    for label,p in series.items():
        data=[r for r in rows(p/'cost.tsv') if r['cache']!='warmup']
        assert len(data)==48
        shas=list(dict.fromkeys(r['sha'] for r in data))
        assert len(shas)==2 and shas[0].startswith('993f517' if label=='trial' else '2831849')
        for side,sha in zip(('A','B'),shas):
            for kind in ('local','mix','hold','reply','project','failed','all'):
                part=[r for r in data if r['sha']==sha and (kind=='all' or r['class']==kind)]
                assert len(part)==(24 if kind=='all' else 4) and all(int(r['N'])==30 for r in part)
                print(label,side,kind,sha,*(sum(int(r[f]) for r in part) for f in fields),sep='\t')
else:
    print('run','metric','ok','NA','fail','diff','mainB','failed groups',sep='\t')
    for label,p in series.items():
        data=[r for r in rows(p/'pair.tsv') if not r['series'].startswith('warmup')]
        assert len(data)==24 and all(int(r['N'])==30 for r in data)
        for field in ('local','final'):
            c=collections.Counter(r[field] for r in data)
            bad=[r['series'] for r in data if r[field] not in ('NA','ok')]
            print(label,field,c['ok'],c['NA'],len(bad),*(sum(int(r[f]) for r in data) for f in ['diff','main']),','.join(bad) or '-',sep='\t')
