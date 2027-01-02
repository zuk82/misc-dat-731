"""Rebuild timing decisions from observer events. No verdict field is trusted."""
import json, sys
from pathlib import Path
from collections import Counter
D = Path(__file__).resolve().parent
limit = 1_500_000_000
header = "round case delay_ms winner t0 tTakeNegative tAckNegative tDispatcherReturn tWriterRelease tTransactionEnd tTakePositive tAckPositive tReturn tSettle deltaTake_ns offers mainSql".split()

def timeline(rows):
    seen = Counter()
    yield header
    for row in rows:
        case, delay, run = row["case"], row["delay"], row["round"]
        assert case in ("fullRace","partialRace") and delay in (0,1665)
        seen[case,delay,run] += 1
        events = row["trace"]
        def find(kind):
            return [e for e in events if e[1] == kind]
        def one(kind):
            e, = find(kind)
            return e
        assert row["mainSql"] == row["effects"] == 0
        assert row["junit"][1:] == ["1","0","0"]
        cas = [e[2].split("/") for e in find("cas")]
        assert sorted(c[0] for c in cas)==["A","B"] and sorted(c[1] for c in cas)==["0","1"]
        winner = next(c[0] for c in cas if c[1]=="1")
        start = one("t0")[0]
        takes, acks = find("take"), find("ack")
        assert len(find("offer")) == len(takes) == len(acks) == len(find("repeatDenied")) <= 2
        assert takes[0][2]=="-" and acks[0][2] is False
        dispatcher, release = one("dispatcher")[0], one("released")[0]
        end, = [e[0] for e in find("end") if e[2].endswith("/true")]
        ret, settled = one("return")[0], one("settle")[0]
        assert start <= takes[0][0] <= acks[0][0] <= release <= end
        assert acks[0][0] <= dispatcher <= ret <= settled
        assert dispatcher - start >= delay*1_000_000
        assert int(one("settle")[2]) == len(row["chat"]) == len(row["history"]) == int(delay==0)
        if delay:
            assert len(takes) == 1 and dispatcher-start >= limit
            take = ack = delta = "NA"
        else:
            take, ack = takes[1][0], acks[1][0]
            assert takes[1][2] == row["chat"][0] and acks[1][2] is True
            delta = take-start
            assert max(dispatcher,end) <= take <= ack <= ret and 0 <= delta < limit
        yield [run,case,delay,winner,start,takes[0][0],acks[0][0],dispatcher,release,end,take,ack,ret,settled,delta,len(takes),row["mainSql"]]
    assert seen == Counter((case,d,n) for case in ["fullRace","partialRace"] for d in (0,1665) for n in range(4))

def render(rows):
    return "".join("\t".join(map(str,row))+"\n" for row in timeline(rows))
if __name__ == "__main__":
    assert __debug__
    print(render(map(json.loads,(D/"dl02.jsonl").open())),end="")
