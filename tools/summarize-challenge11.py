"""Compare two complete ChallengeChatTest outputs without emitting conversation data."""
import collections
import hashlib
import json
import math
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

source = Path(__file__).resolve().parents[1] / "app/src/test/resources/challenge11.tsv"
cases = source.read_text().splitlines()
assert len(set(line.split("\t", 1)[1] for line in cases)) == len(cases) == 100


def read(path):
    root = ET.parse(path).getroot()
    if any(root.find(".//" + tag) is not None for tag in ("failure", "error", "skipped")):
        raise ValueError(f"Incomplete execution: {path}")
    rows = {}
    for line in root.findtext("system-out", "").splitlines():
        if not line.startswith("CH11|"):
            continue
        _, idx, passed, intact, jobs, ns, question, route, heap = line.split("|")
        i = int(idx)
        if i in rows or intact != "true" or jobs != "true":
            raise ValueError(f"Duplicate sample or failed safety check: {i}")
        rows[i] = (passed == "true", int(ns), question == "true", route, int(heap))
    if set(rows) != set(range(1, 101)):
        raise ValueError(f"Expected all 100 case IDs, got {len(rows)}")
    return rows


def stats(rows, ids):
    durations = sorted(rows[i][1] for i in ids)
    return {
        "n": len(ids),
        "met": sum(rows[i][0] for i in ids),
        "miss_ids": [i for i in ids if not rows[i][0]],
        "response_contains_question_mark": sum(rows[i][2] for i in ids),
        "first_matching_response_marker": collections.Counter(rows[i][3] for i in ids),
        "latency_ms": {f"p{p}": round(durations[math.ceil(len(ids)*p/100)-1]/1e6, 3)
                       for p in (50, 95, 100)},
        "max_sampled_jvm_heap_bytes": max(rows[i][4] for i in ids),
    }


if __name__ == "__main__":
    baseline, candidate = map(read, sys.argv[1:])
    groups = {"all": range(1,101), "development": range(1,31), "held_out": range(31,101),
              "exclusion_only": [i for i, line in enumerate(cases, 1) if line.startswith("!")]}
    print(json.dumps({
        "sha256": hashlib.sha256(source.read_bytes()).hexdigest(),
        "protocol": "One ordered 100-turn Chat sequence per build. Robolectric API 33. Same draft, planner, memory and job fixture at start.",
        "limits": "Response substring checks, not semantic judgments. Markers do not instrument actual route. Question marks do not imply unnecessary clarification. JVM heap is not device RAM. Planner, pending approvals, job and activity guards do not detect all possible external effects.",
        "improvements": [i for i in baseline if candidate[i][0] and not baseline[i][0]],
        "regressions": [i for i in baseline if baseline[i][0] and not candidate[i][0]],
        "results": {name: {k: stats(rows, ids) for k, ids in groups.items()}
                    for name, rows in [("baseline", baseline), ("candidate", candidate)]},
    }, indent=2))
