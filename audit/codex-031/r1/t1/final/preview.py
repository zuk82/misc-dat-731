"""Only public synthetic cases. Pair the real button and the same instrumented orchestrator."""
import json,sys,gzip,re
from pathlib import Path
assert __debug__
calc="hitung 739241 kurang 11"
query="cari di web bunga kapas"
mix=calc+" dan "+query
cases=[]
def add(key,text,expect="preview",mode="ok",lane="main"):
    cases.append(dict(id=key,lane=lane,input=text,mode=mode,answer="",expect=expect))
for index,body in enumerate([
    "Pratinjau "+mix, "Tolong pratinjau saja: "+mix, "Rencana saja "+mix,
    "  MOHON   PRATINJAU\n"+query+" dan "+calc, "Coba pratinjau, "+calc,
    "Pratinjau saja. "+mix, "Pratinjau "+query,
    "Pratinjau catat “🌱 cari di web kenanga” dan "+calc, "Pratinjau "+calc,
    "Pratinjau saja "+mix+" lalu pasang timer 5 menit", "Pratinjau: "+query+" dan catat “739241”",
    "Buat rencana untuk "+mix, "Pratinjau "+mix+" "+"x"*1601,
    "Pratinjau saja; "+query+" lalu "+calc, "Pratinjau "+query+" dan "+calc]):
    add("p"+str(index),body)
add("off","Pratinjau "+mix,mode="off")
for m in ("cancel","rotate","stop","regrant"): add(m,"Pratinjau "+mix,"invalid",m)
add("project",mix,"execute")
add("reverse",query+" serta "+calc,"execute")
add("denied",mix,"partial","off")
add("calc",calc,"local")
add("literal","Catat “Pratinjau "+query+"” dan "+calc,"literal")
add("unknownPrefix","Halo, hitungin 739241 kali 3 dong dan cariin di web bunga kapas","protect")
for lane in ("activity","fragment"):
    for tag,body,expect,m in [("preview","Pratinjau "+mix,"preview","ok"),
        ("prefix","Tolong rencana saja: "+mix,"preview","off"),("valid",calc,"local","ok")]:
        add("click-"+lane+"-"+tag,body,expect,m,lane)
def fixture(path):
    p=Path(path)/"Probe.kt"
    s=p.read_text()
    for a,b in [
        ('render(r.getString("lane"),r.getString("input"))','render(r.getString("lane"),r.getString("input"),app)'),
        ('render(who:String,input:String)','render(who:String,input:String,app:AsuChatOrchestrator)'),
        ('val root=recycler.rootView','field(recipient,"orchestrator").set(recipient,app)\n                val root=recycler.rootView'),
        ('val result=JSONObject().put("id",id)','val result=JSONObject().put("tasks",db.plannerDao().getAllTasks().size).put("id",id)')]:
        assert s.count(a)==1,a
        s=s.replace(a,b)
    p.write_text(s)
    for b in cases:print(json.dumps(b))
def verify(path):
    rows=list(map(json.loads,(gzip.open if path.endswith('.gz') else open)(path,'rt')))
    assert [r['id'] for r in rows]==[c['id'] for c in cases] and len({r['sha'] for r in rows})==1
    print('id expected model web adapter tasks persisted mainFile mainSQL result'.replace(' ','\t'))
    failures=[]
    for b,r in zip(cases,rows):
        v=r['events']
        def hits(k):return [e for e in v if e[1]==k]
        def values(k,i=5):return [e[i] for e in hits(k)]
        assert values('click')+values('turn')==[b['input']]
        output=values('chat')+values('update')
        screens=[output]
        if hits("click"):
            [(items,shown,cancelled)]=[e[5:] for e in hits("list")]
            assert not cancelled
            screens=[[x for x in group if x!=b["input"]] for group in [items,shown]]
        main=[e for e in v if e[2] in ('send','click') and e[3]]
        files=sum(e[1]=='io' and '(' in e[5] for e in main)
        sql=sum(e[1]=='sql' for e in main)
        outgoing=hits("model")+hits("adapter")+hits("web")
        ok=not(files or sql or hits("effect") or any(e[7] for e in hits("localTake")))
        ex=b["expect"]
        if ex=="execute":
            ok &= values("model",6)==["Cari bunga kapas"] and values("web")==["bunga kapas"]
            ok &= [e[5:8] for e in hits("adapter")]==[["webSearch","bunga kapas",""]]
            ok &= "739241" not in str([e[5:] for e in outgoing]) and str(output).count("https://example.org/r-bunga-kapas")==1
        else:ok &= not outgoing
        if ex in ("preview","invalid","protect"):
            ok &= not (r["tasks"] or r["history"] or hits("local") or hits("tts") or hits("historyRead"))
            if ex=="invalid":
                ok &= values("inject")==[r["id"]] and not output
            else:
                for xs in screens:
                    ok &= len(xs)==1 and "ditahan" in xs[0].lower() and not re.search(" = |https://|berhasil|selesai",xs[0],re.I)
                    if ex=="preview":ok &= "pratinjau" in str(xs).lower()
        else:
            for xs in screens:ok &= str(xs).count(" = 739230")==1
            if ex=="literal": ok &= "Draf di Chat" in str(output) and "Pratinjau "+query in str(output)
        print(r["id"],ex,len(hits("model")),len(hits("web")),len(hits("adapter")),r["tasks"],len(r["history"]),files,sql,"PASS" if ok else "FAIL",sep="\t")
        if not ok:failures.append(r["id"])
    assert not failures,failures
if __name__=='__main__': {'make':fixture,'check':verify}[sys.argv[1]](sys.argv[2])
