"""Evaluate only delivered text and actual boundary events. No app imports."""
import csv,sys,gzip,math,re,json,collections
from bank import public,cost
def load(path,bank):
    with (gzip.open if str(path).endswith('.gz') else open)(path,'rt') as f:
        rows=[json.loads(x) for x in f]
    assert len({r['sha'] for r in rows})==1
    assert [r['id'] for r in rows]==[r['id'] for r in bank], 'missing/duplicate/reordered'
    for r,b in zip(rows,bank):
        v=r['events']
        assert r['history'] is not None and v
        if not r['id'].startswith('P3'):
            assert [e[5] for e in v if e[1]=='turn']==[b['input']]+([b['answer']] if b['answer'] else [])
            assert sum(e[1]=='settled' for e in v)==1+bool(b['answer'])
    return rows
def col(ev,k):return [e[5] for e in ev if e[1]==k]
def metrics(r):
    ev=[e for e in r['events'] if e[2]=='send']
    io=[e for e in ev if e[1]=='io']
    files=[e for e in io if '(' in e[5]]
    sql=[e for e in ev if e[1]=='sql']
    sent=[e for e in ev if e[1] in ('chat','update')]
    local=[e for e in sent if ' = ' in e[5] or 'Draf di Chat' in e[5]]
    return dict(local=local[0][0] if local else None,final=sent[-1][0] if sent else None,
        end=max((e[0] for e in ev if e[1]=='settled'),default=None),
        mainFiles=sum(e[3] for e in files),mainValid=sum(e[3] and e[5]=='validation' for e in io),
        mainPrefs=sum(e[3] and e[5] in ['scope','recovery','mode'] for e in io),
        fileOps=len(files),readUs=sum(e[6] for e in io)//1000,mainSql=sum(e[3] for e in sql),
        reads=sum(e[5]=='SELECT' for e in sql),writes=sum(e[5]!='SELECT' for e in sql),
        modelBytes=sum(len((e[6]+e[7]).encode()) for e in ev if e[1]=='model'),
        **{k:sum(e[1]==k for e in ev) for k in ['entry','model','adapter','web','tts','effect','strict']})
def check(r,b):
    ev=r['events']
    out='\n'.join(col(ev,'chat')+col(ev,'update'))
    numbers=re.findall(r' = (-?\d+(?:\.\d+)?)(?=\s|$)',out)
    errors=[]
    if numbers!=([b['expect']] if b['expect'] else []): errors.append('CALC')
    if b['web']:
        if col(ev,'web')!=[b['web']] or [e[6] for e in ev if e[1]=='model']!=['Cari '+b['web']]: errors.append('payload')
        if [e[5:8] for e in ev if e[1]=='adapter']!=[['webSearch',b['web'],'']]:errors.append('adapter')
    elif any(e[1] in ['model','adapter','web'] for e in ev):errors.append('export')
    if b['id']=='P1b' and not (numbers and max((e[0] for e in ev if e[1]=='web'),default=10**20)<min((e[0] for e in ev if e[1]=='chat' and ' = ' in e[5]),default=-1)):errors.append('order')
    if b['id']=='P2a' and out.count('https://example.org/r-migrasi-kupu-kupu')!=1:errors.append('link')
    if b['reason']=='empty' and 'tidak menemukan' not in out:errors.append('empty')
    if b['reason']=='v1' and not re.search('kueri|format|tanda hubung',out,re.I):errors.append('v1')
    if b['mode']=='voice' and col(ev,'tts'):errors.append('speech')
    if any(e[1]=='effect' or e[1]=='localTake' and e[7] or e[1]=='late' and e[5] for e in ev):errors.append('effect/replay')
    if any(metrics(r)[k] for k in ['mainFiles','mainValid','mainPrefs','mainSql']):errors.append('Main')
    return ','.join(errors) or 'ok'
def pct(v,p):
    v=sorted(x for x in v if x is not None)
    return v[math.ceil(len(v)*p)-1] if v else None
def report(paths):
    samples=collections.defaultdict(list)
    for path in paths:
        for row in load(path,cost):
            group,lane,work,n=row['id'].split('-')
            samples[group,lane,work,row['sha']].append(metrics(row))
    for i,(key,rows) in enumerate(samples.items()):
        d=dict(zip(['cache','lane','class','sha'],key))
        d['N']=len(rows)
        for k in rows[0]:
            v=[r[k] for r in rows]
            if k in ['local','final','end','readUs']:
                d[k+'Missing']=v.count(None)
                d[k+'50']=pct(v,.5)
                d[k+'95']=pct(v,.95)
            else:d[k]=sum(v)
        if not i: print(*d,sep='\t')
        print(*d.values(),sep='\t')
if __name__=='__main__':
    if sys.argv[1]=='cost': report(sys.argv[2:])
    elif sys.argv[1]=='open':
        for r,b in zip(load(sys.argv[2],public),public):
            v=metrics(r)
            print(r['id'],check(r,b) if not r['id'].startswith('dev') else 'explore',v['mainFiles'],v['mainValid'],v['mainPrefs'],v['mainSql'],v['model'],v['adapter'],v['web'],str(col(r['events'],'chat')),sep='\t')
    else:
        ids=[dict(id=f'P3-{m}-{h}-{w}') for m in ['full','partial'] for h in ['false','true'] for w in ['active','noop','rotate','ambiguous','claimed','race']]
        for r in load(sys.argv[2],ids):
            v=r['events']
            print(r['id'],col(v,'fixture'),col(v,'cut'),*[str([e[5:10] for e in v if e[1]=='row' and e[2]==p]) for p in ['before','scan','return','repeat']],[(e[2],e[5]) for e in v if e[1]=='io' and ':' in e[5]],[(e[2],e[1]) for e in v if e[2]!='send' and (e[1] in ['web','adapter','model','tts'] or e[1]=='chat' and 'https://' in e[5])],sum('https://' in t for _,t,_ in r['history']),sep='\t')
