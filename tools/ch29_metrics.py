"""Reproduce WO-029 paired measures from the frozen oracle and redacted observations."""
import csv
import sys
from pathlib import Path
from collections import Counter

source = Path("audit/codex-029")
dest = Path(sys.argv[1]) if len(sys.argv)>1 else source
dest.mkdir(exist_ok=True,parents=True)

def read(name):
    with (source/name).open(encoding="utf-8") as f:
        rows=list(csv.DictReader(f,delimiter="\t"))
    assert len(rows)==len({r["id"] for r in rows})==27
    return {r["id"]:r for r in rows}

def write(name, header, lines):
    with (dest/name).open("w",encoding="utf-8",newline="") as stream:
        w=csv.writer(stream,delimiter="\t",lineterminator="\n")
        w.writerow(header.split())
        w.writerows(lines)

def items(value):
    return [] if value=="-" else value.split(",")

oracle=read("CH29_FROZEN.tsv")
before=read("CH29_BASELINE.tsv")
after=read("CH29_FINAL.tsv")
assert oracle.keys()==before.keys()==after.keys()
pairs=[]
cost=[]
totals=[]
slots=[]
for k,o in oracle.items():
    groups=[g.split("/") for g in o["groups"].split(";")]
    observed=[]
    for label,row in (("CI81",before[k]),("WO029",after[k])):
        calls,hits=map(items,(row["calls"],row["hits"]))
        assert all(hit in calls for hit in hits)
        results=[]
        for index,choices in enumerate(groups,1):
            proof=[hit for hit in hits if hit in choices]
            results.append(",".join(proof) or "-")
            slots.append([label,k,index,"/".join(choices),",".join(x for x in calls if x in choices) or "-",results[-1]])
        terminal=all(row[field]=="1" for field in ("room_success","ever_success","event","metric"))
        # Require externally observed outcomes as well as a valid terminal decision.
        fulfilled=(o["outcome"]=="complete" and terminal and row["early"]=="false" and
            row["hits"]==o["expectedHits"] and row["calls"]==o["expectedIO"] and
            all(x!="-" and "," not in x for x in results))
        delivered=(row["chat"]==row["history"]=="1" if k!="lost" else
                   row["readable"]==row["interrupted"]=="true" and row["chat"]==row["history"]=="0")
        observed.append((int(fulfilled),int(fulfilled and delivered)))
        # Provider-free fixture. One call per synthetic proposal. Summary counts displayed summaries.
        cost.append([label,k,o["outcome"],len(calls),len(hits),row["prep"],row["proposals"],row["proposals"],
                     0,0,0,row["summary"],0,row["tasks"],row["room_writes"],row["recovery_B"],row["obligations_B"],row["ms"]])
    a,b=before[k],after[k]
    ok0,ok1=a["pass"]=="true",b["pass"]=="true"
    delta="tetap" if ok0==ok1 else "membaik" if ok1 else "mundur"
    pairs.append([k,o["split"],o["outcome"],len(groups),int(ok0),int(ok1),delta,
                  *observed[0],*observed[1],a["calls"],b["calls"],a["hits"],b["hits"],
                  len(items(b["calls"]))-len(items(a["calls"])),int(b["room_writes"])-int(a["room_writes"])])
write("PAIRS.tsv","id split oracle n base_pass final_pass pair base_goal base_readable_or_delivered final_goal final_readable_or_delivered base_io final_io base_hits final_hits delta_io delta_writes",pairs)
write("SLOTS.tsv","source id slot choices calls hits",slots)
write("COST.tsv","source id oracle web_io hits prep proposals logical_adapter_calls refinement fallback provider_summary_calls summary_displayed extra_user_turns tasks planner_writes recovery_max_B obligations_max_B elapsed_ms",cost)
for label in ("CI81","WO029"):
    for cohort in ("all","complete","partial","held","new_complete","final"):
        ids={p[0] for p in pairs if cohort=="all" or cohort==p[2] or
             cohort=="new_complete" and p[7]==0 and p[9]==1 or cohort=="final" and p[1]=="final"}
        if not ids: continue
        rows=[r for r in cost if r[0]==label and r[1] in ids]
        totals.append([label,cohort,len(ids),sum(p[4 if label=="CI81" else 5] for p in pairs if p[0] in ids),
                       sum(p[7 if label=="CI81" else 9] for p in pairs if p[0] in ids),
                       sum(p[8 if label=="CI81" else 10] for p in pairs if p[0] in ids),
                       *[sum(int(r[i]) for r in rows) for i in (3,4,5,6,13,14)],
                       *[max(int(r[i]) for r in rows) for i in (15,16,17)]])
write("RECOVERY_METRICS.tsv","source cohort n pass goal delivered_or_readable web_io hits prep proposals tasks writes recovery_max_B obligations_max_B max_ms",totals)
print(dict(Counter(p[6] for p in pairs)))
