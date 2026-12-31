"""Compare recorded CH31 outputs. Requires only the standard library and the frozen checker."""
from collections import Counter
import csv
import json
from pathlib import Path
from statistics import median
import sys

import check

root = Path(__file__).parent
out = Path(sys.argv[1])
out.mkdir(exist_ok=True)
traces = root / "traces"
runs = {}
for name in ("base", "first", "post", "final"):
    paths = sorted(traces.glob(name+"*.jsonl.gz"))
    scores = check.collect(paths)
    assert scores.keys() == check.oracle.keys()
    runs[name] = scores
base, first, post, final = runs.values()
for i in final:
    assert not final[i]["errors"] and not post[i]["errors"]
    for key in ("actual","questions","turns","model","adapter","web","draft","effects","accepted"):
        assert final[i][key]==post[i][key], (i,key)
main = sorted(i for i in final if i[0].isdigit())
controls = sorted(set(final)-set(main))
assert (len(main), len(controls)) == (24, 45)


def table(filename, cols, rows):
    with (out/filename).open("w", newline="") as f:
        writer = csv.writer(f, delimiter="\t", lineterminator="\n")
        writer.writerow(cols)
        writer.writerows(rows)


def status(row):
    return row["status"] + ("/"+row["category"] if not row["errors"] else "/"+",".join(row["errors"]))


table("scenarios.tsv", ["id","group","mode","input","#86","locked","4ba5f85","retest","accepted positions","chat results"],
      ([i,x["group"],x["mode"],x["input"],status(base[i]),status(first[i]),status(post[i]),status(final[i]),
        ",".join(map(str,final[i]["accepted"])),json.dumps(final[i]["actual"],ensure_ascii=False)]
       for i in main+controls for x in [check.oracle[i]]))
fields = "turns questions model adapter web draft effects reads writes local_us chat_us settled_us".split()
table("metrics.tsv", ["id","revision"]+fields,
      ([i,name]+[runs[name][i][k] for k in fields] for i in main+controls for name in runs))


def totals(ids, scores):
    for key in fields:
        values = [scores[i][key] for i in ids if scores[i][key] is not None]
        if key.endswith("_us"):
            yield len(values)
            yield median(values) if values else ""
        else:
            yield sum(values)


groups = {"main":main,"dev":main[:18],"reserve":main[18:],"control":controls,
          "matched": [i for i in main if base[i]["status"]=="PASS"],
          "new_full": [i for i in main if base[i]["status"]=="FAIL" and final[i]["category"]=="full"],
          "new_partial": [i for i in main if base[i]["status"]=="FAIL" and final[i]["category"]=="partial"],
          "new_question": [i for i in main if base[i]["status"]=="FAIL" and final[i]["category"]=="clarify"],
          "local_only":[i for i in main+controls if all(c["op"] not in ("WEB","DENIED")
                         for c in check.oracle[i]["clauses"])]}
table("cost.tsv", ["group","revision","n"]+fields[:-3]+["n_local","median_local_us","n_chat","median_chat_us",
      "n_settled","median_settled_us"], ([group,name,len(ids),*totals(ids,scores)]
      for group,ids in groups.items() for name,scores in runs.items()))

# Additional checks of exact dispatch contents and first-turn graph. Never rescore historical samples.
system = ("Kembalikan satu objek JSON dengan type action, action webSearch, target kueri persis "
          "setelah kata Cari dan details kosong. Jangan tambahkan langkah atau data lain.")
rows = []
for t in sorted(check.read(traces/"final.jsonl.gz"),key=lambda r:r["id"]):
    i = t["id"]
    x = check.oracle[i]
    events = t["events"]
    first_turn = events[:next(j for j,e in enumerate(events) if e[1]=="settled")]
    nodes = [e[2:] for e in first_turn if e[1]=="node"]
    single = i == "S"
    assert single or len(nodes)==len(x["clauses"]), i
    for event in events:
        if event[1]=="model" and not single:
            assert event[4]==system, i
        if event[1]=="adapter":
            assert event[5]=="Cari "+event[3]+" Pencarian", i
        if event[1]=="update":
            assert single, i
    assert sum(e[1]=="user" for e in first_turn)<=1
    for pos,c in enumerate(x["clauses"],1):
        if not single:
            n,op,start,end,value,source,order,limits,preview,denied = nodes[pos-1]
            assert n==pos and (start,end)==(c["start"],c["end"]), (i,pos)
            assert c["raw"] == x["input"].encode("utf-16-le")[start*2:end*2].decode("utf-16-le")
            assert c["op"]==("DENIED" if denied else op), (i,pos)
            if c["source"].isdigit():
                assert str(source)==c["source"], (i,pos)
            if c["source"]=="?":
                assert source is None, i
            if op=="WEB" and not denied:
                assert c["raw"].endswith(value) and value==c["value"], i
        result = ("delivered" if pos in final[i]["accepted"] else
                  "draft 27 after answer" if i=="A0" and c["op"]=="NOTE" else
                  "clarify" if c["source"]=="?" else "held")
        rows.append([i,pos,c["raw"],c["start"],c["end"],c["op"],c["value"],c["source"],
                     *(["standard search"]+[""]*6 if single else [op,value,source,order,limits,preview,denied]),
                     *[int(pos in s[i]["accepted"]) for s in runs.values()],result])
table("clauses.tsv","id n original start end intent oracle source op payload data order constraints preview denied base locked post retest disposition".split(),rows)
for name,scores in runs.items():
    for label,ids in [("main",main),("control",controls)]:
        print(name,label,Counter(r["category"] if r["status"]=="PASS" else "FAIL" for r in [scores[i] for i in ids]),
              "accepted",sum(len(scores[i]["accepted"]) for i in ids))
for label,ids in groups.items():
    if label.startswith("new") or label=="matched":
        print(label,ids)
assert all(set(base[i]["accepted"]) <= set(final[i]["accepted"]) for i in main)
assert not any(final[i][key] for i in groups["local_only"] for key in ("model","adapter","web"))
print("clauses",len(rows),"verified mixed node spans",len(rows)-1)
