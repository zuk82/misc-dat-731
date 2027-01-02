"""Cost window ends at the second rights observation before the independent reopen."""
from score import A,load,plan,channels
from collections import Counter
from csv import writer
import sys
from pathlib import Path
dest=Path(sys.argv[1])
def out(name,headers):
    w=writer((dest/name).open('w'),delimiter='\t',lineterminator='\n')
    w.writerow(headers.split())
    return w
cases=out('COST.tsv','source case CTH SELECT validation roomRefresh B outside other writes planner messages Bwrites attemptsChat attemptsVoice attemptsHistory offersChat offersVoice web model actions effects close partial mainSQL ms')
rounds=out('READS.tsv','source case seq channel attempt callerTx callerThread sourceIds nSELECT global_SELECT_in_round enter_us exit_us')
times=out('TIMING.tsv','source case conflict_us release_us physicalEnd_us notification_us finalRead_us cancel_us nativeGateReturn_us return_us writerReturn_us lastTake_us')
for version in ('baseline','candidate'):
    summary=Counter()
    for d in sorted(load(version),key=lambda x:x['case']):
        k=d['case']
        t=d['trace']
        ev=lambda key:[x for x in t if x[1]==key]
        cut=ev('rights')[-1][0]
        sel=Counter()
        writes=Counter()
        for us,kind,v,thread,tx,depth in t:
            if us>cut:break
            if kind=='q':
                h,table,id,role=v.split('/')
                sel['validation' if role.startswith('v') else 'refresh' if table=='R' else role]+=1
            if kind=='w':
                h,op,table,role=v.split('/')
                if table!='R':writes[table]+=1
                if role=='B':writes['B']+=1
        assert sum(sel.values())==d['select'] and writes['P']+writes['H']==d['writes'],(k,sel,writes)
        for start,_,label,_,_,_ in ev('enter'):
            seq,ch,n=label.split('/')
            end=next((r[0] for r in ev('daoExit') if r[2]==int(seq)),ev('return')[0][0])
            # Snapshot return precedes interventions. Count concurrent reads
            # separately from SQL executed by this transaction.
            snap=next((r[0] for r in ev('snapshot') if r[2].split('/')[0]==seq),end)
            rows=[r for r in ev('q') if r[2].endswith('/v'+seq)]
            global_reads=[r for r in ev('q') if start<=r[0]<=snap]
            ids=','.join(r[2].split('/')[2] for r in rows)
            rounds.writerow([version,k,seq,ch,n,rows[0][4] if rows else '-',rows[0][3] if rows else '-',ids,
                len(rows),len(global_reads),start,snap])
            summary['read.'+ch]+=len(rows)
        offers=Counter(r[2].split('/')[1] for r in ev('offer'))
        counts=[d['rounds'].get(x,0) for x in ('chat','voice','history')]
        cases.writerow([version,k,channels(d),d['select'],*[sel[x] for x in ['validation','refresh','B','outside','other']],
                        d['writes'],writes['P'],writes['H'],writes['B'],*counts,offers['chat'],offers['voice'],
                        len(d['web']),d['model'],len(d['actions']),d['effects'],d['closed'],d['partial'],d['mainSql'],d['ms']])
        def at(key,cond=lambda r: True):
            return next((r[0] for r in ev(key) if cond(r)),'-')
        times.writerow([version,k,at('take',lambda r:r[2]=='-'),at('released'),at('end',lambda r:r[2].endswith('/true')),
                        at('notified'),at('enter',lambda r:r[2].endswith('/2') and 'prepare' not in r[2]),
                        at('cancelSignal'),at('nativeReturn'),at('return'),at('writerReturn'),ev('take')[-1][0] if ev('take') else '-'])
        summary.update(sel)
        summary.update({'w.'+key:val for key,val in writes.items()})
        summary.update({name:d[name] for name in ('writes','select','closed','partial','model','mainSql','effects')})
        summary.update({name:len(d[name]) for name in ('chat','voice','history','web','actions')})
        summary.update({'rounds.'+name:count for name,count in d['rounds'].items()})
        summary.update({'offers.'+name:count for name,count in offers.items()})
    print(version,' '.join(f'{k}={summary[k]}' for k in sorted(summary)))
