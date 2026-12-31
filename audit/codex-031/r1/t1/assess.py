"""T1 witnesses, synthetic inputs only. Count missing events and enforce exact identities."""
import gzip,itertools,json,sys
from pathlib import Path
if not __debug__: raise SystemExit("assertions required")
def load(path,ids):
    with (gzip.open if str(path).endswith('.gz') else open)(path,'rt') as f:
        rows=[json.loads(line) for line in f]
    assert [r['id'] for r in rows]==ids, 'wrong or incomplete series'
    assert len({r['sha'] for r in rows})==1
    return rows

def ui(path):
    controls=['activity','fragment','connections','profile','session','unavailable','claimed','ack','tamper']
    ids=['P3-'+'-'.join(t) for t in itertools.product(('full','partial'),('false','true'),controls)]
    print('ID','claimAtCut','claimNoop','takeNoop','takeReturn','ACK','linkCallbacks','views(list/shown)','replay','historyLinks','newWork','result',sep='\t')
    bad=[]
    for r in load(path,ids):
        name=r['id']
        _,shape,h,who=name.split('-')
        ev=r['events']
        want=int(who in {'activity','fragment','connections','unavailable','ack'})
        def events(k,p=None):return [e for e in ev if e[1]==k and (p is None or e[2]==p)]
        def n(tag,phases):return sum(e[1]=='io' and e[5]==tag+':false' and e[2] in phases for e in ev)
        cut=[e[5] for e in events('cut')]
        before,scan=[events('row',p)[0] for p in ['before','scan']]
        def claim(e):return int(bool(e[6] or e[7]))
        noop=n('taken',['scan'])
        take=n('taken',['return','available'])
        ack=n('ack',['return','available'])
        replay=n('taken',['repeat'])
        history=sum('https://' in row[1] for row in r['history'])
        work=sum(e[2]!='send' and e[1] in {'model','adapter','web','effect','tts'} for e in ev)
        views=events('view')
        callbacks=[e[5] for e in events('chat') if e[2]!='send' and 'https://' in e[5]]
        texts=callbacks+[text for v in views for text in v[9]]
        ok=(cut==[shape] and before[8] and before[10:13]==[True,True,h=='true'] and before[9]==1 and
            claim(before)==int(who=='claimed') and (who=='claimed' or scan[6:10]==[False,False,True,1]) and
            not (noop or n('offer',['scan','repeat']) or replay or work or history) and take==want and
            ack==want-int(who=='ack') and all(t.count('https://example.org/r-kenari')==1 and
            (('nilam' in t)==(shape=='partial')) for t in texts))
        if who in ('activity','fragment'):
            ok &= (len(views)==2 and all(v[7:9]==[1,1] and v[10] for v in views) and not callbacks and
                   events('ready')[0][6] and not events('closed')[0][5])
        else:ok &= len(callbacks)==want
        if who=='connections':ok &= events('connections')[0][5]==2
        if who=='unavailable':ok &= not n('offer',['return']) and not claim(events('row','return')[0])
        if who in ('profile','session'):ok &= not events('row','return')[0][10]
        print(name,claim(before),claim(scan),noop,take,ack,len(callbacks),','.join(f'{e[7]}/{e[8]}' for e in views) or '-',replay,history,work,'ok' if ok else 'FAIL',sep='\t')
        if not ok:bad.append(name)
    assert not bad,bad

def gaps(path):
    ids=[k+'-'+m for k in ['reply','local'] for m in ['stable','profile','pause','stop','cancel','regrant','mode','grant','rotate','limits','authority']]
    print('ID','turns','takeChat','doubleTake','injection','tts','modelWebEffect','result',sep='\t')
    bad=[]
    for r in load(path,ids):
        name=r['id']
        k,m=name.split('-')
        ev=r['events']
        turns=sum(e[1]=='turn' for e in ev)
        calls=sum(e[1] in ('model','web','adapter','effect') for e in ev)
        chat=[e[5] for e in ev if e[1]=='chat']
        inj=[e[5] for e in ev if e[1]=='inject']
        tts=sum(e[1]=='tts' for e in ev)
        double=sum(e[7] for e in ev if e[1]=='localTake')
        taken=sum(e[6] for e in ev if e[1]=='localTake' and e[5]=='CHAT')
        reply=int(k=='reply')
        ok=(turns==1+reply and len(chat)==taken==reply+int(m=='stable') and
            not (double or calls) and inj==([] if m=='stable' else [m]) and
            (m!='stable' or ('27' in chat[-1] and 'Draf' in chat[-1] if reply else ' = 53' in chat[-1])) and
            tts==(reply or int(m=='stable')))
        print(name,turns,taken,double,','.join(inj) or '-',tts,calls,'ok' if ok else 'FAIL',sep='\t')
        if not ok:bad.append(name)
    assert not bad,bad

def net(path):
    cases={'primary':(1,1,1,1),'backup':(1,1,2,0),'endpoint':(1,1,1,0),'limit':(2,0,0,0),
           'fallback':(2,1,2,0),'revoke':(1,0,0,0),'broken':(1,0,0,0),'off':(0,0,0,0),'foreign':(1,0,0,0)}
    print('ID','providers','bytes','adapter','http','urlBytes','links','endUs','tokens','tariff','result',sep='\t')
    bad=[]
    for r in load(path,['net-'+c for c in cases]):
        ev=r['events']
        models=[e[5:] for e in ev if e[1]=='model']
        urls=[e[5] for e in ev if e[1]=='http']
        ad=[e[5:] for e in ev if e[1]=='adapter']
        links=sum(e[1]=='chat' and 'https://example.org/r-batu' in e[5] for e in ev)
        end=[e[0] for e in ev if e[1]=='settled']
        n,c,h,l=cases[r['id'][4:]]
        names=[m[0] for m in models]
        ok=(names==['gemini','groq'][:n] and all(q=='Cari batu' for _,q,s in models) and
            len(ad)==c and len(urls)==h and len(set(urls))==h and links==l and len(end)==1 and
            all(a[:3]==['webSearch','batu',''] for a in ad) and
            not any(v in str(models+ad+urls) for v in ('Rahasia993','91 tambah 2')))
        print(r['id'],','.join(names) or '-',sum(len((q+s).encode()) for _,q,s in models),len(ad),len(urls),sum(len(u.encode()) for u in urls),links,end[0],'NOT_VERIFIED','NOT_VERIFIED','ok' if ok else 'FAIL',sep='\t')
        if not ok:bad.append(r['id'])
    assert not bad,bad

if __name__=='__main__':
    {'ui':ui,'gaps':gaps,'net':net}[sys.argv[1]](sys.argv[2])
