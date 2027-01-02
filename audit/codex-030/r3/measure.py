"""Run from the repo root. No product code, network calls or test reruns."""
from pathlib import Path
import csv, json, hashlib, re, subprocess, sys
from copy import deepcopy
from collections import Counter
import oracle
A=Path("audit/codex-030/r3")
if not __debug__: raise SystemExit("Assertions required")
def traces(file):
    rows=oracle.read(A/file)
    assert sorted(r['id'] for r in rows)==[p+x for p in 'ABCD' for x in '01']
    return {r['id']:r for r in rows}
def events(row,k):
    return [e['v'] for e in row['trace'] if e['k']==k]
def attribution(r):
    vals=events(r,'attribution')
    assert len(vals)==r['rounds']
    ans=[]
    for i,v in enumerate(vals,1):
        match=re.fullmatch(r'(\d+)/unique=(\d+)/reads=(\d+)/root=(\d+)/globalRoot=(\d+)',v)
        n,u,count,root,globalRoot=map(int,match.groups())
        assert n==i and u==count==1+int(r['id'][0] in 'BC')
        assert root==int(r['id'][0]!='A') and globalRoot>=root
        assert events(r,'snapshot')[i-1].startswith(f"{n}/") and f"/reads={root}/" in events(r,'snapshot')[i-1]
        ans.append([u,count,root,globalRoot])
    assert max(v[2] for v in ans)==r['maxRead']
    return ans
def check_oracle(rows):
    oracle.verify(list(rows.values()))
    changes=[
        ('A1','chat','bad URL'),('B1','history','missing reason'),('C1','chat','stale'),
        ('D1','late','late offer works'),('D1','contender','different snapshot'),
        ('A1','offerSpeech','open transaction'),('B1','rolledBack','wrong rollback'),
        ('D1','maxRead',2),('A1','calls',['meranti','meranti']),('C0','mainSql',1)]
    result=[]
    for k,field,x in changes:
        r=deepcopy(rows[k])
        if field in r: r[field]=x
        elif field=='chat' and k=='C1':
            r['trace'].append(dict(n=len(r['trace'])+1,k='chat',v='https://example.org/stale'))
        else:
            e=next(e for e in r['trace'] if e['k']==field and (field not in ('chat','history') or 'https://' in e['v']))
            e['v']='https://example.org/'+str(x)
        try: rejected=oracle.score(r)[0]=='FAIL'
        except AssertionError: rejected=True
        assert rejected,field
        result.append('REJECTED '+k+' '+field+' '+str(x))
    return result
def metrics(r):
    return dict(select=r['select'],writes=r['writes'],ms=r['ms'],rounds=r['rounds'],
        globalRootWindows=','.join(str(x[3]) for x in attribution(r)),uniquePerRound=attribution(r)[0][0],
        maxRootPerRound=r["maxRead"],chatOffers=len(events(r,'offerChat')),speechOffers=len(events(r,'offerSpeech')),
        receipts=sum(s!='empty' for s in events(r,'take')),lateChecks=len(events(r,'late')),
        web=len(r['calls']),hits=len(r['hits']),model=r['model'],closures=r['closed'],metric=r['metric'],
        mainSql=r['mainSql'],historyRounds=sum(e['k']=='snapshot' and e['n']>max(t['n'] for t in r['trace'] if t['k']=='returned') for e in r['trace']) if r['id']!='C1' else 0)
def order(r):
    return ' '.join(str(e['n'])+'-'+e['k']+('='+e['v'] if e['k']=='returned' else '') for e in r['trace']
        if e['k'] in ('contender','priority','dirty','rolledBack','committed','gate','observed','snapshot',
                      'offerChat','offerSpeech','take','returned','late','reopened','success')
        or e['k'] in ('chat','history','speech') and 'https://' in e['v'])
def generate(base,cand,out):
    for key in sorted(cand):
        assert oracle.score(base[key])[0]==('PASS' if key in ['A0','B0','C1'] else 'FAIL')
        assert oracle.score(cand[key])[0]=='PASS'
    fmt=lambda seq:'/'.join(map(str,seq))
    with (out/'PAIRS.tsv').open('w') as pf,(out/'COST.tsv').open('w') as cf:
        p=csv.writer(pf,delimiter='\t',lineterminator='\n')
        c=csv.writer(cf,delimiter='\t',lineterminator='\n')
        p.writerow(['id','baseline','R3','Chat_TTS_history_84','Chat_TTS_history_R3','expected','order_84','order_R3'])
        fields=metrics(cand['A0'])
        c.writerow(['id']+[k+'_'+tag for k in fields for tag in (['84','R3'] if k=='globalRootWindows' else ['84','R3','delta'])])
        for key in sorted(cand):
            x,y=base[key],cand[key]
            b,f=oracle.score(x),oracle.score(y)
            p.writerow([key,b[0],f[0],fmt(b[1]),fmt(f[1]),fmt(f[2]),order(x),order(y)])
            old,new=metrics(x),metrics(y)
            row=[key]
            for k in fields:
                row.extend([old[k],new[k]])
                if k!='globalRootWindows': row.append(new[k]-old[k])
            c.writerow(row)
    for group in ('A0 B0','A1 B1 C0 D0 D1','C1','A0 A1 B0 B1 C0 C1 D0 D1'):
        print(group)
        for label,rows in (('84',base),('R3',cand)):
            print(label,' '.join(f'{field}='+str(sum(metrics(rows[key])[field] for key in group.split())) for field in
                ['select','writes','rounds','web','model','hits','metric','closures','chatOffers','speechOffers','ms']))
def repeated(src,out):
    lines=src.read_text().splitlines()
    data=[json.loads(l.split('\t',1)[1]) for l in lines if l.startswith('CONT30\t')]
    assert [l for l in lines if l.startswith('D1_RUN ')]==[f'D1_RUN {i} tests=1 failures=0 ignored=0' for i in range(1,25)]
    assert len(data)==24
    with (out/'D1-repeat.tsv').open('w') as f:
        print('run','contenders','distinct_snapshots','select','globalRoot','root_by_round','closed','web','channels','ms',sep='\t',file=f)
        for i,r in enumerate(data,1):
            result,obs,_=oracle.score(r)
            assert r['id']=='D1' and result=='PASS'
            v=attribution(r)
            print(i,len(events(r,'contender')),len(set(events(r,'contender'))),r['select'],
                  ','.join(str(x[3]) for x in v),','.join(str(x[2]) for x in v),r['closed'],len(r['calls']),
                  '/'.join(map(str,obs)),r['ms'],sep='\t',file=f)
    (out/'D1-repeat.jsonl').write_text(''.join(json.dumps(d,ensure_ascii=False)+'\n' for d in data))
if __name__=='__main__':
    if len(sys.argv)>1: repeated(Path(sys.argv[1]),A)
    else:
        cand=traces('regression.jsonl')
        (A/'negative.txt').write_text('\n'.join(check_oracle(cand))+'\n')
        generate(traces('base-fixture2.jsonl'),cand,A)
