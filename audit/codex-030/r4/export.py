"""Extract the same historical semantic oracles without writing into R1/R2/R3."""
from pathlib import Path
import sys, csv, subprocess, hashlib, json, gzip
from collections import Counter
from xml.etree import ElementTree as ET
from traces import extract,encode
dest=Path(sys.argv[1])
dest.mkdir(exist_ok=True)
legacy=Path('audit/codex-030/r3')
def run(*args):
    return subprocess.check_output(['python3','-B',*map(str,args)],text=True)
def digest(ids):
    return hashlib.sha256('\n'.join(sorted(ids)).encode()).hexdigest()
def emit(p,lines):
    (dest/p).write_text('\n'.join(lines)+'\n')
def collect(label,paths):
    ids=[]
    suites=[]
    signal=[]
    ch23=[]
    partitions={}
    for module,path in paths:
        for f in sorted(path.glob('TEST-*.xml')):
            x=ET.parse(f).getroot()
            name=x.attrib['name']
            n=len(x.findall('testcase'))
            assert n==int(x.attrib['tests']) and n
            assert not any(int(x.attrib[k]) for k in ('errors','failures','skipped'))
            kind='isolated' if name in {'com.example.asu.chat.ChatProbe22Test',
                'com.example.asu.specialist.BriefIntegrationTest','com.example.asu.termux.TermuxProtocolTest'} else 'remaining'
            partitions.setdefault((module,kind),[]).append(n)
            suites.append(f'{module}\t{name}\t{n}')
            for c in x.findall('testcase'):
                assert not list(c.iter('failure')) and not list(c.iter('skipped')) and not list(c.iter('error'))
                ids.append('\t'.join((module,c.attrib['classname'],c.attrib['name'])))
            for s in x.findtext('system-out','').splitlines():
                if s.startswith(('FENCE30|','R3GUARD|','R2GUARD|','GUARD30|','GUARD29|','SLOTS30|','CODEC30|','GUARD28|')):
                    signal.append(s)
                if s.startswith('CH23|'):ch23.append(s)
            if name=='com.example.asu.chat.Outer30Test':
                d=extract(f)
                assert len(d)==56
                (dest/(label+'.jsonl.gz')).write_bytes(gzip.compress(encode(d),mtime=0))
    assert len(ids)==len(set(ids)) and len(ids)==(3161 if label=='regression' else 166)
    assert sum(s.startswith('FENCE30|') for s in signal)==6
    assert sum(s.startswith('R3GUARD|') for s in signal)==13
    assert sum(s.startswith('R2GUARD|') for s in signal)==7
    emit(label+'-suites.tsv',['module\tsuite\tpassed']+suites)
    print(label,'identities',len(ids),digest(ids),'failed=0 errors=0 skipped=0')
    if label=='regression':
        extra=[x for x in ids if x.split('\t')[1].split('.')[-1] in ('WriterFence30Test','Outer30Test')]
        old=set(ids)-set(extra)
        assert len(old)==3102 and len(extra)==59
        assert digest(old)=='3a1d7f319322a69bb28832cf67103e60ba0fd1251b5c93d15570775dd819e862'
        print('legacy',len(old),digest(old),'R4',len(extra),digest(extra))
        emit('new-tests.tsv',sorted(extra))
        # Preserve names without log content. A fresh executor can recompute both fingerprints.
        for group in (ids, extra):
            assert all(len(x.split('\t'))==3 and len(x.splitlines())==1 for x in group)
        (dest/'methods.tsv.gz').write_bytes(gzip.compress('\n'.join(sorted(ids)).encode(),mtime=0))
        emit('controls.txt',sorted(signal))
        assert [r.split('|')[:7] for r in ch23]==[['CH23',str(i),'true','true','true','false','true'] for i in range(1,61)]
        emit('CH23.txt',ch23)
        emit('partitions.tsv',['module\tpartition\tsuites\tpassed\tfailures\terrors\tskips']+
             [f'{m}\t{k}\t{len(v)}\t{sum(v)}\t0\t0\t0' for (m,k),v in sorted(partitions.items())])
        assert len(partitions['app','isolated'])==3 and sum(partitions['app','isolated'])==10

def results(mod):return Path(mod,'build/test-results/testDebugUnitTest')
collect('targeted',[('app',Path(sys.argv[2]))])
if '--targeted' in sys.argv:sys.exit()
collect('regression',[(mod,results(mod)) for mod in ('app','discovery')])
for name,cls,n in [('R2','Publication30Test',12),('R3','Continuity30Test',8)]:
    path=results('app')/('TEST-com.example.asu.chat.'+cls+'.xml')
    oracle=legacy.parent/name.lower()/'oracle.py'
    out=dest/(name+'.jsonl')
    run(oracle,path,out)
    text=run(oracle,out)
    assert text.count(' PASS ')==n
    (dest/(name+'.txt')).write_text(text)
for name,n in [('CH28',27),('CH29',27),('CH30',18)]:
    args=['all',dest/'CH30.jsonl'] if name=='CH30' else []
    text=run('tools/'+name.lower()+'.py',*args)
    if name=='CH30':assert text.count(' PASS ')==n
    else:
        rows=list(csv.DictReader(text.splitlines(),delimiter='\t'))
        assert len(rows)==n and all(r['pass']=='true' for r in rows)
    (dest/(name+('.txt' if name=='CH30' else '.tsv'))).write_text(text)
def data(path):return {d['id']:d for d in map(json.loads,path.read_text().splitlines())}
def cost(row):
    return (row['select'],row.get('writes',len(row['journal'])),len(row['calls']),len(row['hits']),
            row['model'] if 'model' in row else row['io'].count('model')+row['io'].count('summary'),
            row.get('rounds'),row.get('maxRead'),row['ms'],row.get('recovery'),row.get('obligations'))
with (dest/'legacy-cost.tsv').open('w') as f:
    w=csv.writer(f,delimiter='\t',lineterminator='\n')
    w.writerow(['group','id']+[k+'_'+s for k in 'select writes web hits model rounds maxRootRead ms recoveryB obligationsB'.split() for s in ['85','R4','delta']])
    for name in ['CH30','R2','R3']:
        a=data(legacy/('regression.jsonl' if name=='R3' else name+'.jsonl'))
        b=data(dest/(name+'.jsonl'))
        assert a.keys()==b.keys()
        for k in sorted(a):
            line=[name,k]
            for old,new in zip(cost(a[k]),cost(b[k])):
                line+=['NA']*3 if old is None else [old,new,new-old]
            w.writerow(line)
            assert cost(a[k])[2:5]==cost(b[k])[2:5]
with (dest/'R2-cost-vs83.tsv').open('w') as f:
    w=csv.writer(f,delimiter='\t',lineterminator='\n')
    fields='select writes rounds web hits model ms mainSql'.split()
    w.writerow(['id','distinct_rows_per_full_round']+[k+'_'+s for k in fields for s in ['83','R4','delta']])
    entries=data(dest/'R2.jsonl')
    for row in csv.DictReader((legacy.parent/'r2/COST.tsv').open(),delimiter='\t'):
        r=entries[row['id']]
        line=[row['id'],row['distinct_rows_per_full_round']]
        for key in fields:
            old=int(row[key+'_83'])
            value=len(r['calls']) if key=='web' else len(r['hits']) if key=='hits' else r[key]
            line.extend([old,value,value-old])
        w.writerow(line)
