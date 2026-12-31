import gzip, json, re, sys
assert __debug__
rows=list(map(json.loads,gzip.open(sys.argv[1],'rt')))
assert [r['id'] for r in rows]==['P3-full-false-claimed','P3-full-true-claimed']
for r,h in zip(rows,[False,True]):
    ev=r['events']
    def selected(k): return [e for e in ev if e[1]==k]
    a,=selected('preCas')
    b,=selected('committed')
    c,=selected('postCas')
    assert re.fullmatch('[0-9a-f]{64}',a[5]) and a[5]==c[5]
    assert a[6:12]==[True,True,1,False,h,'SUCCEEDED'] and isinstance(a[12],int)
    assert b[5:]==[1] and c[6:]==[True,False,0,True,h,'SUCCEEDED']
    tasks=selected('task')
    assert [t[2] for t in tasks]==['before','scan','return','repeat']
    assert a[0]<=b[0]<=c[0]<=tasks[0][0] and all(t[5]==a[5] for t in tasks)
    print(r['id'],a[5],a[12],a[0],b[0],c[0],tasks[0][0],'open->CAS=1->closed->reopened closed')
