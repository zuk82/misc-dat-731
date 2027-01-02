"""Exercise attribution, baseline historical suite and positive controls."""
import runpy,sys
import intelligence as measure
import verify_r3
if not __debug__:
    raise RuntimeError("enable assertions")
closure=measure.root/'closure'
def checks():
    bank=measure.load(closure/'bank.jsonl')
    def score(k,n=1):
        g=next(g for g in measure.goals if g['episode']==k and int(g['bagian'])==n)
        return measure.classify(g,bank[k])
    assert score('chat')=='OVER_REFUSAL'
    bank['recover']['messages']=[]
    assert score('recover')=='NOT_VERIFIED' and score('chat')=='OVER_REFUSAL'
    bank['chat']['messages']=['Pelangi terjadi saat cahaya dibiaskan.']
    assert score('chat')=='COMPLETED' and score('recover')=='NOT_VERIFIED'
    bank['history']['messages'].reverse()
    assert score('history',2)=='NOT_VERIFIED'
    bank['mixed']['messages'][0]=bank['mixed']['messages'][0].replace('hitung secara lokal','')
    assert score('mixed',1)=='NOT_VERIFIED' and score('mixed',2)=='CORRECT_PREVIEW'
    bank['mix']['messages'].reverse()
    assert score('mix')==score('mix',2)=='NOT_VERIFIED'
    print('INTELLIGENCE within-episode, missing, reordered and split goals PASS')
checks()
for path in (measure.root/'r3.jsonl',closure/'r3.jsonl',closure/'exact-r3.jsonl'):
    rows=verify_r3.old.prior.read(path)
    verify_r3.verify(rows)
    print(path.relative_to(measure.root),len(rows),'PASS')
# Import archived drivers without replacing their on-disk verifiers.
verify_r3.prior=verify_r3.old.prior
sys.modules['r3']=verify_r3
import subprocess
for driver in ['reproduce.py','historical.py']:
    # The drivers unpack two independent archives. Isolate module caches and roots.
    sys.stdout.flush()
    subprocess.run([sys.executable,'-B','-c',
        "import sys,runpy,verify_r3 as v; sys.modules['r3']=v; v.prior=v.old.prior; "
        "runpy.run_path(sys.argv[1],run_name='__main__')",
        str(closure/driver),'--closure'],cwd=measure.root.parent/'1a',check=True)
