"""Independent reconstructions from A015-A E05, normalized event slots, real rehash."""
import copy,csv,hashlib,io,json,sys,tempfile,zipfile
from pathlib import Path

here=Path(__file__).resolve().parent
closure=here.parent/'1/closure'
sys.path.insert(0,str(closure))
import r3 as old
if not __debug__: raise RuntimeError("enable assertions")
def change(d,m):
    t=d['trace']
    slots=[e['us'] for e in t]
    def ev(k,i=0):
        return [e for e in t if e['k']==k][i]
    def result(k):
        return next(e for e in t if e['k']==k and e['v'].startswith('•'))
    def move(e,before):
        t.remove(e)
        t.insert(t.index(before),e)
    def duplicate(e):
        t.insert(t.index(e),e.copy())
    if m=='original':pass
    elif m in ('alternate','split'):
        for k in ['offerChat','result'][:1 if m=='split' else 2]:
            e=ev(k)
            e['v']=('f0' if e['v'].startswith('f1') else 'f1')+e['v'][2:]
    elif m=='clockShift':slots=[x+17000 for x in slots]
    elif m=='beforeChat':move(result('chat'),ev('offerChat'))
    elif m=='beforeSpeech':move(result('speech'),ev('offerSpeech'))
    elif m=='noLate':t.remove(ev('late'))
    elif m=='offMain':result('chat')['main']=False
    elif m=='earlyOffer':move(ev('offerChat'),ev('gate'))
    elif m=='failedRoll':ev('rolledBack')['v']=ev('dirty')['v']
    elif m=='concealCommit':ev('observed')['v']=ev('gate')['v']
    elif m=='rejected':ev('take')['v']='accepted'
    elif m=='fakeACK':ev('returned')['v']='false'
    elif m=='extraTake':duplicate(ev('take'))
    elif m=='badTake':ev('take')['v']='empty'
    elif m=='wrongChannel':result('chat')['k']='speech'
    elif m=='replay':duplicate(result('chat'))
    elif m=='fakeHistory':result('history')['v']+='!'
    elif m=='extraSpeech':duplicate(result('speech'))
    elif m=='noACK':t.remove(ev('returned'))
    elif m=='movedResult':move(ev('result'),ev('take'))
    elif m=='passFlag':d['pass']=True
    elif m=='txFail':ev('offerChat')['v']='f0/tx=1'
    elif m=='wrongRecipient':ev('result')['v']='other/A'
    elif m=='offChannel':ev('offerSpeech')['v']='other/tx=0'
    elif m=='missingOwner':d['ownerOk']=False
    elif m=='journalSuffix':d['journal'].pop()
    elif m=='order':move(ev('success'),ev('web'))
    elif m=='fakeEvent':ev('event',-1)['v']='FAILED'
    elif m=='replayModel':duplicate(ev('model'))
    elif m=='fakeSettlement':ev('reopened')['v']='0'
    elif m=='journal':d['journal'].insert(1,'1/UPDATE/SUCCEEDED/closed')
    elif m=='missingRaw':t.remove(ev('raw',-1))
    elif m=='wrongSource':ev('attribution')['v']=''
    elif m=='oldData':ev('snapshot',1)['v']=ev('snapshot')['v']
    elif m=='lateRights':move(ev('authorized'),ev('returned'))
    elif m=='snapshotAfter':move(ev('snapshot',2),ev('returned',1))
    elif m=='crossSuccess':ev('success')['v']='initial'
    elif m=='widenTime':
        start=t.index(ev('offerChat',1))
        slots[start:]=[x+1600000 for x in slots[start:]]
        d['ms']+=1600
    elif m=='sameForgedRaw':
        for e in t:
            if e['k']=='raw':e['v']='f'*64
    elif m=='swapRounds':move(ev('raw',1),ev('attribution',1))
    elif m=='missingTransaction':t.remove(ev('tx'))
    elif m=='lateBeforeReturn':move(ev('late'),ev('returned'))
    elif m=='readMismatch':d['maxRead']+=1
    elif m=='negativeOrigin':slots[0]=-1
    elif m=='badDrain':ev('drain')['v']='2'
    elif m=='falseSource':ev('attribution')['v']=ev('attribution')['v'].replace('unique=1','unique=2')
    else:raise ValueError(m)
    for i,e in enumerate(t):
        e.update(n=i+1,us=slots[min(i,len(slots)-1)])
def run(checker):
    rows=old.prior.read(closure/'exact-r3.jsonl')
    with zipfile.ZipFile(here/'A015-A.zip') as z:
        cases=[r[:3] for r in list(csv.reader(io.StringIO(z.read('evidence/R3.tsv').decode()),delimiter='\t'))[1:]]
    cases.extend((k,m,'REJECT') for k,m in zip(['D1','A1','D0','D1','A1','B1','D0','D1'],
       'sameForgedRaw swapRounds missingTransaction lateBeforeReturn readMismatch negativeOrigin badDrain falseSource'.split()))
    print('case','variation','expected','CP69','candidate','rehash','index',sep='\t')
    for key,m,target in cases:
        clone=copy.deepcopy(rows)
        change(next(x for x in clone if x['id']==key),m)
        with tempfile.TemporaryDirectory() as w:
            path=Path(w)/'events.jsonl'
            path.write_text(''.join(json.dumps(x,sort_keys=True)+'\n' for x in clone))
            sha=lambda p:hashlib.sha256(p.read_bytes()).hexdigest()
            index=path.with_name('EVIDENCE_INDEX.tsv')
            index.write_text(path.name+'\t'+sha(path)+'\n')
            manifest=path.with_name('SHA256SUMS.txt')
            manifest.write_text(''.join(sha(p)+'  '+p.name+'\n' for p in [path,index]))
            def verdict(mod):
                try:mod.verify(old.prior.read(path))
                except (AssertionError,ValueError,KeyError,IndexError):return 'REJECT'
                return 'ACCEPT'
            actual=verdict(checker) if checker else '-'
            print(key,m,target,verdict(old),actual,sha(path),sha(manifest),sep='\t')
            if checker:assert actual==target,(key,m)
if __name__=='__main__':
    if '--baseline' in sys.argv:run(None)
    else:
        import verify_r3
        run(verify_r3)
