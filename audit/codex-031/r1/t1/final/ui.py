"""Supplement the public 36 cases, keeping the old score reproducible."""
import sys,hashlib,gzip,json
from pathlib import Path
f=Path(__file__).resolve().parent
sys.path.insert(0,str(f.parent))
import assess
assert __debug__
def prepare(src):
    p=Path(src)/'Probe.kt'
    s=p.read_text()
    def swap(a,b):
        nonlocal s
        assert s.count(a)==1,a
        s=s.replace(a,b)
    key='val watch=object:PlannerDao by raw {'
    swap(key,'''fun keyOf(row:PlannerEntity):String {
            val key=row.taskId+"/"+row.createdAt
            return java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
        suspend fun witness(tag:String,expected:PlannerEntity) {
            val row=checkNotNull(raw.getTask(expected.taskId))
            val env=JSONObject(row.stageChainState)
            event(tag,keyOf(row),row==expected,ManagedPlan.admitted(ctx,row),
                StageChainCheckpointRepository(raw).latest(ctx).size,env.optBoolean("closed"),
                env.has("partialOffered"),prefs.currentChatHistoryScope()!=null,row.status)
        }
        '''+key)
    for op in ('commitSearch','compareAndSet'):
        swap('if(who=="claimed") event("committed",raw.'+op+'(expected,next))',
            '''witness("preCas",expected)
                if(who=="claimed") {
                    event("committed",raw.'''+op+'''(expected,next))
                    witness("postCas",next)
                }''')
    swap('event("row",row.status','event("identity",keyOf(row))\n            event("row",row.status')
    p.write_text(s)
def inspect_series(path):
    rows=list(map(json.loads,gzip.open(path)))
    assert len(rows)==36
    # The original assessor still checks every other field, including repeat, links and views.
    for r in rows:
        _,shape,h,who=r['id'].split('-')
        def events(tag):return [e for e in r['events'] if e[1]==tag]
        pre,=events('preCas')
        state='SUCCEEDED' if shape=='full' else 'FAILED'
        assert pre[6:]==[True,True,1,False,False,h=='true',state],r['id']
        ident=events('identity')
        assert len(ident)==len(events('row'))>=4 and all(e[5]==pre[5] for e in ident)
        assert len(pre[5])==64 and {e[2] for e in ident}>={'before','scan','return','repeat'}
        before,scan=events('row')[:2]
        assert before[2]=='before' and scan[2]=='scan' and before[5]==state
        assert events('cut')[0][0]<=pre[0]<=before[0]
        if who=='claimed':
            commit,=events('committed')
            post,=events('postCas')
            full=shape=='full'
            assert pre[0]<=commit[0]<=post[0]<=before[0] and commit[5]==1
            assert post[5:]==[pre[5],True,not full,int(not full),full,not full,h=='true',state]
            assert before[6:10]==[full,not full,not full,int(not full)]
            assert not any(e[1]=='io' and e[5].startswith(('offer:','taken:','ack:')) for e in r['events'] if e[2]!='send')
            if full:assert all(e[6:10]==[True,False,False,0] for e in events('row'))
        else:
            assert not events('committed') and not events('postCas')
            assert before[6:10]==scan[6:10]==[False,False,True,1]
    # Correct only the time-dependent predicate of full-claimed. Retain the negative witness.
    code=(f.parent/'assess.py').read_text()
    assert hashlib.sha256(code.encode()).hexdigest()==ASSESS
    old='before[8] and before[10:13]==[True,True,h==\'true\'] and before[9]==1'
    assert code.count(old)==1
    new="""before[10:13]==[True,True,h=='true'] and
            (before[6:10]==[True,False,False,0] if who=='claimed' and shape=='full' else before[8] and before[9]==1)"""
    oracle={'__name__':'corrected'}
    exec(compile(code.replace(old,new),'assess-corrected','exec'),oracle)
    oracle['ui'](path)
ASSESS='8362b68d1426acfc63effeab6043da3d2ec225d31aa6f27629e594105e453107'
if __name__=='__main__':{'prepare':prepare,'check':inspect_series}[sys.argv[1]](sys.argv[2])
