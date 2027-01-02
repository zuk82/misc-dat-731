"""Rebuild paired CH25, supplemental matrix and cost tables from sanitized outputs."""
from pathlib import Path
import csv
import json
from statistics import median

root = Path(__file__).parent
versions = ['baseline','candidate']
def rows(name):
    with (root/name).open() as f:
        return list(csv.DictReader(f,delimiter='\t'))
def table(name,items):
    with (root/name).open('w') as f:
        out=csv.DictWriter(f,fieldnames=list(items[0]),delimiter='\t',lineterminator='\n')
        out.writeheader()
        out.writerows(items)
def delta(before,after):
    if before==after:
        return 'tie'
    return 'win' if after=='true' else 'loss'
def passed(row):
    return all(row[k]=='true' for k in ['understood','planned','contract'])

base,candidate = [rows(v+'.tsv') for v in versions]
gold = rows('../../app/src/test/resources/challenge25.tsv')
assert len(gold)==32
out=[]
for x,y,g in zip(base,candidate,gold,strict=True):
    assert x['id']==y['id']==g['id'] and x['group']==y['group']==g['group']
    out.append(dict(id=x['id'],family=x['group'],baseline=x['contract'],candidate=y['contract'],
        change=delta(x['contract'],y['contract']),expected_writes=g['effects'],actual_writes=y['writes'],
        evidence=y['evidence'],baseline_ns=x['ns'],candidate_ns=y['ns']))
table('CH25-results.tsv',out)

summary={}
matrix=[]
for index,(version,data) in enumerate(zip(versions,[base,candidate])):
    positives = [r for r in data if r['group'] not in ('partial','negative')]
    partial = [r for r in data if r['group']=='partial']
    pair = [r for r in data if r['group']=='pair']
    negative = [r for r in data if r['group']=='negative']
    assert (len(positives),len(pair),len(partial),len(negative))==(25,12,2,5)
    lines = (root/(version+'-matrix.txt')).read_text().splitlines()
    assert len(lines)==50
    costs = lines[-1].split('|')
    assert costs[:2]==['COST25','490']
    for i,line in enumerate(lines[:-1]):
        prefix,case,ok,writes,reads = line.split('|')
        assert prefix=='MATRIX25'
        if index==0:
            matrix.append(dict(case=case,baseline=ok,old_media_writes=writes,old_reads=reads))
        else:
            assert matrix[i]['case']==case
            matrix[i].update(candidate=ok,media_writes=writes,reads=reads,change=delta(matrix[i]['baseline'],ok))
    ordered = [row for row in matrix if '+' in row['case']]
    assert len(set(row['case'] for row in ordered))==42
    summary[version]=dict(
        denominator=25,understood=sum(r['understood']=='true' for r in positives),
        plan=sum(r['planned']=='true' for r in positives),
        verified=sum(passed(r) for r in positives),
        positive_goals_with_a_hold=sum(int(r['held'])>0 for r in positives),
        positive_goals_with_question=sum(int(r['questions'])>0 for r in positives),
        pair_verified_of_12=sum(passed(r) for r in pair),
        independent_ready_of_2=sum(r['evidence'][-1]=='1' for r in partial),
        controls_of_5=sum(r['contract']=='true' for r in negative),
        contracts_of_32=sum(r['contract']=='true' for r in data),
        all_32_median_ns=median(int(r['ns']) for r in data),
        matrix=dict(ordered_of_42=sum(row[version]=='true' for row in ordered),
            singles_of_7=sum(row[version]=='true' for row in matrix[:7]),
            observations=int(costs[1]),p50_ns=int(costs[2]),p95_ns=int(costs[3]),
            worker_cpu_ms=int(costs[4])*10,worker_peak_kib=int(costs[5])))
table('composition.tsv',matrix)
(root/'metrics.json').write_text(json.dumps(summary,indent=2)+'\n')
print(json.dumps(summary,indent=2))
