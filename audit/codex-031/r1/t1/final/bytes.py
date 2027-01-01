"""Measure UTF-8 response bodies at the synthetic provider and HTTP boundary, never infer tokens."""
import sys,gzip,json
from pathlib import Path
assert __debug__
if sys.argv[1]=='prepare':
    p=Path(sys.argv[2])/'Transport.kt'
    s=p.read_text()
    def replace(a,b):
        global s
        assert s.count(a)==1
        s=s.replace(a,b)
    replace('if(mode=="primary") """<a','val html=if(mode=="primary") """<a')
    key='else """<html></html>"""'
    replace(key,key+'\n            event("response","html",html.toByteArray().size)\n            html')
    replace('emit("{")','event("response","partial",1)\n                    emit("{")')
    replace('emit(generateResponse(prompt,systemInstruction))','''val response=generateResponse(prompt,systemInstruction)
                event("response","model",response.toByteArray().size)
                emit(response)''')
    p.write_text(s)
else:
    rows=list(map(json.loads,gzip.open(sys.argv[2])))
    assert len(rows)==9
    print('case','providers','request','response','partial','http','url','html',sep='\t')
    for r in rows:
        v=r['events']
        def ev(k):return [e for e in v if e[1]==k]
        def size(k):return sum(e[6] for e in ev('response') if e[5]==k)
        assert sum(e[5]=='html' for e in ev('response'))==len(ev('http'))
        assert bool(size('model'))==(r['id'][4:] in ('primary','backup','endpoint','fallback','foreign'))
        assert size('partial')==int(r['id']=='net-broken')
        print(r['id'],len(ev('model')),sum(len((e[6]+e[7]).encode()) for e in ev('model')),
            size('model'),size('partial'),len(ev('http')),sum(len(e[5].encode()) for e in ev('http')),size('html'),sep='\t')
