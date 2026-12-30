"""Regenerate the paired decision and cost tables from the saved public traces."""
from pathlib import Path
import csv
from oracle import read, score

root = Path(__file__).resolve().parent

def observations(names):
    data = [d for name in names for d in read(root / (name + '.jsonl'))]
    assert sorted(r['id'] for r in data) == [f'P{p}{x}' for p in range(1,7) for x in 'AB']
    return {d['id']:d for d in data}

def positions(d):
    events = d['trace']
    def nums(tag):
        return [e['n'] for e in events if e['k'] == tag]
    order = []
    for e in events:
        k = e['k']
        if k in ['chat','speech','history'] and 'https://' not in e['v'] and 'Tujuan selesai' not in e['v']:
            continue
        if k not in ['chat','speech','history','contender','success','snapshot','readOK','committed','observed','gate','reopen']:
            continue
        order.append(str(e['n'])+'-'+k)
    if d['id'][1]!='5':
        changed = d['id'].endswith('B')
        assert len(nums('committed')) == int(changed)
        if changed:
            assert nums('readOK')[0] < nums('committed')[0] < nums('observed')[0]
        assert d['generationDelta'] == int(d['id']=='P3B')
    assert all(e['v'].endswith('/A') and e['main'] for e in events if e['k']=='result')
    return ' '.join(order)

def generate(base, candidate):
    measures = ['select','writes','rounds','ms','model','web','hits','metric','mainSql']
    with (root/'COST.tsv').open('w') as cost, (root/'PAIRS.tsv').open('w') as pairs:
        c = csv.writer(cost,delimiter='\t',lineterminator='\n')
        p = csv.writer(pairs,delimiter='\t',lineterminator='\n')
        c.writerow(['id','distinct_rows_per_full_round','max_root_reads_83','max_root_reads_R2']+
                   [key+suffix for key in measures for suffix in ('_83','_R2','_delta')])
        p.writerow(['id','83','R2','chat_speech_history_83','chat_speech_history_R2','expected',
                    'order_83','order_R2'])
        for key in sorted(base):
            old,new=base[key],candidate[key]
            a,b=score(old),score(new)
            assert a[0]==('FAIL' if key in ('P1B','P2B','P4B','P6B') else 'PASS')
            assert b[0]=='PASS' and a[2]==b[2]
            digest=lambda seq: '/'.join(map(str,seq))
            p.writerow([key,a[0],b[0],digest(a[1]),digest(b[1]),digest(b[2]),positions(old),positions(new)])
            values = [key,1+old.get('prior',0),old['maxRead'],new['maxRead']]
            for d in (old,new):
                d['web']=len(d['calls'])
                d['hits']=len(d['hits'])
            for k in measures:
                values.extend([old[k],new[k],new[k]-old[k]])
            c.writerow(values)
    print('CH30-R2: 6 pairs, 12 conditions, candidate 12/12')
    for k in measures:
        print(k,sum(r[k] for r in base.values()),sum(r[k] for r in candidate.values()))

if __name__=='__main__':
    generate(observations(['base-dev','base-reserved']),observations(['candidate']))
