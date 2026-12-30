"""Count point reads by phase. Anonymous IDs follow first use in each new database."""
from pathlib import Path
import csv
out=csv.writer(open('SQL.tsv','w'),delimiter='\t',lineterminator='\n')
out.writerow('id revision pointReads activeCAS activeOther fixturePrior sourceInCommit sourceInValidation sourceOutOfTx chainLookup maxSourcePerTxn'.split())
for revision,path in (('WO29','base30-sql.txt'),('WO30','probe30-sql.txt')):
    lines=Path(path).read_text().splitlines()
    assert len(lines)==18
    for line in lines:
        _,case,sequence=line.split('|')
        tokens=sequence.split()
        groups=[]
        depth=0
        for token in tokens:
            if token=='(':
                if not depth: events=[]
                depth+=1
            elif token==')':
                depth-=1
                if not depth: groups.append((True,events))
            elif depth: events.append(token)
            else: groups.append((False,[token]))
        assert not depth
        retired=False
        current=other=commit=validation=outside=chain=fixture=peak=0
        for tx,events in groups:
            writing=any(t[0] in 'UTI' for t in events)
            if retired and tx: peak=max(peak,events.count('R1'))
            for token in events:
                if token=='T1' and 'I2' in tokens: retired=True
                if not token.startswith('R'): continue
                if token=='R3': chain+=1
                elif retired and token=='R1':
                    if tx and writing: commit+=1
                    elif tx: validation+=1
                    elif case.startswith('X') and not fixture: fixture+=1
                    else: outside+=1
                elif writing: current+=1
                else: other+=1
        total=sum(x.startswith('R') for x in tokens)
        assert total==current+other+fixture+commit+validation+outside+chain
        assert peak<=1 and (not case.startswith('X') or fixture==1)
        out.writerow([case,revision,total,current,other,fixture,commit,validation,outside,chain,peak])
