import gzip,collections,json,pathlib,subprocess
assert __debug__
d=pathlib.Path(__file__).resolve().parent
rows=gzip.open(d/'methods.tsv.gz','rt').read().splitlines()
assert len(set(rows))==len(rows)==3172
counts=collections.Counter(tuple(r.split('\t')[:2]) for r in rows)
expected={(m,x['name']):x['tests'] for m,a in json.loads((d/'suites.json').read_text()).items() for x in a}
assert counts==expected,(counts-collections.Counter(expected))
print('3172 metode historis unik, 324 suite cocok')
