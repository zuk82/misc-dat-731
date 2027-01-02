"""Independent, fail-closed checks over CH30-R4 synthetic traces, including repeats."""
import csv, gzip, json, sys
from pathlib import Path
from collections import Counter
from copy import deepcopy

A=Path(__file__).resolve().parent
plan={r['case']:r for r in csv.DictReader((A/'PLAN.tsv').open(),delimiter='\t')}
assert __debug__ and len(plan)==60
normal={k for k in plan if not k.startswith('hold')}
core={k for k in normal if plan[k]['ID'] in ('R4-02','R4-03','R4-05','R4-06')}
gaps=core|{k for k in normal if k.startswith('nested')}|set(
    'speechGap noHistory fullRace partialRace longWriter endFailure cancelWaiter neutral overlap'.split())
def load(name):
    return [json.loads(line) for line in gzip.open(A/(name+'.jsonl.gz'))]
def channels(d):
    return ''.join(str(len(d[x])) for x in ('chat','voice','history'))
def required(k):
    # The specific R4-24 fault is injected after the framework has committed.
    return '101' if k=='commitUnknown' else ''.join(plan[k][x][0] for x in ['Chat','TTS','History'])
def score(d,baseline=False):
    k=d['case']
    p=plan[k]
    partial=p['claim']=='P' or k=='holdPartial'
    shared=k in ('removePrior','sourceRollback','sharedChange','sharedDelete')
    voiced=k in ('voice','commit1','commit2','rollback1','rollback2','speechGap','voiceStale','speechUnknown','holdVoice')
    unknown=k=='unknown'
    dual=k.endswith('2') or k=='overlap'
    full=int(not partial and not unknown)
    t=d['trace']
    ev=lambda key:[r for r in t if r[1]==key]
    vs=lambda key:[r[2] for r in ev(key)]
    def one(key):
        assert len(ev(key))==1,(k,key,len(ev(key)))
        return ev(key)[0][0]
    def before(*names):
        at=[one(n) for n in names]
        assert all(a<=b for a,b in zip(at,at[1:])), (k,names,at)
    def at(key,i=0):return ev(key)[i][0]
    assert d['fixture'] and 0<d['ms']<55000 and d['mainSql']==d['effects']==0
    assert all(a[0]<=b[0] for a,b in zip(t,t[1:]))
    terms=[] if unknown else ['kenari']+(['nilam'] if partial or shared else [])
    body=['• '+q+' — https://example.org/r4-'+q for q in (terms[:1] if partial else terms)]
    body+=['Bagian yang belum tersedia — nilam','Pencarian tidak menemukan hasil. Coba kueri alternatif.'] if partial else [
        '✅ Tujuan selesai dan bukti hasil terverifikasi: Semua hasil pencarian terverifikasi.']
    text='\n'.join(body)
    assert d['web']==vs('web')==terms and d['actions']==vs('action')==['webSearch']*len(terms)
    assert len(ev('model'))==d['model']==int(voiced)
    assert d['closed']==d['metric']==full and d['partial']==int(partial)
    assert sum(x.endswith('/closed') for x in d['journal'])==full
    assert sum(x.endswith('/partial') for x in d['journal'])==int(partial)
    assert sum(x.split('/')[1]=='1' for x in vs('cas'))==full+int(partial)
    if not unknown:
        assert max(r[0] for r in t if r[1] in ('action','web','model'))<=at('cas')
    assert len(ev('rights'))==2 and vs('rights')[0].startswith('true/true/')
    assert vs('rights')[0].endswith('/true/ACTIVE')==(k!='noHistory')
    before('return','beforeReopen','reopen','ownerOk')
    assert channels(d)==d['counts']==vs('beforeReopen')[0].replace(', ','')
    assert vs('ownerOk')==[len(d['history'])]
    assert all(x==text for x in d['chat']+d['voice']+d['history'])
    assert len(ev('offer'))==len(ev('active'))==len(ev('late')) and all('sender' not in v for v in vs('active'))
    assert len({r[3] for r in ev('offer')+ev('take')})<=1
    offers=[v.split('/')[1] for v in vs('offer')]
    assert offers==sorted(offers) and max(Counter(offers).values(),default=0)<=2
    assert [x for x in vs('take') if x!='-']==d['chat']+d['voice']
    assert len(ev('take'))+len(ev('untaken'))==len(offers)
    assert vs('render')==([] if k in ('negative','thrown','cancelled') else d['chat'])
    assert vs('speak')==([] if k=='speechUnknown' else d['voice'])
    entered=[v.split('/') for v in vs('enter')]
    assert Counter(e[1] for e in entered)==d['rounds']
    assert all(n<=2 for n in d['rounds'].values())
    for seq,ch,n in entered:
        reads=[r for r in ev('q') if r[2].endswith('/v'+seq)]
        if baseline and k=='longWriter' and ch=='chat' and n=='2':
            assert not reads and int(seq) not in vs('daoExit')
            continue
        assert reads and len({r[4] for r in reads})==1 and reads[0][4]>0
        ids=[r[2].split('/')[2] for r in reads if '/P/' in r[2]]
        assert len(set(ids))==len(ids)==(2 if shared else 1),(k,seq,ids)
        if shared: assert set(ids)=={'A','root'}
        if ch=='history': assert at('take')<at('enter',int(seq)-1)
    if d['history']:
        assert d['rounds']['history']==(2 if k=='historyConflict' else 1)
    if k in gaps:
        writes=[r for r in ev('w') if r[2].endswith('/P/B')]
        assert [x[2].split('/')[1] for x in writes]==['INSERT','UPDATE']+(['UPDATE'] if k.startswith('nested') else [])
        assert len({(r[3],r[4]) for r in writes})==1 and writes[0][4]>0
        ends=[r for r in ev('end') if r[2].endswith('/true')]
        assert len(ends)==1 and ends[0][3:5]==writes[0][3:5] and ends[0][5]==1
        finish=ends[0][0]
        assert writes[0][0]<one('gap')<=one('waiting')<=at('take',int(k=='speechGap'))<=one('released')<=writes[1][0]
        assert vs('take')[int(k=='speechGap')]=='-' and vs('observeIdle')==[True]
        assert writes[1][0]<=one('tentative')<finish and any('B' in v.split(', ') for v in vs('active'))
        assert vs('readA')==(['FAILED' if partial else 'SUCCEEDED']*(1+int(dual)))
        undone='rollback' in k.lower() or k.startswith(('nestedOuter','nestedChild'))
        assert vs('readB')==(['original' if undone else 'child+retired']*(1+int(dual)))
        assert vs('rights')[0]==vs('rights')[-1]
        if k.startswith('nested'):
            assert vs('childEnd')==[True] and one('tentative')<writes[2][0]<one('childEnd')<finish
        assert vs('waiting')==[not baseline]
        if baseline:
            assert one('notified')<finish
        else:
            assert one('notified')>=finish
            if k in ('longWriter','endFailure'):
                assert d['rounds']['chat']==1
            else:
                ch='voice' if k=='speechGap' else 'chat'
                final=[r for r in ev('enter') if r[2].endswith('/'+ch+'/2')]
                assert len(final)==1 and finish<=final[0][0]<at('take',int(k=='speechGap')+1)
                conflict=at('take',int(k=='speechGap'))
                assert at('take',int(k=='speechGap')+1)-conflict<1500000
        if k!='longWriter': assert finish-at('take',int(k=='speechGap'))<1500000
    if k in ('voice','quiet','partial'):assert '-' not in vs('take')
    if k=='priority':assert vs('priority')==[41] and one('priority')<at('take')
    if k in ('sourceRollback','removePrior','replace','replace2','voiceStale','sharedChange','sharedDelete','holdStale'):
        before('changed','reread')
        assert vs('changed')==['prior' if shared else 'A']
        assert vs('reread')==['restored' if k=='sourceRollback' else 'changed']
        if k=='sourceRollback': before('changed','abort','reread')
        if k!='holdStale':assert one('reread')<=at('take',int(k in ('voiceStale','sharedChange','sharedDelete')))
    if k in ('sharedChange','sharedDelete','twice','second','cancelSecond','expire','profile','session','regrant','export','stop','retained','lateRead','lateTake'):
        assert vs('priority')[0]==41 and vs('take')[0]=='-' and d['rounds']['chat']==2
        if k=='lateRead':
            assert at('take')<one('cancelSignal')<=one('nativeReturn')<=one('return')
        else: assert vs('interrupt')==[k] and at('take')<one('interrupt')
    if k in ('twice','second'):
        assert vs('priority')==[41,52] and at('snapshot',-1)<at('priority',1)<at('take',1)
    if k in ('profile','session','regrant','export','stop','historyOff'):
        assert vs('rights')[-1].startswith('false/')
    if k=='stop':assert vs('rights')[-1].endswith('STOPPED')
    if k=='expire':assert vs('remaining')[0]>0 and vs('expired')[0]>0
    if k=='cancelSecond':before('interrupt','cancelReturn')
    if k=='historyOff':before('take','revoked')
    if k=='historyConflict':
        assert vs('tentativeHistory')==vs('removed') and one('removed')<at('enter',-1)
    if k=='commitUnknown':
        assert vs('ambiguous')==['history'] and d['rounds']['history']==1
        # PostAi may separately record the error notice after the injected
        # exception. No second result validation, take or surviving result.
        inserts=[r for r in ev('w') if '/INSERT/H/' in r[2]]
        assert len([r for r in inserts if r[0]<one('ambiguous')])==1
        assert len({r[4] for r in inserts})==len(inserts) and len(d['history'])==1
    if k=='endFailure': assert vs('ambiguous')==['B'] and one('lost')<one('healthy')
    if k=='cancelWaiter':assert vs('cancelWaiter')==[not baseline] and (baseline or not ev('rivalReady'))
    if k in ('negative','speechUnknown'): assert vs('ack')[-1] is False
    if k in ('cancelled','thrown'): before('take','cancel' if k=='cancelled' else 'throw')
    if k in ('absent','hollow'): assert vs('untaken')==[k] and len(offers)==1
    if k=='retained': assert len(ev('foreign'))==2 and len(ev('old'))==1 and len(ev('late'))==2
    if k in ('fullRace','partialRace','unknown'):
        assert len(ev('initial'))==2 and len({x.split('/')[1] for x in vs('initial')})==1
        assert one('reopen')<one('resume')<at('finished',-1)
        if unknown:
            assert vs('resume')==['RESULT_UNKNOWN'] and not ev('cas') and not offers
        else:
            assert sorted(vs('beforeCas'))==sorted(vs('initial'))
            assert sorted(x.split('/')[1] for x in vs('cas'))==['0','1']
            winner=vs('owner')[0]
            assert all(x.startswith(winner+'/') for x in vs('offer'))
            assert vs('finished')[0]!=winner and at('finished')<one('owner')<one('gap')
    if k in ('lateRead','lateTake'):
        assert one('nativeReturn')-at('take')>=1500000 and one('return')>=one('nativeReturn')
    if k=='longWriter':
        assert 1490000<=one('return')-at('take')<4000000 and one('return')<=one('released')
    if k=='overlap':
        outside=[r for r in ev('q') if r[2].endswith('/outside')]
        assert len(outside)==1 and outside[0][2]=='2/P/root/outside'
        assert outside[0][0]<one('outsideExit')
    if k.startswith('hold'):
        assert not offers and not ev('render') and not ev('speak')
        assert vs('preserved')==['partial' if partial else 'closed']
        assert one('preserved')>one('reopen')
        assert not any(flag.endswith(('/cleanup','/retired')) for flag in d['journal'])
    return channels(d)==required(k)

def run(name,keys,baseline=False):
    ds=load(name)
    assert Counter(d['case'] for d in ds)==Counter(keys)
    failed=[]
    for d in ds:
        try:
            if not score(d,baseline):failed.append(d['case'])
        except Exception:
            print('Invalid',name,d['case'])
            raise
    print(name,len(ds),'channel mismatches',len(failed),','.join(sorted(failed)))
    assert set(failed)==(set(keys)&(gaps-{'longWriter','endFailure'}) if baseline else set())
    return ds

if __name__=='__main__':
    run('baseline',normal,True)
    run('baseRepeat',core,True)
    if '--baseline' in sys.argv:sys.exit()
    ds=run('candidate',normal)
    run('repeat',core)
    run('hold',set(plan)-normal)
    run('regression',normal)
    run('targeted',normal)
    for channel in ['chat','voice','history','actions','web','effects','closed','mainSql']:
        bad=deepcopy(next(r for r in ds if r['case']=='voice'))
        if channel in ('chat','voice'):bad[channel][0]+=' wrong'
        elif isinstance(bad[channel],list):bad[channel]*=2
        else:bad[channel]+=1
        try:score(bad)
        except AssertionError:print('negative rejected',channel)
        else:raise AssertionError(channel)
