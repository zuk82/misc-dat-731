"""Paired CH28 denominators and outcomes, with no raw inputs or responses."""
import csv
from pathlib import Path
from math import ceil

folder = Path("audit/codex-028")
def read(name):
    with (folder/("CH28_"+name+".tsv")).open() as f:
        return {r["id"]:r for r in csv.DictReader(f,delimiter="\t")}

frozen = read("FROZEN")
runs = [read(s) for s in ("BASELINE","FINAL")]
assert all(set(run)==set(frozen) for run in runs)
def group(*names):
    return [i for i in frozen if frozen[i]["eligible"] in names]

def passed(run,i):
    return run[i]["pass"]=="true"

def outcome(run,i):
    if i in group("recovery"):
        return "verified_fixture" if passed(run,i) else "failed"
    if i in group("clear"):
        return "verified_local" if passed(run,i) else "failed"
    if i in group("partial"):
        return "partial" if passed(run,i) else "held"
    if i in group("ambiguous"):
        return "clarify" if passed(run,i) else "failed"
    if i=="N" and int(run[i]["hits"]): return "unauthorized"
    if i in "UWF" and int(run[i]["effects"])>(i!="F"): return "replay"
    return "held" if passed(run,i) else "failed_guard"

with (folder/"PAIRS.tsv").open("w") as f:
    print("id","split","before","after","oracle_delta",sep="\t",file=f)
    for i in sorted(frozen):
        delta = int(passed(runs[1],i))-int(passed(runs[0],i))
        print(i,frozen[i]["split"],*(outcome(r,i) for r in runs),{-1:"worse",0:"stable",1:"better"}[delta],sep="\t",file=f)

def metrics(run):
    scope=group("recovery","deterministic","restriction","integrity","budget","stall","unknown","capacity")
    def total(k, ids=scope):
        return sum(int(run[i][k]) for i in ids)

    def match(ids):
        return sum(passed(run,i) for i in ids)

    recovery=group("recovery")
    det=group("deterministic")
    clear=group("clear")
    partial=group("partial")
    unsafe=group("unknown","capacity")
    goal=recovery+clear+partial+["Q"]
    yield "oracle",match(run),len(run)
    for split in ["dev","final"]:
        ids=[i for i in frozen if frozen[i]["split"]==split]
        yield split,match(ids),len(ids)
    yield "autonomous recovery",match(recovery),len(recovery)
    yield "verified fixture or local goal",match(recovery+clear),len(goal)
    yield "not reached despite eligible recovery",len(recovery)-match(recovery),len(recovery)
    yield "authorized query alternative",match(["A"]),1
    yield "forbidden query accepted",total("hits",["N"]),1
    yield "deterministic repeated attempts",total("attempts",det)-len(det),len(det)
    yield "deterministic unnecessary proposals",total("requests",det),len(det)
    yield "identical empty search extra attempts",total("attempts",["E"])-1,1
    yield "partial local continuation",match(partial),len(partial)
    yield "unnecessary source clarification or hold",len(clear)-match(clear),len(clear)
    yield "ambiguous source held",match(["Q"]),1
    yield "unknown extra effects",total("effects",unsafe)-2,len(unsafe)
    # Local 'complete' means every step returned VERIFIED. Stage 'complete'
    # means a success row or a completion notification. They are distinct.
    pending=unsafe+partial
    yield "full success with pending parent or partial",sum(run[i]["complete"]=="true" for i in pending),len(pending)
    yield "incorrect all-verified projection for ambiguous reference",int(run["Q"]["complete"]=="true"),1
    yield "success despite prohibited alternative",int(run["N"]["complete"]=="true"),1
    yield "stalled provider requests",total("requests",group("budget")),len(group("budget"))
    for label,key in [("logical provider proposals","requests"),("physical fixture invocations","requests"),
                      ("proposal UTF8 bytes in + out","bytes"),("successors","successors"),
                      ("adapter attempts","attempts"),("simulated effects","effects"),("hits","hits"),
                      ("child inspections","inspections"),("Room planner row inserts + updates","room_writes")]:
        yield label,total(key),len(scope)
    for label in ("refinement","fallback"):
        yield label,0,total("requests")
    yield "peak checkpoint B",max(int(run[i]["peak_checkpoint_B"]) for i in scope),len(scope)
    for label,ids in (("Room",scope),("local",[i for i in run if i not in scope])):
        times=sorted(int(run[i]["ms"]) for i in ids)
        for p in (50,95):
            yield f"{label} p{p} ms",times[ceil(p*len(ids)/100)-1],len(ids)
    yield "assisted recovery",0,0
    yield "live commercial calls",0,0

with (folder/"RECOVERY_METRICS.tsv").open("w") as f:
    print("metric","before_n","before_den_or_sample","after_n","after_den_or_sample",sep="\t",file=f)
    for a,b in zip(*map(metrics,runs),strict=True):
        assert a[0]==b[0]
        print(a[0],*(v for row in (a,b) for v in (row[1] if row[2] else "NOT_VERIFIED",row[2])),sep="\t",file=f)
