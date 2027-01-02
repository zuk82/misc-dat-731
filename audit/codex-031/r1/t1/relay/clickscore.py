import sys,json,gzip
p=sys.argv[1]
rows=[json.loads(x) for x in (gzip.open if p.endswith('.gz') else open)(p,'rt')]
goal=dict(local=' = 53',ordinary='',draft='tidak tersedia',empty='Belum ada draf')
assert [r['id'] for r in rows]==['click-'+l+'-'+k for l in ['activity','fragment'] for k in goal]
print('id','files','prefs','sql','strict','shown','result',sep='\t')
bad=[]
for r in rows:
    v=[e for e in r['events'] if e[2]=='click']
    io=[e[5] for e in v if e[3] and e[1]=='io']
    counts=[sum('(' in x for x in io),sum(x in ('scope','recovery','mode') for x in io),sum(e[1]=='sql' and e[3] for e in v),sum(e[1]=='strict' for e in v)]
    [(items,shown,cancel)]=[e[5:] for e in v if e[1]=='list']
    [msg]=[e[5] for e in v if e[1]=='click']
    case=r['id'].split('-')[-1]
    target=goal[case]
    ok=not any(counts) and not cancel and all(sum(target in x and x!=msg for x in xs)==1 for xs in [items,shown])
    if case in ('draft','empty'):ok &= not r['history'] and msg not in items
    if not ok:bad.append(r['id'])
    print(r['id'],*counts,shown,'ok' if ok else 'FAIL',sep='\t')
assert not bad,bad
