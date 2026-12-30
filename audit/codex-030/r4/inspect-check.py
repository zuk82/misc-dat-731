from score import load,score
rows=load('inspected')
ids={'nested'+which+str(num) for which in ('Commit','Outer','Child') for num in (1,2)}
assert len(rows)==10 and {d['case'] for d in rows}==ids|{'cancelWaiter','endFailure','commitUnknown','thrown'}
for d in rows:
    assert score(d)
    k=d['case']
    if k in ('commitUnknown','thrown'):
        assert [e[2] for e in d['trace'] if e[1]=='postAi']==['one generic failure notice']
        print(k,'one separate error notice, result C/T/H',d['counts'])
    else:
        samples=[e[2] for e in d['trace'] if e[1]=='meter']
        assert samples[0]=='INSERT/1' and samples[-2:]==['physical/1','after/0']
        assert samples.count('UPDATE/1')==1+int(k in ids)
        assert all(s.endswith('/1') for s in samples[:-1])
        print(k,'one signal, same identity',','.join(samples))
