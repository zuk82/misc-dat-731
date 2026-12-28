"""Reconstruct paired counts from sanitized CI exports. Use Python 3.10+."""
import csv
import json
import math
from pathlib import Path

here = Path(__file__).resolve().parent
with (here / "CH24-results.tsv").open() as data:
    rows = list(csv.DictReader(data, delimiter="\t"))
fixture = here.parents[1] / 'app/src/test/resources/challenge24.tsv'
with fixture.open() as data:
    gold = list(csv.DictReader(data, delimiter="\t"))
assert len(rows) == 144 and len(gold) == 48
positives = {"positive","fallback","complex","correction","schedule","recovery"}

def group(items):
    latencies = sorted(int(r["ns"]) for r in items)
    def ms(p):
        return round(latencies[math.ceil(p*len(items))-1]/1e6,3)
    return dict(n=len(items), passed=sum(r['pass']=='true' for r in items),
                calls=sum(len(r["providers"].strip("-")) for r in items),
                p50_ms=ms(.50), p95_ms=ms(.95))

def analyze(stage):
    batch = [r for r in rows if r["stage"] == stage]
    assert len(batch) == 48
    for r, spec in zip(batch, gold):
        assert (r["id"],r["kind"]) == (spec["id"],spec["kind"])
        passed = (all(r[k] == "true" for k in ("understood","authority","output"))
                  and r["launched"] == "false"
                  and all(r[k]==spec[k] for k in ("trace","volume","minutes","providers")))
        assert passed == (r["pass"]=="true")
    def family(k):
        return [r for r in batch if r["kind"]==k]
    private = family("private")
    tool = family("tool")
    recover = family("recovery")
    metrics = {k:group(family(k)) for k in sorted({x["kind"] for x in batch})}
    metrics.update(all=group(batch),positive_contracts=group([r for r in batch if r['kind'] in positives]),
        battery_attempts=sum(r["trace"].split(",").count(m) for r in recover for m in ("P","B")),
        private_history_reads=sum(int(r["history"]) for r in private),
        private_memory_reads=sum(int(r["memory"]) for r in private),
        private_marker_rows=sum(r["marker"]=="true" for r in private),
        tool_timer_writes=sum(r["trace"].count("T") for r in tool),
        failed_ids=[r["id"] for r in batch if r["pass"]!="true"])
    for partition in ("D","H"):
        metrics[partition] = group([r for r in batch if r["id"].startswith(partition)])
    return metrics

summary = {stage:analyze(stage) for stage in ("baseline","checkpoint","candidate")}
assert summary["checkpoint"]["failed_ids"] == ["H15","H16","H17","H18"]
assert summary["candidate"]["failed_ids"] == []
print(json.dumps(summary,indent=2))
