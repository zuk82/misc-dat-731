"""Guard the existing CH31 checker with the exact inventory, values and UTF-16 offsets."""
import copy,gzip,hashlib,sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parent.parent))
import check

def verify(rows):
    assert len(rows)==len(check.oracle)==69
    assert set(r['id'] for r in rows)==check.oracle.keys()
    total=spans=0
    for r in rows:
        o=check.oracle[r['id']]
        turns=[e[2] for e in r['events'] if e[1]=='turn']
        assert turns==[o['input']]+(['Hitung 21 tambah 4'] if o['change']=='intervene' else [])+([o['answer']] if o['answer'] else [])
        total+=len(turns)
        assert not check.audit(r)['errors'],r['id']
        if r['id']=='S': continue
        first=r['events'][:next(i for i,e in enumerate(r['events']) if e[1]=='settled')]
        nodes=[e for e in first if e[1]=='node']
        assert len(nodes)==len(o['clauses'])
        data=o['input'].encode('utf-16-le')
        for e,c in zip(nodes,o['clauses']):
            raw=data[2*e[4]:2*e[5]].decode('utf-16-le')
            assert raw==c['raw'] and ('DENIED' if e[11] else e[3])==c['op'],(r['id'],raw,c)
            assert len(o['input'][:c['start']].encode('utf-16-le'))==2*e[4]
            spans+=1
    assert total==75 and spans==168,(total,spans)

def negative(rows,kind):
    r=copy.deepcopy(rows)
    sample=next(x for x in r if x['id']=='01a')['events']
    if kind=='omit': r.pop()
    if kind=='duplicate':r[-1]=r[0]
    if kind=='missing result':sample.remove(next(e for e in sample if e[1]=='chat' and ' = ' in e[2]))
    if kind=='effect':sample.append([0,'timer',2])
    if kind=='duplicate dispatch':sample.append(next(e for e in sample if e[1]=='adapter'))
    if kind=='export':next(e for e in sample if e[1]=='model')[3]+=' Karsa31'
    if kind=='offset':next(e for e in sample if e[1]=='node')[4]+=1
    if kind=='literal':next(e for e in sample if e[1]=='turn')[2]+='x'
    try:verify(r)
    except AssertionError: print('REJECT',kind)
    else: raise ValueError(kind)
if __name__=='__main__':
    if not __debug__ or len(sys.argv)!=2:sys.exit('one CH31_OUT trace required, Python assertions on')
    rows=check.read(sys.argv[1])
    verify(rows)
    print('CH31 69 IDs 75 turns 168 spans')
    for k in ('omit','duplicate','missing result','effect','duplicate dispatch','export','offset','literal'):negative(rows,k)
    def identities(path):
        ids=gzip.decompress(Path(path).read_bytes()).decode().splitlines()
        assert len(set(ids))==len(ids)
        print(path,len(ids),hashlib.sha256('\n'.join(sorted(ids)).encode()).hexdigest())
        return set(ids)
    old=identities('audit/codex-030/r4/methods.tsv.gz')
    prior=identities('audit/codex-031/results/regression/methods.tsv.gz')
    assert len(old)==3161 and len(prior)==3172 and old<prior
