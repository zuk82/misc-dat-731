import csv, hashlib, json
from pathlib import Path
baseline=list(csv.reader(open('../ASU-WO031-R2-1-REGRESSION.tsv'),delimiter='\t'))[1:]
def sha(ids):
    return hashlib.sha256('\n'.join(sorted(ids)).encode()).hexdigest()
ids=['\t'.join(r[:3]) for r in baseline]
extra=set(Path('../R21-tests.tsv').read_text().splitlines())
prior=[i for i in ids if i not in extra]
assert len(set(ids))==len(ids)==3193 and len(prior)==3172 and len(extra)==21
assert 'JUNIT identities 3193 '+sha(ids) in Path('ci94.txt').read_text()
for n,run in [(93,53253095006),(95,53255992346),(96,53257566152)]:
    logs=Path('ci%d.txt'%n).read_text()
    assert 'JUNIT identities 3193 '+sha(ids) in logs
    assert 'JUNIT CI89 3172 '+sha(prior) in logs
    assert 'CH30-R3 8/8' in logs
    info=json.loads(Path(f'run-{run}.json').read_text())
    assert info['conclusion']=='success'
    assert {j['name'] for j in info['jobs'] if j['conclusion']=='success'}=={'build','restart (29)','restart (33)'}
print('module\tclass\tmethod\tbaseline\tCI93\tCI94\tCI95\tCI96\tchange')
for key in ids:
    delta='additional projection assertions' if 'ProjectionR21Test\tprivateCalculationAndPublicQuery' in key else '-'
    if 'SearchHandoffR21Test\tdisjointPriorityCannotExhaustTheOffer' in key: delta='additional collision and eviction assertions'
    print(key,'R21' if key in extra else 'CI89','verified','JUnit only','verified','verified',delta,sep='\t')
